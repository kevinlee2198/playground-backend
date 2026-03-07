# GraphQL Schema Error Design

## Summary

Add typed, schema-level errors to all GraphQL mutations using the **result union** pattern. Each mutation returns a union of its success type and the specific error types it can produce. All error types implement a common `Error` interface. Queries remain nullable (idiomatic GraphQL). Authentication/authorization errors stay in the `errors` array.

## Design Decisions

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Error pattern | Result unions | Type-safe, self-documenting, used by Shopify/GitHub |
| Error granularity | Per-operation | Each mutation lists exactly which errors it can return |
| Common interface | `interface Error { message: String! }` | Clients can always fallback to `... on Error { message }` |
| Queries | Stay nullable | Idiomatic GraphQL; queries rarely fail beyond "not found" |
| Auth errors | Stay in `errors` array | Infrastructure concern, not domain logic |
| Schema organization | New `errors.graphqls` file | Centralized error types, result unions in domain files |

## Core Schema Pattern

```graphql
# errors.graphqls
interface Error {
  message: String!
}
```

```graphql
# Per mutation in domain .graphqls files
union CreateGameResult = CreateGameResponse | InvalidSportConfigError

# In Mutation type
createGame(input: CreateGameInput!): CreateGameResult!
```

## Error Types by Domain

### Game Domain

**Game CRUD:**

```graphql
union CreateGameResult = CreateGameResponse | InvalidSportConfigError
union UpdateGameResult = UpdateGameResponse | GameNotFoundError | InvalidSportConfigError | InvalidDateRangeError
union DeleteGameResult = DeleteGameResponse | GameNotFoundError
```

**Game Lifecycle:**

```graphql
union StartGameResult = StartGameResponse | GameNotFoundError | InvalidGameStatusTransitionError
union EndGameResult = EndGameResponse | GameNotFoundError | InvalidGameStatusTransitionError
union FinalizeGameResultsResult = FinalizeGameResultsResponse | GameNotFoundError
union UnfinalizeGameResultsResult = UnfinalizeGameResultsResponse | GameNotFoundError
```

**Game Participants:**

```graphql
union AddGameParticipantResult = AddGameParticipantResponse | GameNotFoundError | PlayerNotFoundError | InvalidParticipantTypeError
union AddGameParticipantsResult = AddGameParticipantsResponse | GameNotFoundError | PlayerNotFoundError | InvalidParticipantTypeError
union UpdateGameParticipantResult = UpdateGameParticipantResponse | GameNotFoundError | ParticipantNotFoundError
union UpdateGameParticipantsResult = UpdateGameParticipantsResponse | GameNotFoundError | ParticipantNotFoundError
union RemoveGameParticipantResult = RemoveGameParticipantResponse | GameNotFoundError | ParticipantNotFoundError
union RemoveGameParticipantsResult = RemoveGameParticipantsResponse | GameNotFoundError | ParticipantNotFoundError

union AddPlayerToTeamInstanceResult = AddPlayerToTeamInstanceResponse | TeamInstanceNotFoundError | PlayerNotFoundError
union AddPlayersToTeamInstanceResult = AddPlayersToTeamInstanceResponse | TeamInstanceNotFoundError | PlayerNotFoundError
union RemovePlayerFromTeamInstanceResult = RemovePlayerFromTeamInstanceResponse | TeamInstanceNotFoundError | PlayerNotFoundError
union RemovePlayersFromTeamInstanceResult = RemovePlayersFromTeamInstanceResponse | TeamInstanceNotFoundError | PlayerNotFoundError
```

**Game Error Types:**

```graphql
type GameNotFoundError implements Error {
  message: String!
  gameId: ID!
}

type InvalidSportConfigError implements Error {
  message: String!
}

type InvalidDateRangeError implements Error {
  message: String!
}

type InvalidGameStatusTransitionError implements Error {
  message: String!
  currentStatus: GameStatus!
}

type PlayerNotFoundError implements Error {
  message: String!
  playerId: ID
  playerIds: [ID!]
}

type ParticipantNotFoundError implements Error {
  message: String!
  participantId: ID!
}

type TeamInstanceNotFoundError implements Error {
  message: String!
  teamInstanceId: ID!
}

type InvalidParticipantTypeError implements Error {
  message: String!
}
```

### Player Domain

```graphql
union CreatePlayerResult = CreatePlayerResponse | PlayerAlreadyExistsError
union UpdatePlayerResult = UpdatePlayerResponse | PlayerNotFoundError
union DeletePlayerResult = DeletePlayerResponse | PlayerNotFoundError

type PlayerAlreadyExistsError implements Error {
  message: String!
}
```

### Livestream Domain

```graphql
union StartLivestreamResult = StartLivestreamResponse | GameNotFoundError
union EndLivestreamResult = EndLivestreamResponse | LivestreamNotFoundError
union UpdateLivestreamResult = UpdateLivestreamResponse | LivestreamNotFoundError

type LivestreamNotFoundError implements Error {
  message: String!
  livestreamId: ID!
}
```

### User/Friendship Domain

```graphql
union SendFriendRequestResult = SendFriendRequestResponse | UserNotFoundError | SelfActionError | FriendshipAlreadyExistsError
union AcceptFriendRequestResult = AcceptFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union DeclineFriendRequestResult = DeclineFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union UnfriendResult = UnfriendResponse | SelfActionError
union CancelFriendRequestResult = CancelFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union BlockUserResult = BlockUserResponse | SelfActionError | UserBlockedYouError
union UnblockUserResult = UnblockUserResponse | BlockNotFoundError
```

**User/Friendship Error Types:**

```graphql
type UserNotFoundError implements Error {
  message: String!
  userId: ID!
}

type SelfActionError implements Error {
  message: String!
}

type FriendshipAlreadyExistsError implements Error {
  message: String!
  currentStatus: FriendshipStatus!
}

type FriendRequestNotFoundError implements Error {
  message: String!
}

type InvalidFriendshipStateError implements Error {
  message: String!
  currentStatus: FriendshipStatus!
}

type UserBlockedYouError implements Error {
  message: String!
}

type BlockNotFoundError implements Error {
  message: String!
}
```

### Chat/Notification Domain

```graphql
union CreateDirectMessageResult = CreateDirectMessageResponse | UserBlockedError
union CreateGroupChatResult = CreateGroupChatResponse | EmptyChatRoomError
union AddChatRoomMemberResult = AddChatRoomMemberResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError
union RemoveChatRoomMemberResult = RemoveChatRoomMemberResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError | CannotRemoveOwnerError | InsufficientRoleError
union RenameChatRoomResult = RenameChatRoomResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError
union UpdateChatRoomMemberRoleResult = UpdateChatRoomMemberRoleResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError | InvalidRoleTransitionError
union LeaveChatRoomResult = LeaveChatRoomResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError | OwnerCannotLeaveError
union SendChatMessageResult = SendChatMessageResponse | ChatRoomNotFoundError
union UpdateChatMessageResult = UpdateChatMessageResponse | ChatMessageNotFoundError | MessageNotEditableError
union DeleteChatMessageResult = DeleteChatMessageResponse | ChatMessageNotFoundError
```

**Chat Error Types:**

```graphql
type ChatRoomNotFoundError implements Error {
  message: String!
  chatRoomId: ID!
}

type ChatMessageNotFoundError implements Error {
  message: String!
}

type DirectMessageNotAllowedError implements Error {
  message: String!
}

type UserBlockedError implements Error {
  message: String!
}

type EmptyChatRoomError implements Error {
  message: String!
}

type CannotRemoveOwnerError implements Error {
  message: String!
}

type InsufficientRoleError implements Error {
  message: String!
}

type InvalidRoleTransitionError implements Error {
  message: String!
  currentRole: ChatRoomRole!
  requestedRole: ChatRoomRole!
}

type OwnerCannotLeaveError implements Error {
  message: String!
}

type MessageNotEditableError implements Error {
  message: String!
}
```

### Notification Domain

```graphql
union ReadNotificationsResult = ReadNotificationsResponse | NotificationNotFoundError

type NotificationNotFoundError implements Error {
  message: String!
}
```

### Statistic Domain

```graphql
union SaveBasketballBoxScoreResult = SaveBasketballBoxScoreResponse | GameNotFoundError | InvalidSportTypeError
union SaveBasketballBoxScoresResult = SaveBasketballBoxScoresResponse | GameNotFoundError | InvalidSportTypeError

type InvalidSportTypeError implements Error {
  message: String!
  expectedSportType: SportType!
  actualSportType: SportType!
}
```

### Resource Domain

```graphql
union RequestUploadResult = RequestUploadResponse | InvalidUploadContextError
union ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError
union DeleteResourceResult = DeleteResourceResponse | ResourceNotFoundError

type ResourceNotFoundError implements Error {
  message: String!
}

type InvalidUploadContextError implements Error {
  message: String!
}
```

## Java Implementation Pattern

### Error Records

Each GraphQL error type maps to a Java record:

```java
public record GameNotFoundError(String message, Long gameId) {}
public record InvalidGameStatusTransitionError(String message, GameStatus currentStatus) {}
```

### Controller Pattern

Controllers catch domain exceptions and return the appropriate error record:

```java
@MutationMapping
public Object startGame(@Argument StartGameInputGraphQLDto input) {
    try {
        Game game = gameLifecycleService.startGame(input.id(), input.startDate());
        return new StartGameResponseGraphQLDto(gameToGraphQLDto.convert(game));
    } catch (GameNotFoundException e) {
        return new GameNotFoundError(e.getMessage(), e.getGameId());
    } catch (InvalidGameStatusTransitionException e) {
        return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
    }
}
```

### Union Type Resolution

Spring GraphQL resolves union members by matching Java class names to GraphQL type names. Record names match schema type names exactly, so no custom `TypeResolver` is needed.

## What Changes

1. **Schema**: Add `errors.graphqls`, add result unions to domain files, change mutation return types from `ResponseType!` to `ResultUnion!`
2. **Java**: Add error record classes per module, update controllers to catch domain exceptions and return error records
3. **Exceptions**: Add/refine domain-specific exception classes in service layer (e.g., `GameNotFoundException` instead of generic `ResourceNotFoundException` where extra context is needed)

## What Does NOT Change

- **Service layer**: Still throws exceptions
- **Repository layer**: Unchanged
- **Queries**: Stay nullable, no result unions
- **Auth errors**: Stay in `errors` array via `GraphQLExceptionAdvice`
- **`GraphQLExceptionAdvice`**: Keeps auth/infrastructure error handlers

## Client Usage

```graphql
mutation StartGame($input: StartGameInput!) {
  startGame(input: $input) {
    ... on StartGameResponse {
      game { id gameStatus startDate }
    }
    ... on InvalidGameStatusTransitionError {
      message
      currentStatus
    }
    ... on GameNotFoundError {
      message
      gameId
    }
    ... on Error {
      message
    }
  }
}
```

The `... on Error` fragment acts as a catch-all for any unhandled error type in the union.
