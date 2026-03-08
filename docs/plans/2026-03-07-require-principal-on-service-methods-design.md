# Require PlaygroundPrincipal on All Service Methods

## Problem

Several services have overloaded methods — one taking `PlaygroundPrincipal` and one without. This creates ambiguity about when authorization is applied and makes it easy to accidentally call the no-auth version.

## Decision

Remove every no-auth overload. Every user-facing service method takes `PlaygroundPrincipal`. Callers that lack a real user pass `SecurityUtil.getSystemUser()`.

No new Cerbos policies or authorization checks are added. Existing behavior is preserved. The principal parameter is available for future use where not currently checked.

## Services Affected

### Remove no-auth overloads

**GameService:**
- `getGame(Long)` — keep only `getGame(Long, PlaygroundPrincipal)`
- `getGameStrict(Long)` — keep only `getGameStrict(Long, PlaygroundPrincipal)`
- `getGames(Set<Long>, Scrollable)` — keep only `getGames(Set<Long>, Scrollable, PlaygroundPrincipal)`

**PlayerService:**
- `getPlayer(Long)` — keep only `getPlayer(Long, PlaygroundPrincipal)`
- `getPlayerStrict(Long)` — keep only `getPlayerStrict(Long, PlaygroundPrincipal)`
- `getPlayers(Set<Long>, Scrollable)` — keep only `getPlayers(Set<Long>, Scrollable, PlaygroundPrincipal)`
- `getPlayersForUsers(Set<String>, Scrollable)` — keep only `getPlayersForUsers(Set<String>, Scrollable, PlaygroundPrincipal)`

### Add principal parameter

**GameParticipantService:**
- `getTeamInstance(Long)` → `getTeamInstance(Long, PlaygroundPrincipal)`
- `getTeamInstanceStrict(Long)` → `getTeamInstanceStrict(Long, PlaygroundPrincipal)`
- `isPlayerInGame(Long, Long)` → `isPlayerInGame(Long, Long, PlaygroundPrincipal)`
- `arePlayersInGame(Set<Long>, Long)` → `arePlayersInGame(Set<Long>, Long, PlaygroundPrincipal)`
- `getTeamInstancesByGameId(Long, Scrollable)` → `getTeamInstancesByGameId(Long, Scrollable, PlaygroundPrincipal)`
- `getIndividualParticipantsByGameId(Long, Scrollable)` → `getIndividualParticipantsByGameId(Long, Scrollable, PlaygroundPrincipal)`
- `getPlayersInTeamInstances(Set<Long>)` → `getPlayersInTeamInstances(Set<Long>, PlaygroundPrincipal)`

**ChatMessageService:**
- `getChatMessageStrict(Long)` → `getChatMessageStrict(Long, PlaygroundPrincipal)`

**LivestreamService:**
- `endLivestreamsByGame(Long)` → `endLivestreamsByGame(Long, PlaygroundPrincipal)`
- `endLivestreamByUserAndGame(String, Long)` → `endLivestreamByUserAndGame(String, Long, PlaygroundPrincipal)`

**NotificationService:**
- `createNotification(CreateNotificationRequest)` → `createNotification(CreateNotificationRequest, PlaygroundPrincipal)`
- `createNotification(List<CreateNotificationRequest>)` → `createNotification(List<CreateNotificationRequest>, PlaygroundPrincipal)`

**PlaygroundUserService:**
- `getUser(String)` → `getUser(String, PlaygroundPrincipal)`
- `getUserStrict(String)` → `getUserStrict(String, PlaygroundPrincipal)`
- `getUserByUsername(String)` → `getUserByUsername(String, PlaygroundPrincipal)`
- `getUserByUsernameStrict(String)` → `getUserByUsernameStrict(String, PlaygroundPrincipal)`
- `getUsers(Collection<String>, Scrollable)` → `getUsers(Collection<String>, Scrollable, PlaygroundPrincipal)`
- `getUsersFromPlayerIds(Collection<Long>, Scrollable)` → `getUsersFromPlayerIds(Collection<Long>, Scrollable, PlaygroundPrincipal)`
- `createUser(Jwt)` — unchanged (system-level creation during first login)

## Unchanged Services

- **GameMetadataService** / **ParticipantMetadataService** — purely internal metadata, no Cerbos policy, always called after parent is authorized
- **FriendshipService** — already requires principal everywhere except `isEitherUserBlocked` (internal validation helper)
- **ChatRoomService** — already requires principal on all methods
- **BasketballBoxScoreService** — already requires principal on all methods
- **GameLifecycleService** — already requires principal on all methods
- **FriendsActivityFeedService** — already requires principal on all methods
- **ResourceService** — read methods are public; auth methods already take principal

## Caller Migration

| Caller type | What changes |
|-------------|-------------|
| Controllers (GraphQL) | Pass real user principal (already available) |
| @BatchMapping field resolvers | Add `@AuthenticationPrincipal PlaygroundPrincipal` parameter |
| Event listeners | Pass `SecurityUtil.getSystemUser()` |
| Internal service-to-service calls | Pass through the `principal` already in scope |
| Scheduled jobs | Pass `SecurityUtil.getSystemUser()` |
