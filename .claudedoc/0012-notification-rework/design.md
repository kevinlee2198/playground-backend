# Notification Rework: Server-Rendered to Typed Subtypes

## Context

The notification system currently renders HTML bodies server-side via Thymeleaf templates and sends a `body: String` to the client. This is being reworked so that:
1. The UI owns rendering — the backend sends notification type + structured metadata
2. Notifications carry entity references (users, games) so the UI can create linked text without the backend knowing UI routing
3. No UI currently consumes this API, so all changes are non-breaking

## Target GraphQL Schema

```graphql
interface Notification implements Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
}

type FriendRequestReceivedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who sent the friend request."""
    sender: User!
}

type FriendRequestAcceptedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who accepted your friend request."""
    accepter: User!
}

type GameStartedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The game that started."""
    game: Game!
}
```

## Steps

### 1. Update `NotificationTemplate` enum
**File:** `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java`

Rename to receiver's perspective and drop `templateKey` (was only for Thymeleaf file lookup):
- `PENDING_FRIEND_REQUEST` → `FRIEND_REQUEST_RECEIVED`
- `ACCEPTED_FRIEND_REQUEST` → `FRIEND_REQUEST_ACCEPTED`
- `GAME_START` → `GAME_STARTED`

### 2. Update V1 Flyway migration
**File:** `src/main/resources/db/migration/V1__initial_schema.sql`

Update the `template` CHECK constraint to: `('GAME_STARTED', 'FRIEND_REQUEST_RECEIVED', 'FRIEND_REQUEST_ACCEPTED')`

### 3. Update GraphQL schema
**File:** `src/main/resources/graphql/user.graphqls`

Replace the current notification types with the target schema above. Drop `HasUser`, use domain-specific field names (`sender`, `accepter`, `game`).

### 4. Refactor DTO hierarchy
Follow the existing `ChatMessageGraphQLDto` pattern (abstract base + concrete subclasses).

**Modify:** `notification/controller/dto/NotificationGraphQLDto.java` — make `abstract`, keep `id`, `isRead`, `createdDate`, remove `body`

**Create 3 subclasses:**
- `FriendRequestReceivedNotificationGraphQLDto` — adds `String senderId`
- `FriendRequestAcceptedNotificationGraphQLDto` — adds `String accepterId`
- `GameStartedNotificationGraphQLDto` — adds `Long gameId`

The entity ID fields are internal — they're used by batch mappings to resolve the full `User`/`Game` objects.

### 5. Replace converter
**Delete:** `notification/controller/converter/RenderedNotificationToNotificationGraphQLDto.java`

**Create:** `notification/controller/converter/NotificationToNotificationGraphQLDto.java` — `Converter<Notification, NotificationGraphQLDto>` that switches on `template` enum to produce the correct subclass, extracting entity IDs from `tokenMap`.

### 6. Update service layer
**Modify:** `notification/service/NotificationService.java` — change return types from `RenderedNotification` to `Notification`

**Modify:** `notification/service/impl/NotificationServiceImpl.java`:
- Remove `SpringTemplateEngine` dependency
- Remove `render()` method
- `getNotifications()` returns `Window<Notification>` directly from repo
- `readNotifications()` returns `List<Notification>` directly

**Delete:** `notification/service/dto/RenderedNotification.java`

### 7. Add type resolver
**Modify:** `configuration/graphql/GraphQLConfig.java`

Add `Notification` interface type resolver (same pattern as `GameParticipant`, `ChatMessage`, etc.) — switches on DTO subclass to return the correct GraphQL object type.

### 8. Update controllers + add batch mappings
**Modify:** `notification/controller/NotificationController.java`:
- Change `Window<RenderedNotification>` → `Window<Notification>`
- Add batch mappings for `sender`, `accepter`, `game` field resolution (same pagination loop pattern as `HasUser` batch mapping in `UserController`)

**Modify:** `notification/controller/NotificationSubscriptionController.java`:
- Change `Window<RenderedNotification>` → `Window<Notification>` in the batch mapping loop

### 9. Update converter registration
**Modify:** `configuration/WebConfiguration.java` — replace `RenderedNotificationToNotificationGraphQLDto` with `NotificationToNotificationGraphQLDto`

### 10. Update notification creators
**Modify:** `user/service/impl/FriendshipServiceImpl.java`:
- `PENDING_FRIEND_REQUEST` → `FRIEND_REQUEST_RECEIVED`, tokenMap: `{"senderId": principal.id()}`
- `ACCEPTED_FRIEND_REQUEST` → `FRIEND_REQUEST_ACCEPTED`, tokenMap: `{"accepterId": principal.id()}`

**Modify:** `core/listener/GameNotificationListener.java`:
- `GAME_START` → `GAME_STARTED`, tokenMap: `{"gameId": game.getId()}`

### 11. Delete Thymeleaf notification templates
**Delete:** `src/main/resources/templates/notification/game_start.html`
**Delete:** `src/main/resources/templates/notification/pending_friend_request.html`
**Delete:** `src/main/resources/templates/notification/accepted_friend_request.html`

Keep Thymeleaf dependency in `build.gradle.kts` — may be used for email rendering later.

## Verification

```bash
./gradlew spotlessApply && ./gradlew test
```
