# Design: Chat Message Rework — System Message Support

## Goal

Replace the `isSystemMessage: Boolean!` flag with a proper type hierarchy so system messages (member joined, member left, etc.) are first-class GraphQL types with structured data instead of a boolean flag on user messages.

## Schema Change Summary (already in diff)

```
ChatMessage (interface)          ← base, no user
├── UserChatMessage (interface)  ← user-generated, has user/replyTo/updatedDate/deletedDate
│   ├── TextChatMessage
│   └── MediaChatMessage
└── SystemChatMessage (interface) ← system-generated, no user
    ├── MemberJoinedChatMessage   ← has member: User!
    └── MemberLeftChatMessage     ← has member: User!
```

Key schema decisions already made:
- `ChatMessage` no longer implements `HasUser`
- `replyTo` changed from `ChatMessage` to `UserChatMessage` (you can only reply to user messages)
- `isSystemMessage` boolean removed entirely

---

## What Needs to Change

### 1. Database Migration (V1__initial_schema.sql)

| Change | Reason |
|--------|--------|
| Update `message_type` CHECK to `IN ('TEXT', 'MEDIA', 'MEMBER_JOINED', 'MEMBER_LEFT')` | New discriminator values; also fixes pre-existing bug where `FILE`/`IMAGE` don't match the `MEDIA` discriminator used by `MediaChatMessage` |
| Make `sender_id` **nullable** | System messages have no sender |
| Add `member_id TEXT REFERENCES playground_user(id)` column | `MemberJoinedChatMessage.member` / `MemberLeftChatMessage.member` reference the user who joined/left |
| Remove `system_message` column | Replaced by type hierarchy — the discriminator column encodes this now |
| Remove legacy `file_name`, `file_url`, `mime_type`, `file_size`, `image_url`, `thumbnail_url`, `width`, `height` columns | Unused — media is stored via the Resource system, not inline columns |
| Remove the three `chk_chat_message_system_msg_*` constraints | They referenced the removed `system_message` column |
| Add CHECK: user messages require sender — `message_type IN ('TEXT','MEDIA') → sender_id IS NOT NULL` | Enforce invariant at DB level |
| Add CHECK: system messages require member — `message_type IN ('MEMBER_JOINED','MEMBER_LEFT') → member_id IS NOT NULL` | Enforce invariant at DB level |
| Add CHECK: system messages cannot have reply — `message_type IN ('MEMBER_JOINED','MEMBER_LEFT') → reply_to_id IS NULL` | System messages can't be replies |
| Add CHECK: system messages cannot be soft-deleted — `message_type IN ('MEMBER_JOINED','MEMBER_LEFT') → deleted_date IS NULL` | System messages are permanent records |

### 2. Domain Entities

**ChatMessage.java (abstract base)** — becomes a minimal base
- Remove: `sender`, `replyTo`, `deletedDate`, `systemMessage` fields (these move down)
- Keep: `id`, `room`, `createdDate`, `lastModifiedDate`

**New abstract: UserChatMessage.java** (extends `ChatMessage`)
- Not a separate `@Entity` — use `@MappedSuperclass` is wrong for SINGLE_TABLE. Instead, this is just an abstract Java class in the same SINGLE_TABLE hierarchy (no `@Entity`, no discriminator). JPA SINGLE_TABLE puts all columns in one table, so `sender`, `replyTo`, `deletedDate` columns still exist on the table — they're just mapped by the subclass level.
- **Actually**: with SINGLE_TABLE inheritance, intermediate abstract classes **without** `@Entity`/`@DiscriminatorValue` work fine — JPA simply ignores them for persistence but they provide a Java type hierarchy. `TextChatMessage` and `MediaChatMessage` already have their own discriminators.
- Fields pulled from old `ChatMessage`: `sender` (`@ManyToOne`, `@NotNull`), `replyTo` (`@ManyToOne`), `deletedDate`
- This gives us a Java type to match the GraphQL `UserChatMessage` interface, and the `sender` field is `@NotNull` here rather than nullable on the base.

**New abstract: SystemChatMessage.java** (extends `ChatMessage`)
- Same pattern — abstract, no `@Entity`, no discriminator
- Field: `member` (`@ManyToOne` → `PlaygroundUser`, column `member_id`, `@NotNull`)

**New entity: MemberJoinedChatMessage.java** (extends `SystemChatMessage`)
- `@Entity`, `@DiscriminatorValue("MEMBER_JOINED")`
- No additional fields — `member` inherited from `SystemChatMessage`

**New entity: MemberLeftChatMessage.java** (extends `SystemChatMessage`)
- `@Entity`, `@DiscriminatorValue("MEMBER_LEFT")`
- No additional fields — `member` inherited from `SystemChatMessage`

**TextChatMessage.java** — now extends `UserChatMessage` instead of `ChatMessage`
**MediaChatMessage.java** — now extends `UserChatMessage` instead of `ChatMessage`

### 3. GraphQL DTOs

**ChatMessageGraphQLDto (abstract base)**
- Remove `implements HasUserGraphQLDto`
- Remove fields: `userId`, `isSystemMessage`, `updatedDate`, `deletedDate`, `replyToId`
- Keep: `id`, `chatRoomId`, `createdDate`

**New: UserChatMessageGraphQLDto (abstract, extends ChatMessageGraphQLDto)**
- Implements `HasUserGraphQLDto`
- Fields: `userId`, `updatedDate`, `deletedDate`, `replyToId`
- Subtypes: `TextChatMessageGraphQLDto`, `MediaChatMessageGraphQLDto` (already exist, reparent)

**New: SystemChatMessageGraphQLDto (abstract, extends ChatMessageGraphQLDto)**
- No additional fields beyond base

**New: MemberJoinedChatMessageGraphQLDto (extends SystemChatMessageGraphQLDto)**
- Field: `memberId` (String)

**New: MemberLeftChatMessageGraphQLDto (extends SystemChatMessageGraphQLDto)**
- Field: `memberId` (String)

### 4. Converters

**Update ChatMessageToChatMessageGraphQLDto**
- Add cases for `MemberJoinedChatMessage` and `MemberLeftChatMessage`

**New: MemberJoinedChatMessageToMemberJoinedChatMessageGraphQLDto**
**New: MemberLeftChatMessageToMemberLeftChatMessageGraphQLDto**

**Update existing converters**
- Remove `isSystemMessage` field mapping from `TextChatMessageToTextChatMessageGraphQLDto` and `MediaChatMessageToMediaChatMessageGraphQLDto`

### 5. Service Layer

**ChatMessageService / ChatMessageServiceImpl**
- Remove `systemMessage` from `SendChatMessageRequest` and its subtypes
- New method: `ChatMessage createSystemMessage(SystemChatMessageRequest request)` (or inline in ChatRoomService)

**ChatRoomServiceImpl**
- `addChatRoomMember()`: After adding the member, create a `MemberJoinedChatMessage` and publish a `ChatMessageSentEvent`
- `removeChatRoomMember()`: After removing the member, create a `MemberLeftChatMessage` and publish a `ChatMessageSentEvent`
- This way system messages appear in the chat timeline and subscribers see them via existing `ChatMessageSentEvent`

**SendChatMessageRequest**
- Remove `systemMessage` boolean field

### 6. Controller / Resolver Layer

**ChatMessageController**
- Change `@BatchMapping(typeName = "ChatMessage")` → `@BatchMapping(typeName = "UserChatMessage")` for `replyTo` — schema moved replyTo to `UserChatMessage`. Spring GraphQL resolves interface batch mappings to all implementing concrete types (`TextChatMessage`, `MediaChatMessage`), so one mapping covers both.
- The `replyTo` batch mapping method signature changes: accepts/returns `UserChatMessageGraphQLDto` instead of `ChatMessageGraphQLDto`
- `@BatchMapping(typeName = "ChatMessage")` for `chatRoom` — stays the same (chatRoom is on the base interface)
- New: `@BatchMapping(typeName = "MemberJoinedChatMessage")` for `member` field
- New: `@BatchMapping(typeName = "MemberLeftChatMessage")` for `member` field
- (Spring GraphQL does NOT support interface-level batch mappings that auto-resolve to concrete types for return values of `User!` — need one mapping per concrete type, or a single method with `typeName = "SystemChatMessage"` if Spring resolves it. Test this.)

**ChatRoomController**
- `@BatchMapping(typeName = "ChatMessage")` for `chatRoom` — unchanged since chatRoom is still on the base `ChatMessage` interface

**ChatSubscriptionController**
- No changes needed. The `.ofType(ChatMessageEvent.class)` filter on line 65 will correctly include system messages sent as `ChatMessageSentEvent` (which implements `ChatMessageEvent`).

### 7. Event DTOs

No schema changes needed for events — `ChatMessageSentEvent.chatMessage` is typed as `ChatMessage` which covers both user and system messages. System messages will flow through existing event infrastructure.

### 8. GraphQL Schema Validation

The current diff looks correct. One thing to verify:

- `ChatMessageEdge.node: ChatMessage!` — correct, the connection returns the base interface so both user and system messages appear in the timeline
- `ChatMessageEvent.chatMessage: ChatMessage!` — correct, events can carry any message type
- `SendChatMessageResponse.chatMessage: ChatMessage!` — correct, though sends will always return user messages in practice

---

## Implementation Order

1. **Database migration** — Update V1 schema (add columns, update constraints, remove `system_message`)
2. **Domain entities** — New entity classes, update `ChatMessage` base
3. **DTOs** — Refactor DTO hierarchy, add system message DTOs
4. **Converters** — Add new converters, update existing ones
5. **Service layer** — Remove `systemMessage` flag, add system message creation in `addChatRoomMember`/`removeChatRoomMember`
6. **Controller layer** — Update batch mappings for new type hierarchy
7. **Tests** — Update existing tests, add tests for system message creation

## Out of Scope

- New system message types beyond join/leave (can be added later with new discriminator values)
- Notification integration for system messages
- Admin/moderation system messages
