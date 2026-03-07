# GraphQL Schema Errors Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Add typed, schema-level errors to all GraphQL mutations using result unions with a common `Error` interface.

**Architecture:** Each mutation returns a `union XxxResult = XxxResponse | ErrorTypeA | ErrorTypeB`. Error types are Java records. Controllers catch service exceptions and return error records. Spring GraphQL resolves union members by matching Java class name to GraphQL type name. Service layer is unchanged.

**Tech Stack:** Spring GraphQL, Java 21 records, GraphQL schema-first

**Design doc:** `.claudedoc/0027-graphql-errors/design.md`

---

### Task 1: Foundation — Error Interface & Schema Infrastructure

**Files:**
- Create: `src/main/resources/graphql/errors.graphqls`

**Step 1: Create `errors.graphqls` with the `Error` interface and all error types**

```graphql
"""
Common interface for all domain errors returned as part of result unions.
Clients can use `... on Error { message }` as a catch-all.
Infrastructure errors (UNAUTHORIZED, FORBIDDEN) remain in the GraphQL errors array.
"""
interface Error {
  message: String!
}

# ============================================================================
# Game Errors
# ============================================================================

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

# ============================================================================
# Player Errors
# ============================================================================

type PlayerAlreadyExistsError implements Error {
  message: String!
}

# ============================================================================
# Livestream Errors
# ============================================================================

type LivestreamNotFoundError implements Error {
  message: String!
  livestreamId: ID!
}

# ============================================================================
# User / Friendship Errors
# ============================================================================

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

# ============================================================================
# Chat Errors
# ============================================================================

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

# ============================================================================
# Notification Errors
# ============================================================================

type NotificationNotFoundError implements Error {
  message: String!
}

# ============================================================================
# Statistic Errors
# ============================================================================

type InvalidSportTypeError implements Error {
  message: String!
  expectedSportType: SportType!
  actualSportType: SportType!
}

# ============================================================================
# Resource Errors
# ============================================================================

type ResourceNotFoundError implements Error {
  message: String!
}

type InvalidUploadContextError implements Error {
  message: String!
}
```

**Step 2: Run build to verify schema compiles**

Run: `./gradlew classes`
Expected: BUILD SUCCESSFUL (error types are defined but not yet used in unions)

**Step 3: Commit**

```
feat(graphql): add Error interface and all error types to schema
```

---

### Task 2: Game Domain — Schema Unions, Error Records, Controller Changes

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls` — add result unions, change mutation return types
- Modify: `src/main/resources/graphql/schema.graphqls` — update Mutation type return types for game mutations
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/` — package for shared error records
- Create error record files (one per error type that carries structured data)
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java` — add try/catch, return `Object`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java` — add try/catch, return `Object`

**Step 1: Add result unions to `game.graphqls`**

Add at the end of `game.graphqls`:

```graphql
# ============================================================================
# Result Unions
# ============================================================================

union CreateGameResult = CreateGameResponse | InvalidSportConfigError
union UpdateGameResult = UpdateGameResponse | GameNotFoundError | InvalidSportConfigError | InvalidDateRangeError
union DeleteGameResult = DeleteGameResponse | GameNotFoundError
union StartGameResult = StartGameResponse | GameNotFoundError | InvalidGameStatusTransitionError
union EndGameResult = EndGameResponse | GameNotFoundError | InvalidGameStatusTransitionError
union FinalizeGameResultsResult = FinalizeGameResultsResponse | GameNotFoundError
union UnfinalizeGameResultsResult = UnfinalizeGameResultsResponse | GameNotFoundError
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

**Step 2: Update `schema.graphqls` — change game mutation return types**

Change each game mutation from `XxxResponse!` to `XxxResult!`:

```graphql
createGame(input: CreateGameInput!): CreateGameResult!
updateGame(input: UpdateGameInput!): UpdateGameResult!
deleteGame(input: DeleteGameInput!): DeleteGameResult!
startGame(input: StartGameInput!): StartGameResult!
endGame(input: EndGameInput!): EndGameResult!
finalizeGameResults(input: FinalizeGameResultsInput!): FinalizeGameResultsResult!
unfinalizeGameResults(input: UnfinalizeGameResultsInput!): UnfinalizeGameResultsResult!
addGameParticipant(input: AddGameParticipantInput!): AddGameParticipantResult!
addGameParticipants(input: AddGameParticipantsInput!): AddGameParticipantsResult!
updateGameParticipant(input: UpdateGameParticipantInput!): UpdateGameParticipantResult!
updateGameParticipants(input: UpdateGameParticipantsInput!): UpdateGameParticipantsResult!
removeGameParticipant(input: RemoveGameParticipantInput!): RemoveGameParticipantResult!
removeGameParticipants(input: RemoveGameParticipantsInput!): RemoveGameParticipantsResult!
addPlayerToTeamInstance(input: AddPlayerToTeamInstanceInput!): AddPlayerToTeamInstanceResult!
addPlayersToTeamInstance(input: AddPlayersToTeamInstanceInput!): AddPlayersToTeamInstanceResult!
removePlayerFromTeamInstance(input: RemovePlayerFromTeamInstanceInput!): RemovePlayerFromTeamInstanceResult!
removePlayersFromTeamInstance(input: RemovePlayersFromTeamInstanceInput!): RemovePlayersFromTeamInstanceResult!
```

**Step 3: Create error record classes**

Create package `src/main/java/com/wilton/playground/common/controller/dto/error/` and add one record per error type. These are shared across modules since the same error type (e.g. `GameNotFoundError`) may appear in multiple result unions.

Each record's class name MUST exactly match its GraphQL type name for Spring GraphQL union resolution.

Example records:

```java
// GameNotFoundError.java
package com.wilton.playground.common.controller.dto.error;

public record GameNotFoundError(String message, Long gameId) {}

// InvalidSportConfigError.java
public record InvalidSportConfigError(String message) {}

// InvalidDateRangeError.java
public record InvalidDateRangeError(String message) {}

// InvalidGameStatusTransitionError.java
import com.wilton.playground.common.core.GameStatus;
public record InvalidGameStatusTransitionError(String message, GameStatus currentStatus) {}

// PlayerNotFoundError.java
import java.util.List;
public record PlayerNotFoundError(String message, Long playerId, List<Long> playerIds) {}

// ParticipantNotFoundError.java
public record ParticipantNotFoundError(String message, Long participantId) {}

// TeamInstanceNotFoundError.java
public record TeamInstanceNotFoundError(String message, Long teamInstanceId) {}

// InvalidParticipantTypeError.java
public record InvalidParticipantTypeError(String message) {}
```

Create ALL error records from the design doc at this point (not just game ones). This includes all types from `errors.graphqls`: `PlayerAlreadyExistsError`, `LivestreamNotFoundError`, `UserNotFoundError`, `SelfActionError`, `FriendshipAlreadyExistsError`, `FriendRequestNotFoundError`, `InvalidFriendshipStateError`, `UserBlockedYouError`, `BlockNotFoundError`, `ChatRoomNotFoundError`, `ChatMessageNotFoundError`, `DirectMessageNotAllowedError`, `UserBlockedError`, `EmptyChatRoomError`, `CannotRemoveOwnerError`, `InsufficientRoleError`, `InvalidRoleTransitionError`, `OwnerCannotLeaveError`, `MessageNotEditableError`, `NotificationNotFoundError`, `InvalidSportTypeError`, `ResourceNotFoundError`, `InvalidUploadContextError`.

**Step 4: Update `GameController.java`**

Change all mutation return types from specific response DTOs to `Object`. Add try/catch blocks.

The `ResourceNotFoundException` already has `getFieldValue()` which returns the ID. The service throws `IllegalStateException` from `GameStatus.transition()` — for `InvalidGameStatusTransitionError` we need the `currentStatus`. Since the service already loaded the game, the simplest approach is to catch `IllegalStateException` and parse context, or better: update `GameStatus.transition()` to throw a new `InvalidGameStatusTransitionException` that carries `currentStatus`.

For Game CRUD & lifecycle mutations, update the controller pattern from:

```java
// BEFORE
@MutationMapping
public StartGameResponseGraphQLDto startGame(...) {
    Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
    StartGameResponseGraphQLDto response = new StartGameResponseGraphQLDto();
    response.setGame(toGameGraphQLDto(game));
    return response;
}

// AFTER
@MutationMapping
public Object startGame(...) {
    try {
        Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
        StartGameResponseGraphQLDto response = new StartGameResponseGraphQLDto();
        response.setGame(toGameGraphQLDto(game));
        return response;
    } catch (ResourceNotFoundException e) {
        return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
    } catch (IllegalStateException e) {
        // GameStatus.transition() throws IllegalStateException for invalid transitions.
        // We don't have currentStatus here, so either:
        // (a) Create InvalidGameStatusTransitionException in service, or
        // (b) Return a simpler error.
        // Prefer (a): create the exception, update GameStatus to throw it.
        return new InvalidGameStatusTransitionError(e.getMessage(), /* currentStatus from exception */);
    }
}
```

**Decision: create domain-specific exceptions where error records need structured data beyond `message`.**

New exception classes to create in `common/exception/`:
- `InvalidGameStatusTransitionException(GameStatus currentStatus)` — thrown by `GameStatus.transition()`
- `InvalidSportConfigException` — thrown by `GameServiceImpl.validateSportSubtype()`
- `InvalidDateRangeException` — thrown by `GameServiceImpl.updateGame()`

These replace the generic `IllegalArgumentException`/`IllegalStateException` thrown in those spots.

Similarly update `GameParticipantController` for all participant mutations.

**Step 5: Update `GameStatus.java` to throw `InvalidGameStatusTransitionException`**

Modify: `src/main/java/com/wilton/playground/common/core/GameStatus.java`

Replace `throw new IllegalStateException(...)` with `throw new InvalidGameStatusTransitionException(this)`.

**Step 6: Update service methods to throw specific exceptions**

In `GameServiceImpl`:
- `validateSportSubtype()`: throw `InvalidSportConfigException` instead of `IllegalArgumentException`
- `updateGame()` date validation: throw `InvalidDateRangeException` instead of `IllegalStateException`

In `GameParticipantServiceImpl`:
- "does not support individual participants" / "does not support teams": throw `InvalidParticipantTypeException` instead of `IllegalArgumentException`

**Step 7: Run tests**

Run: `./gradlew test`
Expected: All existing service tests that assert `IllegalStateException` / `IllegalArgumentException` will need updating to the new exception types. Fix them.

**Step 8: Run build**

Run: `./gradlew classes`
Expected: BUILD SUCCESSFUL

**Step 9: Commit**

```
feat(graphql): add result unions for game mutations with typed errors
```

---

### Task 3: Player & Livestream Domains

**Files:**
- Modify: `src/main/resources/graphql/player.graphqls` — add result unions (create this file or add to existing)
- Modify: `src/main/resources/graphql/livestream.graphqls` — add result unions
- Modify: `src/main/resources/graphql/schema.graphqls` — update player and livestream mutation return types
- Modify: `src/main/java/com/wilton/playground/core/controller/PlayerController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/LivestreamController.java`

**Step 1: Check if `player.graphqls` has a spot for result unions**

Read `src/main/resources/graphql/player.graphqls` to see current structure.

**Step 2: Add result unions to player schema**

```graphql
union CreatePlayerResult = CreatePlayerResponse | PlayerAlreadyExistsError
union UpdatePlayerResult = UpdatePlayerResponse | PlayerNotFoundError
union DeletePlayerResult = DeletePlayerResponse | PlayerNotFoundError
```

**Step 3: Add result unions to `livestream.graphqls`**

```graphql
union StartLivestreamResult = StartLivestreamResponse | GameNotFoundError
union EndLivestreamResult = EndLivestreamResponse | LivestreamNotFoundError
union UpdateLivestreamResult = UpdateLivestreamResponse | LivestreamNotFoundError
```

**Step 4: Update `schema.graphqls` mutation return types**

```graphql
createPlayer(input: CreatePlayerInput!): CreatePlayerResult!
updatePlayer(input: UpdatePlayerInput!): UpdatePlayerResult!
deletePlayer(input: DeletePlayerInput!): DeletePlayerResult!
startLivestream(input: StartLivestreamInput!): StartLivestreamResult!
endLivestream(input: EndLivestreamInput!): EndLivestreamResult!
updateLivestream(input: UpdateLivestreamInput!): UpdateLivestreamResult!
```

**Step 5: Update `PlayerController.java`**

Change mutation return types to `Object`. Add try/catch for `ResourceNotFoundException` → `PlayerNotFoundError`, and for `DataIntegrityViolationException` → `PlayerAlreadyExistsError` (or whatever exception the service throws when a player already exists for the user).

**Step 6: Update `LivestreamController.java`**

Change mutation return types to `Object`. Add try/catch for `ResourceNotFoundException`:
- If resource is "game" → `GameNotFoundError`
- If resource is "livestream" → `LivestreamNotFoundError`

Use `ResourceNotFoundException.getResourceName()` to distinguish.

**Step 7: Run tests and build**

Run: `./gradlew test`
Expected: PASS (update any broken tests)

**Step 8: Commit**

```
feat(graphql): add result unions for player and livestream mutations
```

---

### Task 4: User / Friendship Domain

**Files:**
- Modify: `src/main/resources/graphql/user.graphqls` — add result unions
- Modify: `src/main/resources/graphql/schema.graphqls` — update friendship mutation return types
- Modify: `src/main/java/com/wilton/playground/user/controller/FriendController.java`
- Create specific exception classes in `user/exception/` as needed

**Step 1: Add result unions to `user.graphqls`**

```graphql
union SendFriendRequestResult = SendFriendRequestResponse | UserNotFoundError | SelfActionError | FriendshipAlreadyExistsError
union AcceptFriendRequestResult = AcceptFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union DeclineFriendRequestResult = DeclineFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union UnfriendResult = UnfriendResponse | SelfActionError
union CancelFriendRequestResult = CancelFriendRequestResponse | FriendRequestNotFoundError | InvalidFriendshipStateError
union BlockUserResult = BlockUserResponse | SelfActionError | UserBlockedYouError
union UnblockUserResult = UnblockUserResponse | BlockNotFoundError
```

**Step 2: Update `schema.graphqls` mutation return types**

```graphql
sendFriendRequest(input: SendFriendRequestInput!): SendFriendRequestResult!
acceptFriendRequest(input: AcceptFriendRequestInput!): AcceptFriendRequestResult!
declineFriendRequest(input: DeclineFriendRequestInput!): DeclineFriendRequestResult!
unfriend(input: UnfriendRequestInput!): UnfriendResult!
cancelFriendRequest(input: CancelFriendRequestInput!): CancelFriendRequestResult!
blockUser(input: BlockUserInput!): BlockUserResult!
unblockUser(input: UnblockUserInput!): UnblockUserResult!
```

**Step 3: Create friendship-specific exceptions**

The friendship service throws `IllegalArgumentException` ("Cannot unfriend yourself", "Cannot block yourself"), `IllegalStateException` (various states), `AccessDeniedException`, and `ResourceNotFoundException`. To map these to the right error records:

- "Cannot unfriend yourself" / "Cannot block yourself" → `SelfActionError` — catch `IllegalArgumentException` with message match, or create `SelfActionException`
- Various `IllegalStateException` → `InvalidFriendshipStateError` or `FriendshipAlreadyExistsError` — need to create exceptions that carry `currentStatus`
- `ResourceNotFoundException` with "friend_request" → `FriendRequestNotFoundError`
- `ResourceNotFoundException` with "blocked_user" → `BlockNotFoundError`
- `AccessDeniedException` for "you cannot unblock a user who blocked you" → `UserBlockedYouError`

Create these exceptions in `src/main/java/com/wilton/playground/user/exception/`:
- `SelfActionException extends RuntimeException`
- `FriendshipAlreadyExistsException(FriendshipStatus currentStatus) extends RuntimeException`
- `InvalidFriendshipStateException(FriendshipStatus currentStatus) extends RuntimeException`

Update `FriendshipServiceImpl` to throw these instead of generic `IllegalArgumentException`/`IllegalStateException`.

**Step 4: Update `FriendController.java`**

Change all mutation return types to `Object`. Add try/catch blocks mapping exceptions to error records.

Example for `blockUser`:
```java
@MutationMapping
public Object blockUser(@Argument BlockUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        Friendship friendship = friendshipService.blockUser(input.userId(), principal);
        BlockUserResponseGraphQLDto response = new BlockUserResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    } catch (SelfActionException e) {
        return new SelfActionError(e.getMessage());
    } catch (AccessDeniedException e) {
        return new UserBlockedYouError(e.getMessage());
    }
}
```

**Step 5: Run tests, fix broken assertions**

Run: `./gradlew test`

**Step 6: Commit**

```
feat(graphql): add result unions for friendship mutations
```

---

### Task 5: Chat Domain

**Files:**
- Modify: `src/main/resources/graphql/chat.graphqls` — add result unions
- Modify: `src/main/resources/graphql/schema.graphqls` — update chat mutation return types
- Modify: `src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/ChatMessageController.java`
- Create specific exception classes in `notification/exception/` as needed

**Step 1: Add result unions to `chat.graphqls`**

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

**Step 2: Update `schema.graphqls` chat mutation return types**

```graphql
createDirectMessage(input: CreateDirectMessageInput!): CreateDirectMessageResult!
createGroupChat(input: CreateGroupChatInput!): CreateGroupChatResult!
addChatRoomMember(input: AddChatRoomMemberInput!): AddChatRoomMemberResult!
removeChatRoomMember(input: RemoveChatRoomMemberInput!): RemoveChatRoomMemberResult!
renameChatRoom(input: RenameChatRoomInput!): RenameChatRoomResult!
updateChatRoomMemberRole(input: UpdateChatRoomMemberRoleInput!): UpdateChatRoomMemberRoleResult!
leaveChatRoom(input: LeaveChatRoomInput!): LeaveChatRoomResult!
sendChatMessage(input: SendChatMessageInput!): SendChatMessageResult!
updateChatMessage(input: UpdateChatMessageInput!): UpdateChatMessageResult!
deleteChatMessage(input: DeleteChatMessageInput!): DeleteChatMessageResult!
```

**Step 3: Create chat-specific exceptions**

The chat service throws many `IllegalArgumentException` variants. Create specific exceptions in `notification/exception/`:
- `DirectMessageNotAllowedException` — for "Cannot X a direct message chat room"
- `InvalidRoleTransitionException(ChatRoomRole currentRole, ChatRoomRole requestedRole)` — for role transition errors
- `OwnerCannotLeaveException` — for owner leaving without transferring
- `MessageNotEditableException` — for non-text message updates

Update `ChatRoomServiceImpl` and `ChatMessageServiceImpl` to throw these instead of generic `IllegalArgumentException`.

**Step 4: Update `ChatRoomController.java` and `ChatMessageController.java`**

Change all mutation return types to `Object`. Add try/catch blocks.

For `ChatRoomController`, the mapping is:
- `AccessDeniedException` (blocked users) → `UserBlockedError` (for createDirectMessage)
- `AccessDeniedException` (role checks) → `InsufficientRoleError`
- `IllegalArgumentException` ("Cannot create empty") → `EmptyChatRoomError`
- `DirectMessageNotAllowedException` → `DirectMessageNotAllowedError`
- `ResourceNotFoundException("chat-room")` → `ChatRoomNotFoundError`
- etc.

For `ChatMessageController`:
- `ResourceNotFoundException("chat-room")` → `ChatRoomNotFoundError`
- `ResourceNotFoundException("chat-message")` → `ChatMessageNotFoundError`
- `MessageNotEditableException` → `MessageNotEditableError`

**Step 5: Run tests, fix broken assertions**

Run: `./gradlew test`

**Step 6: Commit**

```
feat(graphql): add result unions for chat mutations
```

---

### Task 6: Notification, Statistic, and Resource Domains

**Files:**
- Modify: `src/main/resources/graphql/schema.graphqls` — update remaining mutation return types
- Modify: `src/main/resources/graphql/statistics.graphqls` — add result unions
- Modify: `src/main/resources/graphql/resource.graphqls` — add result unions
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`
- Modify: `src/main/java/com/wilton/playground/statistic/controller/BasketballBoxScoreController.java`
- Modify: `src/main/java/com/wilton/playground/common/file/controller/ResourceController.java`

**Step 1: Add result union for notifications**

In `user.graphqls` or a suitable location (notifications are defined in `user.graphqls`):
```graphql
union ReadNotificationsResult = ReadNotificationsResponse | NotificationNotFoundError
```

**Step 2: Add result unions to `statistics.graphqls`**

```graphql
union SaveBasketballBoxScoreResult = SaveBasketballBoxScoreResponse | GameNotFoundError | InvalidSportTypeError
union SaveBasketballBoxScoresResult = SaveBasketballBoxScoresResponse | GameNotFoundError | InvalidSportTypeError
```

**Step 3: Add result unions to `resource.graphqls`**

```graphql
union RequestUploadResult = RequestUploadResponse | InvalidUploadContextError
union ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError
union DeleteResourceResult = DeleteResourceResponse | ResourceNotFoundError
```

**Step 4: Update `schema.graphqls` for remaining mutations**

```graphql
readNotifications(input: ReadNotificationsInput!): ReadNotificationsResult!
saveBasketballBoxScore(input: SaveBasketballBoxScoreInput!): SaveBasketballBoxScoreResult!
saveBasketballBoxScores(input: SaveBasketballBoxScoresInput!): SaveBasketballBoxScoresResult!
requestUpload(input: RequestUploadInput!): RequestUploadResult!
confirmUpload(input: ConfirmUploadInput!): ConfirmUploadResult!
deleteResource(input: DeleteResourceInput!): DeleteResourceResult!
```

**Step 5: Create statistic-specific exceptions**

In `statistic/exception/`:
- `InvalidSportTypeException(SportType expectedSportType, SportType actualSportType)` — thrown by `AbstractStatisticService` when game sport type doesn't match

Update the service to throw this instead of `IllegalArgumentException("Game X is not a Y game")`.

**Step 6: Update controllers**

- `NotificationController.readNotifications()` → return `Object`, catch `ResourceNotFoundException` → `NotificationNotFoundError`
- `BasketballBoxScoreController.saveBasketballBoxScore/saveBasketballBoxScores()` → return `Object`, catch `ResourceNotFoundException` → `GameNotFoundError`, catch `InvalidSportTypeException` → `InvalidSportTypeError`
- `ResourceController.requestUpload/confirmUpload/deleteResource()` → return `Object`, catch `IllegalArgumentException` → `InvalidUploadContextError`, catch `ResourceNotFoundException` → `ResourceNotFoundError`

**Step 7: Run tests, fix broken assertions**

Run: `./gradlew test`

**Step 8: Commit**

```
feat(graphql): add result unions for notification, statistic, and resource mutations
```

---

### Task 7: Cleanup & Verification

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/api/exception/GraphQLExceptionAdvice.java` — review/update
- All files from prior tasks

**Step 1: Review `GraphQLExceptionAdvice`**

The `handleResourceNotFoundException` and `handleDataIntegrityViolationException` handlers may now be partially redundant since controllers catch these for mutations. However, keep them — they still serve as a safety net for:
- Queries (which don't use result unions)
- Any mutation that might not catch an exception (shouldn't happen, but defense in depth)
- `@SchemaMapping` / `@BatchMapping` methods which also call services

Do NOT remove any existing handlers.

**Step 2: Format code**

Run: `./gradlew spotlessApply`

**Step 3: Run full test suite**

Run: `./gradlew test`
Expected: All tests pass

**Step 4: Run full build**

Run: `./gradlew classes`
Expected: BUILD SUCCESSFUL

**Step 5: Verify by running the app**

Run: `./gradlew bootRun --args='--spring.profiles.active=local'`
Verify: App starts, hit a mutation in GraphiQL to confirm result union works.

**Step 6: Final commit**

```
chore: format and verify graphql error result unions
```

---

## Implementation Notes

### Exception-to-Error Mapping Strategy

For `ResourceNotFoundException`, use `getResourceName()` to determine which error record to return:
```java
catch (ResourceNotFoundException e) {
    return switch (e.getResourceName()) {
        case "game" -> new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        case "player" -> new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
        case "team-instance" -> new TeamInstanceNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        case "chat-room" -> new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        case "chat-message" -> new ChatMessageNotFoundError(e.getMessage());
        case "livestream" -> new LivestreamNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        default -> throw e; // Let GraphQLExceptionAdvice handle unexpected cases
    };
}
```

For `AccessDeniedException`, the Cerbos/auth-level `AccessDeniedException` should still propagate to `GraphQLExceptionAdvice` (FORBIDDEN in errors array). Only catch `AccessDeniedException` in controllers when it's a domain-level check (e.g., "only the addressee can accept").

### Testing Strategy

- **Service tests**: Update `assertThrows` calls to expect new exception types where applicable
- **No new controller tests needed**: The project doesn't have controller-level GraphQL tests currently, and adding them is out of scope for this feature
- **Manual verification**: Use GraphiQL to verify result unions resolve correctly

### Spring GraphQL Union Resolution

Spring GraphQL resolves `union` members by calling `TypeResolver`. The default `TypeResolver` matches the Java class simple name to the GraphQL type name. Since our error records are named exactly like the GraphQL types (e.g., Java record `GameNotFoundError` → GraphQL type `GameNotFoundError`), no custom resolver is needed.

For the existing response DTOs (e.g., `CreateGameResponseGraphQLDto`), the GraphQL type is `CreateGameResponse`. Spring GraphQL strips the `GraphQLDto` suffix? No — it matches by exact class name. So we need to verify this works.

**Critical**: If the Java class name doesn't match the GraphQL type name, we need a `@SchemaMapping(typeName = "CreateGameResponse")` annotation or a custom `TypeResolver`. Read the Spring GraphQL docs to confirm the class name matching behavior. The existing response POJOs have names like `CreateGameResponseGraphQLDto` which won't match `CreateGameResponse`.

**Resolution options:**
1. Register a custom `TypeResolver` for each union that maps class names
2. Rename response DTOs to match GraphQL type names (breaking change to existing code)
3. Add `@SchemaMapping` annotations

Option 1 is cleanest — create a `RuntimeWiringConfigurer` that registers type resolvers for each union. For each union, the resolver checks `instanceof` and returns the GraphQL type name.

```java
@Configuration
public class GraphQLUnionConfiguration implements RuntimeWiringConfigurer {
    @Override
    public void configure(RuntimeWiring.Builder builder) {
        builder.type("CreateGameResult", wiring -> wiring.typeResolver(env -> {
            Object obj = env.getObject();
            if (obj instanceof CreateGameResponseGraphQLDto) {
                return env.getSchema().getObjectType("CreateGameResponse");
            }
            // Error records are named to match GraphQL types exactly
            return env.getSchema().getObjectType(obj.getClass().getSimpleName());
        }));
        // Repeat for each union...
    }
}
```

This is repetitive. A better approach: create a single generic resolver that handles all unions by checking if the object is an error record (matches GraphQL name directly) or a response DTO (strip "GraphQLDto" suffix).

```java
TypeResolver resultUnionResolver = env -> {
    Object obj = env.getObject();
    String className = obj.getClass().getSimpleName();
    // Error records match directly (e.g., GameNotFoundError → GameNotFoundError)
    // Response DTOs need suffix stripped (e.g., CreateGameResponseGraphQLDto → CreateGameResponse)
    String typeName = className.endsWith("GraphQLDto")
        ? className.substring(0, className.length() - "GraphQLDto".length())
        : className;
    return env.getSchema().getObjectType(typeName);
};
```

Then register it for every result union in the `RuntimeWiringConfigurer`.

**Add this to Task 2** as an additional step.
