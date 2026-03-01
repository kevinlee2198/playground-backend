# PR 4 - Chat Authorization: Implementation Plan

## Overview

This PR adds Cerbos-backed authorization to all chat room and chat message operations. Currently, the `chat_room.yaml` policy only checks the `owner` derived role (based on `createdBy`) and ignores the OWNER/ADMIN/MEMBER role hierarchy stored in `chat_room_member.role`. Chat message operations have zero Cerbos checks. This PR closes both gaps and adds the ownership transfer mutation.

### Dependencies

This PR depends on PR 1 (Foundation), which defines the following derived roles in `derived_roles_chat.yaml` (name: `chat_roles`):
- `chat_room_owner` — principal's userId appears in `request.resource.attr.chat_room_owner_ids`
- `chat_room_admin` — principal's userId appears in `request.resource.attr.chat_room_admin_ids`
- `chat_room_member` — principal's userId appears in `request.resource.attr.chat_room_member_ids`

PR 1 also defines `message_author` in `derived_roles_common.yaml` (name: `common_roles`), which checks `request.resource.attr.message_author_id`. These attribute names use snake_case per the project's Cerbos naming convention.

---

## 1. New Actions Required in `PlaygroundResourceAction`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/common/security/service/dto/PlaygroundResourceAction.java`

Add the following enum constants. These map 1:1 to action strings sent to Cerbos (lowercased by `getResourceActionsAsStrings()`):

```
PROMOTE   // promote a member to admin
DEMOTE    // demote an admin to member
TRANSFER  // transfer ownership to another member
LEAVE     // leave the chat room (self-removal as owner-blocked)
SEND      // send a chat message (maps to "send" action in chat_message policy)
```

The existing `ADD`, `REMOVE`, `UPDATE`, `DELETE`, `READ`, `CREATE` actions are reused where semantics match.

---

## 2. Cerbos Policy Changes

### 2a. `derived_roles_chat.yaml`

File path: `/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/derived_roles_chat.yaml`

This file is created in PR 1. The YAML is shown here for PR 4 implementor reference:

```yaml
---
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: chat_roles
  definitions:
    - name: chat_room_owner
      parentRoles: ["user"]
      condition:
        match:
          expr: >
            request.principal.id in request.resource.attr.chat_room_owner_ids

    - name: chat_room_admin
      parentRoles: ["user"]
      condition:
        match:
          expr: >
            request.principal.id in request.resource.attr.chat_room_admin_ids

    - name: chat_room_member
      parentRoles: ["user"]
      condition:
        match:
          expr: >
            request.principal.id in request.resource.attr.chat_room_member_ids
```

Note: `chat_room_member_ids` contains ALL member user IDs (OWNER + ADMIN + MEMBER role holders). This allows a single `chat_room_member` derived role to represent "anyone in the room."

### 2b. Updated file: `chat_room.yaml`

File path: `/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/chat_room.yaml`

Replace the entire file with:

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - chat_roles
  resource: "chat-room"
  rules:
    # Anyone logged in can create a chat room
    - actions:
        - create
      effect: EFFECT_ALLOW
      roles:
        - user

    # Any chat room member can read the room
    - actions:
        - read
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_member

    # System role can do everything
    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system

    # Owner or Admin can rename and add members
    - actions:
        - update
        - add
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_owner
        - chat_room_admin

    # Owner only: delete the room, promote/demote roles, transfer ownership
    - actions:
        - delete
        - promote
        - demote
        - transfer
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_owner

    # Any member can leave (self-removal); Owner is blocked at the service layer
    # The service enforces that the Owner cannot leave without transferring first.
    # Cerbos allows the action for chat_room_member; the service adds the owner guard.
    - actions:
        - leave
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_member

    # Admin can kick members; owner-on-admin and admin-on-admin restrictions
    # are enforced at the service layer (see Section 4).
    # Cerbos allows remove for owner and admin; service enforces target-role check.
    - actions:
        - remove
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_owner
        - chat_room_admin
```

Design note: The `remove` action is permitted by Cerbos for both Owner and Admin. The fine-grained rule "Admin cannot kick Admin or Owner" requires knowledge of the *target* member's role, not just the actor's role. Cerbos resource attributes model the actor's relationship to the room, not the target's role. The target-role guard is enforced in Java service code (see Section 4c).

### 2c. New file: `chat_message.yaml`

File path: `/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/chat_message.yaml`

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
    - chat_roles
  resource: "chat-message"
  rules:
    # System role can do everything
    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system

    # Any chat room member can read messages and send messages
    - actions:
        - read
        - send
      effect: EFFECT_ALLOW
      derivedRoles:
        - chat_room_member

    # Only the message sender (message_author) can edit (update) their own message
    - actions:
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - message_author

    # The message sender OR a chat room Owner/Admin can delete a message
    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - message_author
        - chat_room_owner
        - chat_room_admin
```

The `message_author` derived role from `common_roles` matches when `request.resource.attr.message_author_id == request.principal.id`. For chat messages, `message_author_id` is the sender's user ID (the value stored in `created_by` on `UserChatMessage`, i.e., the `AbstractAuditingEntity.createdBy` field set by Spring Data auditing).

---

## 3. GraphQL Schema Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/resources/graphql/chat.graphqls`

### 3a. New mutations to add to `schema.graphqls`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/resources/graphql/schema.graphqls`

Add the following four mutations to the `Mutation` type, after `removeChatRoomMember`:

```graphql
"""
Rename a group chat room. Only the Owner or Admin may rename.
"""
renameChatRoom(input: RenameChatRoomInput!): RenameChatRoomResponse!

"""
Promote a Member to Admin. Owner only.
"""
promoteChatRoomMember(input: PromoteChatRoomMemberInput!): PromoteChatRoomMemberResponse!

"""
Demote an Admin to Member. Owner only.
"""
demoteChatRoomMember(input: DemoteChatRoomMemberInput!): DemoteChatRoomMemberResponse!

"""
Transfer ownership to another member. The current Owner becomes a Member.
The Owner must transfer ownership before they can leave the group chat.
Not applicable to direct message chat rooms.
"""
transferChatRoomOwnership(input: TransferChatRoomOwnershipInput!): TransferChatRoomOwnershipResponse!
```

### 3b. New input/response types to add to `chat.graphqls`

Add the following at the end of `chat.graphqls`:

```graphql
input RenameChatRoomInput {
    chatRoomId: ID!
    name: String!
}

type RenameChatRoomResponse {
    chatRoom: ChatRoom!
}

input PromoteChatRoomMemberInput {
    chatRoomId: ID!
    userId: ID!
}

type PromoteChatRoomMemberResponse {
    member: ChatRoomMember!
}

input DemoteChatRoomMemberInput {
    chatRoomId: ID!
    userId: ID!
}

type DemoteChatRoomMemberResponse {
    member: ChatRoomMember!
}

input TransferChatRoomOwnershipInput {
    chatRoomId: ID!
    """
    The user ID of the member who will become the new Owner.
    Must be an existing member of the chat room.
    """
    newOwnerUserId: ID!
}

type TransferChatRoomOwnershipResponse {
    """
    The updated ChatRoomMember record for the new Owner.
    """
    newOwner: ChatRoomMember!
    """
    The updated ChatRoomMember record for the previous Owner (now a Member).
    """
    previousOwner: ChatRoomMember!
}
```

### 3c. Note on `removeChatRoomMember` and "leave" semantics

The existing `removeChatRoomMember` mutation serves double duty: an Owner/Admin kicks a user (passing another user's ID), and a member leaves by passing their own user ID. The service layer distinguishes these two cases. No schema change is needed for leave semantics; the distinction is enforced in service code.

---

## 4. `ChatRoomServiceImpl` Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImpl.java`

### 4a. Helper method: `chatRoomEnricher`

Add a private helper that fetches all members of a room and returns a `ResourceAttributeEnricher` using the PR 1 factory from `ResourceAttributeEnrichers.chatRoomMembership(...)`:

```java
private ResourceAttributeEnricher chatRoomEnricher(Long chatRoomId) {
    return () -> {
        List<ChatRoomMember> members = chatRoomMemberRepository.findByChatRoomId(chatRoomId);
        List<String> ownerIds = new ArrayList<>();
        List<String> adminIds = new ArrayList<>();
        List<String> allMemberIds = new ArrayList<>();
        for (ChatRoomMember m : members) {
            String uid = m.getUser().getId();
            allMemberIds.add(uid);
            switch (m.getRole()) {
                case OWNER -> ownerIds.add(uid);
                case ADMIN -> adminIds.add(uid);
                case MEMBER -> { /* already in allMemberIds */ }
            }
        }
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("chat_room_owner_ids", PermissionAttribute.listValue(
            ownerIds.stream().map(PermissionAttribute::stringValue).toList()));
        attrs.put("chat_room_admin_ids", PermissionAttribute.listValue(
            adminIds.stream().map(PermissionAttribute::stringValue).toList()));
        attrs.put("chat_room_member_ids", PermissionAttribute.listValue(
            allMemberIds.stream().map(PermissionAttribute::stringValue).toList()));
        return attrs;
    };
}
```

This requires a new repository method `ChatRoomMemberRepository.findByChatRoomId(Long chatRoomId)` returning `List<ChatRoomMember>` (non-paginated, for all members). This is safe: chat rooms are bounded in size. Add this method to `ChatRoomMemberRepository`.

A convenience method performs the full Cerbos check for a chat room action using the enricher:

```java
private void checkChatRoomPermission(ChatRoom chatRoom, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
    canUserPerformActionStrict(
            permissionService, principal, CHAT_ROOM_RESOURCE_NAME, chatRoom,
            action, chatRoomEnricher(chatRoom.getId()));
}
```

This uses the `SecurityUtil.canUserPerformActionStrict(..., ResourceAttributeEnricher enricher)` overload provided by PR 1.

### 4b. `getChatRoomStrict` - add read authorization

Currently no Cerbos check. After fetching the room, add:

```java
// Check READ permission via Cerbos
checkChatRoomPermission(chatRoom, PlaygroundResourceAction.READ, principal);
```

This ensures non-members cannot read a chat room they do not belong to.

### 4c. `addChatRoomMember` - add ADD authorization

After the `DirectMessageChatRoom` guard, add:

```java
checkChatRoomPermission(chatRoom, PlaygroundResourceAction.ADD, principal);
```

### 4d. `removeChatRoomMember` - add REMOVE authorization with target-role guard

Replace the `// todo - check permissions` comment with:

```java
// Step 1: Cerbos check - is the principal an Owner or Admin of the room?
checkChatRoomPermission(chatRoom, PlaygroundResourceAction.REMOVE, principal);

// Step 2: Admin-on-Admin / Admin-on-Owner guard
// If the principal is not the Owner, they are an Admin.
// Admins cannot remove other Admins or the Owner.
ChatRoomMember principalMember = chatRoomMemberRepository
    .findByChatRoomIdAndUserId(chatRoomId, principal.id())
    .orElseThrow(() -> new AccessDeniedException("User is not a member of chat-room " + chatRoomId));
ChatRoomMember targetMember = chatRoomMemberOpt.get();

if (principalMember.getRole() == ChatRoomRole.ADMIN) {
    if (targetMember.getRole() == ChatRoomRole.ADMIN || targetMember.getRole() == ChatRoomRole.OWNER) {
        throw new AccessDeniedException(
            "Admins can only remove Members, not other Admins or the Owner");
    }
}

// Step 3: Owner cannot be removed directly (they must transfer first or delete the room)
if (targetMember.getRole() == ChatRoomRole.OWNER) {
    throw new IllegalArgumentException(
        "The Owner cannot be removed. Transfer ownership or delete the room.");
}
```

Note: A member leaving (passing their own userId) must also pass the Cerbos `leave` check at the service level. To support this, the "leave" path uses a separate service method (see Section 4g) rather than overloading `removeChatRoomMember`. This keeps the kick and leave paths cleanly separated.

### 4e. New method: `renameChatRoom`

Add to `ChatRoomService` interface and implement in `ChatRoomServiceImpl`:

```java
@Transactional
public ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal) {
    ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal); // already checks READ

    if (chatRoom instanceof DirectMessageChatRoom) {
        throw new IllegalArgumentException("Cannot rename a direct message chat room");
    }

    checkChatRoomPermission(chatRoom, PlaygroundResourceAction.UPDATE, principal);

    chatRoom.setName(name);
    return chatRoomRepository.save(chatRoom);
}
```

### 4f. New method: `promoteChatRoomMember`

Add to `ChatRoomService` interface and implement in `ChatRoomServiceImpl`:

```java
@Transactional
public ChatRoomMember promoteChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal) {
    ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

    if (chatRoom instanceof DirectMessageChatRoom) {
        throw new IllegalArgumentException("Role management is not applicable to direct message chat rooms");
    }

    checkChatRoomPermission(chatRoom, PlaygroundResourceAction.PROMOTE, principal);

    ChatRoomMember target = chatRoomMemberRepository
        .findByChatRoomIdAndUserId(chatRoomId, userId)
        .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));

    if (target.getRole() != ChatRoomRole.MEMBER) {
        throw new IllegalArgumentException("Only Members can be promoted to Admin");
    }

    target.setRole(ChatRoomRole.ADMIN);
    return chatRoomMemberRepository.save(target);
}
```

### 4g. New method: `demoteChatRoomMember`

Add to `ChatRoomService` interface and implement in `ChatRoomServiceImpl`:

```java
@Transactional
public ChatRoomMember demoteChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal) {
    ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

    if (chatRoom instanceof DirectMessageChatRoom) {
        throw new IllegalArgumentException("Role management is not applicable to direct message chat rooms");
    }

    checkChatRoomPermission(chatRoom, PlaygroundResourceAction.DEMOTE, principal);

    ChatRoomMember target = chatRoomMemberRepository
        .findByChatRoomIdAndUserId(chatRoomId, userId)
        .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));

    if (target.getRole() != ChatRoomRole.ADMIN) {
        throw new IllegalArgumentException("Only Admins can be demoted to Member");
    }

    target.setRole(ChatRoomRole.MEMBER);
    return chatRoomMemberRepository.save(target);
}
```

### 4h. New method: `transferChatRoomOwnership`

Add to `ChatRoomService` interface and implement in `ChatRoomServiceImpl`:

```java
@Transactional
public TransferOwnershipResult transferChatRoomOwnership(
        Long chatRoomId, String newOwnerUserId, PlaygroundPrincipal principal) {
    ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

    if (chatRoom instanceof DirectMessageChatRoom) {
        throw new IllegalArgumentException("Ownership transfer is not applicable to direct message chat rooms");
    }

    checkChatRoomPermission(chatRoom, PlaygroundResourceAction.TRANSFER, principal);

    ChatRoomMember currentOwnerMember = chatRoomMemberRepository
        .findByChatRoomIdAndUserId(chatRoomId, principal.id())
        .orElseThrow(() -> new AccessDeniedException("Principal is not a member of chat-room " + chatRoomId));

    ChatRoomMember newOwnerMember = chatRoomMemberRepository
        .findByChatRoomIdAndUserId(chatRoomId, newOwnerUserId)
        .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", newOwnerUserId));

    if (newOwnerUserId.equals(principal.id())) {
        throw new IllegalArgumentException("Cannot transfer ownership to yourself");
    }

    // Demote current owner to Member, promote target to Owner
    currentOwnerMember.setRole(ChatRoomRole.MEMBER);
    newOwnerMember.setRole(ChatRoomRole.OWNER);

    ChatRoomMember savedCurrentOwner = chatRoomMemberRepository.save(currentOwnerMember);
    ChatRoomMember savedNewOwner = chatRoomMemberRepository.save(newOwnerMember);

    return new TransferOwnershipResult(savedNewOwner, savedCurrentOwner);
}
```

`TransferOwnershipResult` is a new record in the service DTO layer:

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/dto/TransferOwnershipResult.java`

```java
package com.wilton.playground.notification.service.dto;

import com.wilton.playground.notification.domain.ChatRoomMember;

public record TransferOwnershipResult(ChatRoomMember newOwner, ChatRoomMember previousOwner) {}
```

### 4i. New method: `leaveChatRoom`

Add separate leave operation that checks the LEAVE action and enforces the Owner-must-transfer-first rule. This replaces the dual-use of `removeChatRoomMember` for self-removal:

```java
@Transactional
public void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal) {
    ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

    if (chatRoom instanceof DirectMessageChatRoom) {
        throw new IllegalArgumentException("Cannot leave a direct message chat room");
    }

    ChatRoomMember member = chatRoomMemberRepository
        .findByChatRoomIdAndUserId(chatRoomId, principal.id())
        .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", principal.id()));

    if (member.getRole() == ChatRoomRole.OWNER) {
        throw new IllegalArgumentException(
            "The Owner cannot leave without first transferring ownership to another member");
    }

    checkChatRoomPermission(chatRoom, PlaygroundResourceAction.LEAVE, principal);

    chatRoomMemberRepository.deleteById(member.getId());

    SystemChatMessage systemMessage =
        createMemberSystemMessage(chatRoomId, principal.id(), SystemChatMessageType.MEMBER_LEFT);
    SystemChatMessage savedSystemMessage = chatMessageRepository.save(systemMessage);

    ChatRoomMemberRemovedEvent memberEvent = new ChatRoomMemberRemovedEvent();
    memberEvent.setChatRoomId(chatRoomId);
    memberEvent.setCreatedDate(Instant.now());
    memberEvent.setUserId(principal.id());
    broadcastChatMessageEvent(memberEvent);

    ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
    messageEvent.setChatRoomId(chatRoomId);
    messageEvent.setChatMessageId(savedSystemMessage.getId());
    messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
    broadcastChatMessageEvent(messageEvent);
}
```

Add `leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal)` to the `ChatRoomService` interface.

---

## 5. New Controller DTOs and Converters for Chat Room Operations

### 5a. Input DTOs (records)

All new input DTOs are records following the existing pattern.

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/RenameChatRoomInputGraphQLDto.java`
```java
public record RenameChatRoomInputGraphQLDto(Long chatRoomId, String name) {}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/PromoteChatRoomMemberInputGraphQLDto.java`
```java
public record PromoteChatRoomMemberInputGraphQLDto(Long chatRoomId, String userId) {}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/DemoteChatRoomMemberInputGraphQLDto.java`
```java
public record DemoteChatRoomMemberInputGraphQLDto(Long chatRoomId, String userId) {}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/TransferChatRoomOwnershipInputGraphQLDto.java`
```java
public record TransferChatRoomOwnershipInputGraphQLDto(Long chatRoomId, String newOwnerUserId) {}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/LeaveChatRoomInputGraphQLDto.java`
```java
public record LeaveChatRoomInputGraphQLDto(Long chatRoomId) {}
```

### 5b. Response DTOs

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/RenameChatRoomResponseGraphQLDto.java`
```java
public class RenameChatRoomResponseGraphQLDto {
    private ChatRoomGraphQLDto chatRoom;
    // getter + setter
}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/PromoteChatRoomMemberResponseGraphQLDto.java`
```java
public class PromoteChatRoomMemberResponseGraphQLDto {
    private ChatRoomMemberGraphQLDto member;
    // getter + setter
}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/DemoteChatRoomMemberResponseGraphQLDto.java`
```java
public class DemoteChatRoomMemberResponseGraphQLDto {
    private ChatRoomMemberGraphQLDto member;
    // getter + setter
}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/TransferChatRoomOwnershipResponseGraphQLDto.java`
```java
public class TransferChatRoomOwnershipResponseGraphQLDto {
    private ChatRoomMemberGraphQLDto newOwner;
    private ChatRoomMemberGraphQLDto previousOwner;
    // getters + setters
}
```

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/LeaveChatRoomResponseGraphQLDto.java`
```java
public class LeaveChatRoomResponseGraphQLDto {
    private Long chatRoomId;
    // getter + setter
}
```

---

## 6. `ChatRoomController` Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java`

Add the following `@MutationMapping` methods:

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public RenameChatRoomResponseGraphQLDto renameChatRoom(
        @Argument RenameChatRoomInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    ChatRoom chatRoom = chatRoomService.renameChatRoom(input.chatRoomId(), input.name(), principal);
    RenameChatRoomResponseGraphQLDto response = new RenameChatRoomResponseGraphQLDto();
    response.setChatRoom(conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
    return response;
}

@PreAuthorize("isAuthenticated()")
@MutationMapping
public PromoteChatRoomMemberResponseGraphQLDto promoteChatRoomMember(
        @Argument PromoteChatRoomMemberInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    ChatRoomMember member = chatRoomService.promoteChatRoomMember(input.chatRoomId(), input.userId(), principal);
    PromoteChatRoomMemberResponseGraphQLDto response = new PromoteChatRoomMemberResponseGraphQLDto();
    response.setMember(conversionService.convert(member, ChatRoomMemberGraphQLDto.class));
    return response;
}

@PreAuthorize("isAuthenticated()")
@MutationMapping
public DemoteChatRoomMemberResponseGraphQLDto demoteChatRoomMember(
        @Argument DemoteChatRoomMemberInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    ChatRoomMember member = chatRoomService.demoteChatRoomMember(input.chatRoomId(), input.userId(), principal);
    DemoteChatRoomMemberResponseGraphQLDto response = new DemoteChatRoomMemberResponseGraphQLDto();
    response.setMember(conversionService.convert(member, ChatRoomMemberGraphQLDto.class));
    return response;
}

@PreAuthorize("isAuthenticated()")
@MutationMapping
public TransferChatRoomOwnershipResponseGraphQLDto transferChatRoomOwnership(
        @Argument TransferChatRoomOwnershipInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    TransferOwnershipResult result =
        chatRoomService.transferChatRoomOwnership(input.chatRoomId(), input.newOwnerUserId(), principal);
    TransferChatRoomOwnershipResponseGraphQLDto response = new TransferChatRoomOwnershipResponseGraphQLDto();
    response.setNewOwner(conversionService.convert(result.newOwner(), ChatRoomMemberGraphQLDto.class));
    response.setPreviousOwner(conversionService.convert(result.previousOwner(), ChatRoomMemberGraphQLDto.class));
    return response;
}

@PreAuthorize("isAuthenticated()")
@MutationMapping
public LeaveChatRoomResponseGraphQLDto leaveChatRoom(
        @Argument LeaveChatRoomInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    chatRoomService.leaveChatRoom(input.chatRoomId(), principal);
    LeaveChatRoomResponseGraphQLDto response = new LeaveChatRoomResponseGraphQLDto();
    response.setChatRoomId(input.chatRoomId());
    return response;
}
```

Add the `leaveChatRoom` mutation to `schema.graphqls` in the `Mutation` type:

```graphql
"""
Leave a group chat room. The Owner must transfer ownership before leaving.
"""
leaveChatRoom(input: LeaveChatRoomInput!): LeaveChatRoomResponse!
```

And add the schema types to `chat.graphqls`:

```graphql
input LeaveChatRoomInput {
    chatRoomId: ID!
}

type LeaveChatRoomResponse {
    chatRoomId: ID!
}
```

---

## 7. `ChatMessageServiceImpl` Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java`

### 7a. New constant and helpers

Add a constant and helpers that build chat message resource attributes. The message attributes include both the message sender (for the `message_author` derived role) and the room membership lists (for `chat_room_owner`, `chat_room_admin`, `chat_room_member` derived roles):

```java
private static final String CHAT_MESSAGE_RESOURCE_NAME = "chat-message";

private ResourceAttributeEnricher chatMessageEnricher(UserChatMessage message, Long chatRoomId) {
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        // message_author_id = the message sender (for the 'message_author' derived role in common_roles)
        attrs.put("message_author_id", PermissionAttribute.stringValue(message.getCreatedBy()));
        // chat room membership attributes (for delete moderation by owner/admin)
        attrs.putAll(chatRoomEnricher(chatRoomId).enrich());
        return attrs;
    };
}
```

Note: This helper delegates to `chatRoomEnricher` for the membership attributes. It requires the non-paginated `findByChatRoomId(Long chatRoomId)` method on `ChatRoomMemberRepository` (same method added for the chat room service helper in Section 4a). Note that `message.getCreatedBy()` reads the `AbstractAuditingEntity.createdBy` field (the sender's user ID set by Spring Data auditing).

For the `send` and `read` checks, where no message object yet exists, use `chatRoomEnricher` directly:

```java
private ResourceAttributeEnricher chatRoomMembershipEnricher(Long chatRoomId) {
    return chatRoomEnricher(chatRoomId);
}
```

This is a simple alias for clarity at call sites. Alternatively, call `chatRoomEnricher(chatRoomId)` directly.

### 7b. `getMessages` - replace TODO with Cerbos READ check

Replace the `// todo - send to permission service` comment with a proper Cerbos check. Because messages are already scoped to a room, the check is: is the principal a member of this chat room?

```java
canUserPerformActionStrict(
    permissionService, principal, CHAT_MESSAGE_RESOURCE_NAME, chatRoom,
    PlaygroundResourceAction.READ, chatRoomEnricher(chatRoom.getId()));
```

Remove the `isChatRoomMember` variable that was computed but unused.

### 7c. `getChatMessages` - replace TODO with Cerbos READ check

Replace the `// todo - send to cerbos` comment. Since messages may span multiple rooms, batch the check using the multi-resource overload of `permissionService.hasPermission`. For each distinct chat room, build a `PermissionActionsOnResource` with the room membership attributes. Filter out messages whose room does not pass the READ check.

Implementation sketch:

```java
// Group chat room IDs
Set<Long> chatRoomIds = chatMessages.stream()
    .map(m -> m.getRoom().getId())
    .collect(Collectors.toSet());

// Build permission check for each room (keyed by room id)
List<PermissionActionsOnResource> actionsOnResources = chatRoomIds.stream()
    .map(roomId -> {
        PermissionResource resource = PermissionResource.builder()
            .kind(CHAT_MESSAGE_RESOURCE_NAME)
            .id(roomId.toString())
            .attributes(chatRoomEnricher(roomId).enrich())
            .build();
        return new PermissionActionsOnResource(resource, PlaygroundResourceAction.READ);
    })
    .toList();

Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> results =
    permissionService.hasPermission(
        SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal),
        actionsOnResources);

Set<Long> allowedRoomIds = results.entrySet().stream()
    .filter(e -> Boolean.TRUE.equals(e.getValue().get(PlaygroundResourceAction.READ)))
    .map(e -> Long.valueOf(e.getKey().getId()))
    .collect(Collectors.toSet());

// Filter messages to only those in allowed rooms
return chatMessages.map(msg -> allowedRoomIds.contains(msg.getRoom().getId()) ? msg : null)
    // then filter nulls, or build a new Window; exact Window filtering approach depends on
    // how Window filtering is handled elsewhere in the codebase.
```

Note: The `Window` type does not have a direct `filter` method. The implementor must collect, filter, and reconstruct using the same approach used in `SecurityUtil.filterEntities`. If this becomes complex, a simpler alternative is to fetch `List<ChatRoomMember>` for the current user across all rooms in one query (`chatRoomMemberRepository.findByChatRoomIdInAndUserId`) and only allow rooms where the user is a member, avoiding multiple Cerbos calls.

### 7d. `sendChatMessage` - add SEND authorization

After fetching the chat room, replace the unused `isChatRoomMember` variable with a Cerbos SEND check:

```java
canUserPerformActionStrict(
    permissionService, principal, CHAT_MESSAGE_RESOURCE_NAME, chatRoom,
    PlaygroundResourceAction.SEND, chatRoomEnricher(chatRoom.getId()));
```

Remove the `isChatRoomMember` variable.

### 7e. `updateChatMessage` - add UPDATE authorization

After fetching the chat message and verifying it is a `TextChatMessage`, replace the unused `isChatRoomMember` variable with a Cerbos UPDATE check on the message:

```java
if (!(chatMessage instanceof UserChatMessage userChatMessage)) {
    throw new IllegalArgumentException("Only user messages can be updated");
}

canUserPerformActionStrict(
    permissionService, principal, CHAT_MESSAGE_RESOURCE_NAME, userChatMessage,
    PlaygroundResourceAction.UPDATE, chatMessageEnricher(userChatMessage, chatRoom.getId()));
```

Remove the `isChatRoomMember` variable.

### 7f. `deleteMessage` - add DELETE authorization

After fetching the chat message and verifying it is a `UserChatMessage`, replace the unused `isChatRoomMember` variable with a Cerbos DELETE check:

```java
canUserPerformActionStrict(
    permissionService, principal, CHAT_MESSAGE_RESOURCE_NAME, userChatMessage,
    PlaygroundResourceAction.DELETE, chatMessageEnricher(userChatMessage, chatRoom.getId()));
```

Remove the `isChatRoomMember` variable.

---

## 8. Repository Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/repository/ChatRoomMemberRepository.java`

Add one new method returning a non-paginated list. This is used by the attribute-building helpers in both services to fetch all members of a room before making Cerbos calls:

```java
List<ChatRoomMember> findByChatRoomId(Long chatRoomId);
```

This method is separate from the existing `findByChatRoomId(Long, ScrollPosition, Limit, Sort)` overload (Spring Data disambiguates by parameter count). It returns all members without pagination. This is appropriate because chat room membership is bounded in practice and the list is only used to build Cerbos attributes.

---

## 9. `ChatMessageService` Interface Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/ChatMessageService.java`

No new method signatures needed. All changes are internal to `ChatMessageServiceImpl`.

---

## 10. `ChatRoomService` Interface Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/ChatRoomService.java`

Add the following method signatures:

```java
ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal);

ChatRoomMember promoteChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);

ChatRoomMember demoteChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);

TransferOwnershipResult transferChatRoomOwnership(
    Long chatRoomId, String newOwnerUserId, PlaygroundPrincipal principal);

void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal);
```

---

## 11. DM-Specific Enforcement Summary

Direct message chat rooms (`DirectMessageChatRoom`) have both participants assigned MEMBER role. The following operations must be explicitly rejected with `IllegalArgumentException` at the service layer before any Cerbos check:

| Operation | DM guard location |
|---|---|
| `addChatRoomMember` | Already present: throws `IllegalArgumentException` |
| `removeChatRoomMember` | Already present: throws `IllegalArgumentException` |
| `renameChatRoom` | New guard in `renameChatRoom` service method |
| `promoteChatRoomMember` | New guard in `promoteChatRoomMember` service method |
| `demoteChatRoomMember` | New guard in `demoteChatRoomMember` service method |
| `transferChatRoomOwnership` | New guard in `transferChatRoomOwnership` service method |
| `leaveChatRoom` | New guard in `leaveChatRoom` service method |

The DM guards use `instanceof DirectMessageChatRoom` checks, consistent with the existing pattern in `addChatRoomMember` and `removeChatRoomMember`.

---

## 12. Admin-on-Admin Restriction Detail

The rule "Admins can only kick Members, not other Admins or the Owner" is a two-entity rule: it depends on both the actor's role and the target's role. Cerbos policies model the actor's relationship to the resource, not a target user's role within the same resource. Therefore this rule is enforced entirely in `ChatRoomServiceImpl.removeChatRoomMember` as described in Section 4d.

The enforcement flow:
1. Cerbos checks that the actor has the `chat_room_admin` or `chat_room_owner` derived role (i.e., the `remove` action is permitted).
2. The service fetches both the principal's `ChatRoomMember` record and the target's `ChatRoomMember` record.
3. If the principal is an ADMIN and the target's role is ADMIN or OWNER, throw `AccessDeniedException`.
4. Additionally, no user can remove the OWNER directly via `removeChatRoomMember` (the Owner must transfer or delete the room).

---

## 13. `PlaygroundResourceAction` Enum - Updated Complete List

After this PR, the enum contains:

```
READ, CREATE, UPDATE, DELETE,
START, END,
ADD, REMOVE, CONFIRM,
PROMOTE, DEMOTE, TRANSFER, LEAVE, SEND
```

---

## 14. Testing Approach

Tests live in `/home/kevinlee/workspace/playground/playground-backend/src/test/java/`.

Since there are no existing integration tests for the chat module, add unit tests for the service layer using Mockito. A future integration test with a real Cerbos container would be more authoritative, but unit tests covering the service logic are the minimum required for this PR.

### Test class: `ChatRoomServiceImplTest`

File: `/home/kevinlee/workspace/playground/playground-backend/src/test/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImplTest.java`

Test scenarios:

**`removeChatRoomMember` tests:**
- Admin removes a Member: succeeds
- Admin removes another Admin: throws `AccessDeniedException`
- Admin removes the Owner: throws `AccessDeniedException`
- Owner removes an Admin: succeeds
- Owner removes the Owner (self): throws `IllegalArgumentException` (Owner cannot be removed)
- Non-member calls remove: Cerbos denies, throws `AccessDeniedException`

**`addChatRoomMember` tests:**
- Owner adds a new member: succeeds
- Admin adds a new member: succeeds
- Member tries to add someone: Cerbos denies, throws `AccessDeniedException`
- Adding to a DM: throws `IllegalArgumentException`

**`promoteChatRoomMember` tests:**
- Owner promotes a Member to Admin: succeeds
- Owner tries to promote an Admin: throws `IllegalArgumentException`
- Admin tries to promote: Cerbos denies, throws `AccessDeniedException`
- Promote in a DM: throws `IllegalArgumentException`

**`demoteChatRoomMember` tests:**
- Owner demotes an Admin to Member: succeeds
- Owner tries to demote a Member: throws `IllegalArgumentException`
- Admin tries to demote: Cerbos denies, throws `AccessDeniedException`
- Demote in a DM: throws `IllegalArgumentException`

**`transferChatRoomOwnership` tests:**
- Owner transfers to a Member: new Member becomes Owner, old Owner becomes Member
- Owner transfers to an Admin: new Admin becomes Owner, old Owner becomes Member
- Owner transfers to themselves: throws `IllegalArgumentException`
- Owner transfers to a non-member: throws `ResourceNotFoundException`
- Admin tries to transfer: Cerbos denies, throws `AccessDeniedException`
- Transfer in a DM: throws `IllegalArgumentException`

**`leaveChatRoom` tests:**
- A Member leaves: succeeds, system message posted, event broadcast
- An Admin leaves: succeeds
- Owner tries to leave without transferring: throws `IllegalArgumentException`
- Non-member tries to leave: Cerbos denies, throws `AccessDeniedException`
- Leave from a DM: throws `IllegalArgumentException`

**`renameChatRoom` tests:**
- Owner renames: succeeds
- Admin renames: succeeds
- Member tries to rename: Cerbos denies, throws `AccessDeniedException`
- Rename a DM: throws `IllegalArgumentException`

### Test class: `ChatMessageServiceImplTest`

File: `/home/kevinlee/workspace/playground/playground-backend/src/test/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImplTest.java`

Test scenarios:

**`sendChatMessage` tests:**
- Member of the room sends: succeeds
- Non-member tries to send: Cerbos denies, throws `AccessDeniedException`

**`updateChatMessage` tests:**
- Sender updates their own message: succeeds
- Another member tries to update someone else's message: Cerbos denies, throws `AccessDeniedException`
- Non-member tries to update: Cerbos denies, throws `AccessDeniedException`

**`deleteMessage` tests:**
- Sender deletes their own message: succeeds
- Room Owner deletes a member's message: succeeds
- Room Admin deletes a member's message: succeeds
- A plain Member tries to delete another member's message: Cerbos denies, throws `AccessDeniedException`
- Admin tries to delete the Owner's message: succeeds (message moderation works at Admin+ level regardless of target)

**`getMessages` tests:**
- Room member reads messages: succeeds, returns window
- Non-member tries to read: Cerbos denies, throws `AccessDeniedException`

### Mocking strategy

Use `@ExtendWith(MockitoExtension.class)`. Mock `PermissionService` to return a controlled `Map<PlaygroundResourceAction, Boolean>`. Mock `ChatRoomMemberRepository` to return controlled `ChatRoomMember` objects with specific roles. This keeps tests fast and independent of Cerbos container availability.

---

## 15. Files Changed Summary

| File | Change type |
|---|---|
| `cerbos/policies/chat_room.yaml` | Replace entirely - full role-based rules |
| `cerbos/policies/chat_message.yaml` | New file |
| `cerbos/policies/derived_roles_chat.yaml` | New file (owned by PR 1, verified here) |
| `src/main/resources/graphql/schema.graphqls` | Add 5 new mutations to `Mutation` type |
| `src/main/resources/graphql/chat.graphqls` | Add 5 input/response type pairs |
| `PlaygroundResourceAction.java` | Add PROMOTE, DEMOTE, TRANSFER, LEAVE, SEND |
| `ChatRoomMemberRepository.java` | Add `findByChatRoomId(Long)` non-paginated overload |
| `ChatRoomService.java` | Add 5 new method signatures |
| `ChatRoomServiceImpl.java` | Add auth checks to existing methods; add 5 new methods; add attribute-building helpers |
| `ChatMessageServiceImpl.java` | Add auth checks to all 4 operations; add attribute-building helpers |
| `TransferOwnershipResult.java` | New service DTO record |
| Input DTO records (5 new) | `RenameChatRoomInputGraphQLDto`, `PromoteChatRoomMemberInputGraphQLDto`, `DemoteChatRoomMemberInputGraphQLDto`, `TransferChatRoomOwnershipInputGraphQLDto`, `LeaveChatRoomInputGraphQLDto` |
| Response DTO classes (5 new) | `RenameChatRoomResponseGraphQLDto`, `PromoteChatRoomMemberResponseGraphQLDto`, `DemoteChatRoomMemberResponseGraphQLDto`, `TransferChatRoomOwnershipResponseGraphQLDto`, `LeaveChatRoomResponseGraphQLDto` |
| `ChatRoomController.java` | Add 5 new `@MutationMapping` methods |
| `ChatRoomServiceImplTest.java` | New test class |
| `ChatMessageServiceImplTest.java` | New test class |
