# Schema Design — Spring GraphQL

> Reference for: GraphQL schema design in this Spring Boot 4 project
> Load when: Creating types, interfaces, unions, enums, input types, nullability decisions

## Schema File Organization

Schemas live in `src/main/resources/graphql/` and are auto-discovered by Spring GraphQL:

```
src/main/resources/graphql/
  schema.graphqls          # Root Query, Mutation, Subscription types
  chat.graphqls            # Chat types, rooms, messages, events
  user.graphqls            # User types, follows, notifications
  user-preferences.graphqls# User preferences types
  follow-request.graphqls  # Follow request types
  game.graphqls            # Game types, participants, metadata
  game-media.graphqls      # Game media types (images, videos, links)
  statistics.graphqls      # Box score types
  resource.graphqls        # Resource types (images, files)
  errors.graphqls          # Shared error types
  user-ical.graphqls       # The person's calendar feed token
  league-common.graphqls   # Types shared by leagues, groups and organizations
  league/                  # Leagues, seasons, teams, results, organizations
  group/                   # Groups, game series, RSVPs
  invite/                  # Invitations
```

Organize by domain: each file holds one area of a Spring Modulith module.

## Node Interface

All entity types implement `Node`:

```graphql
interface Node {
  id: ID!
}

type Game implements Node {
  id: ID!
  startDate: DateTime!
  sportType: SportType!
}
```

IDs are unique **per-type only**. Do not implement a generic `node(id: ID!)` query — there's no global ID registry.

## Relay Connections

Every paginated list uses the connection pattern:

```graphql
interface Edge {
  cursor: String!
  node: Node!
}

interface Connection {
  edges: [Edge!]!
  pageInfo: PageInfo!
}

type PageInfo {
  hasNextPage: Boolean!
  hasPreviousPage: Boolean!
  startCursor: String
  endCursor: String
}

type GameEdge implements Edge {
  node: Game!
  cursor: String!
}

type GameConnection implements Connection {
  edges: [GameEdge!]!
  pageInfo: PageInfo!
}
```

Never add `totalCount` to Connection types — it requires an expensive `COUNT(*)` and the frontend doesn't need it.

## Interfaces and Unions

Use interfaces for types that share fields and behavior:

```graphql
interface ChatRoom implements Node {
  id: ID!
  members(first: Int, after: String, last: Int, before: String): ChatRoomMemberConnection!
  chatMessages(first: Int, after: String, last: Int, before: String): ChatMessageConnection!
}

type DirectMessageChatRoom implements ChatRoom & Node {
  id: ID!
  members(first: Int, after: String, last: Int, before: String): ChatRoomMemberConnection!
  chatMessages(first: Int, after: String, last: Int, before: String): ChatMessageConnection!
}

type GroupChatRoom implements ChatRoom & Node {
  id: ID!
  name: String!
  members(first: Int, after: String, last: Int, before: String): ChatRoomMemberConnection!
  chatMessages(first: Int, after: String, last: Int, before: String): ChatMessageConnection!
}
```

Use unions when types don't share fields:

```graphql
union IndividualParticipantWho = User | GuestParticipant | HiddenUser
```

## Input Types

### Standard Mutations

Wrap mutation arguments in a single input type and return a union of the response type and the errors:

```graphql
input CancelGameInput {
  gameId: ID!
  reason: String
}

type CancelGameResponse {
  game: Game!
}

union CancelGameResult = CancelGameResponse | RefusedError

type Mutation {
  cancelGame(input: CancelGameInput!): CancelGameResult!
}
```

### @oneOf Inputs

When exactly one variant must be provided:

```graphql
input SendChatMessageInput @oneOf {
  textMessage: SendTextChatMessageInput
  mediaMessage: SendMediaChatMessageInput
}

input SendTextChatMessageInput {
  chatRoomId: ID!
  content: String!
  replyToId: ID
}
```

Use `@oneOf` when an operation needs to identify an entity that could be one of multiple types, instead of relying on global IDs.

## Enums

```graphql
enum SportType {
  BASEBALL
  BASKETBALL
  FOOTBALL
  TENNIS
  PICKLEBALL
  VOLLEYBALL
}

enum GameStatus {
  SCHEDULED
  IN_PROGRESS
  COMPLETE
  FINALIZED
  CANCELLED
  FORFEITED
}

enum ChatRoomRole {
  OWNER
  ADMIN
  MEMBER
}
```

Map to Java enums with `@Enumerated(EnumType.STRING)` in JPA entities.

## Nullability Conventions

```graphql
type Game implements Node {
  # Non-nullable: guaranteed to exist
  id: ID!
  sportType: SportType!
  startDate: DateTime!

  # Nullable: optional or may not exist yet
  endDate: DateTime
  description: String

  # Non-null connection (always exists, may be empty)
  participants(first: Int, after: String, last: Int, before: String): GameParticipantConnection!
}
```

Rules of thumb:
- `!` on fields that always exist when the parent exists
- Nullable for optional or lazy-loaded fields
- `[Type!]!` for lists — the list always exists (possibly empty), items are non-null
- Connection fields are `!` (an empty connection, not null) unless null carries a meaning the field's description states, as `User.followers`/`following` are null when the viewer may not see the list

## Subscriptions

```graphql
type Subscription {
  chatEvents: ChatEvent!
  notificationEvents: NotificationEvent!
  gameEvents(gameId: ID!): GameEvent!
}
```

Subscription return types are typically interfaces or unions representing event streams:

```graphql
interface ChatEvent {
  chatRoomId: ID!
  chatRoom: ChatRoom
  createdDate: DateTime!
}

interface ChatMessageEvent implements ChatEvent {
  chatRoomId: ID!
  chatRoom: ChatRoom
  createdDate: DateTime!
  chatMessage: ChatMessage!
}

type ChatRoomMemberAddedEvent implements ChatEvent {
  chatRoomId: ID!
  chatRoom: ChatRoom
  createdDate: DateTime!
  member: ChatRoomMember!
}
```

## Design Principles

1. **Model the domain, not the database** — GraphQL types should reflect business concepts
2. **Connections for any list that could grow** — use Relay connections, not bare lists
3. **Prefer interfaces over unions** when types share fields
4. **Input types are flat** — avoid deep nesting in inputs
5. **One input per mutation** — wrap all arguments in a single input type
6. **Result unions for mutations** — return a union of a response wrapper and the errors, not the entity directly
7. **Document with descriptions** — add `""" ... """` descriptions to types and fields
8. **No internal details in schema** — don't expose database columns, internal IDs, or implementation
