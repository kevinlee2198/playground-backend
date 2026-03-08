# Require PlaygroundPrincipal on All Service Methods — Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Remove all no-auth service method overloads and require `PlaygroundPrincipal` on every user-facing service method.

**Architecture:** Mechanical refactor — change interface signatures, update implementations, update all callers. No new Cerbos checks or behavior changes. Callers without a real user pass `SecurityUtil.getSystemUser()`.

**Tech Stack:** Java 21, Spring Boot 4, Spring GraphQL, Cerbos

---

**IMPORTANT:** The project will not compile until ALL tasks 1-7 are complete. Tasks are ordered by dependency. Run `./gradlew test` only after Task 8.

### Task 1: LivestreamService — Add principal to system methods

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/LivestreamService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/LivestreamServiceImpl.java`

**Step 1: Update interface**

Add `PlaygroundPrincipal principal` to both system methods:
```java
void endLivestreamsByGame(Long gameId, PlaygroundPrincipal principal);
void endLivestreamByUserAndGame(String userId, Long gameId, PlaygroundPrincipal principal);
```
Remove old Javadoc comment "no authorization check is performed" from both methods.

**Step 2: Update implementation**

Add `PlaygroundPrincipal principal` parameter to both method signatures in `LivestreamServiceImpl`. The body does not change — we're just threading the parameter through.

**Step 3: Commit**
```
refactor: add PlaygroundPrincipal to LivestreamService system methods
```

---

### Task 2: NotificationService — Add principal to createNotification

**Files:**
- Modify: `src/main/java/com/wilton/playground/notification/service/NotificationService.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/NotificationServiceImpl.java`

**Step 1: Update interface**

```java
void createNotification(CreateNotificationRequest request, PlaygroundPrincipal principal);
void createNotification(List<CreateNotificationRequest> requests, PlaygroundPrincipal principal);
```

**Step 2: Update implementation**

Add `PlaygroundPrincipal principal` to both methods. The single-request overload delegates to the list overload — pass principal through:
```java
public void createNotification(CreateNotificationRequest request, PlaygroundPrincipal principal) {
    createNotification(List.of(request), principal);
}
```
Add import for `PlaygroundPrincipal` if not already present.

**Step 3: Commit**
```
refactor: add PlaygroundPrincipal to NotificationService.createNotification
```

---

### Task 3: PlaygroundUserService — Add principal to read methods

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/PlaygroundUserService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipalJwtAuthenticationConverter.java`

**Step 1: Update interface**

Add `PlaygroundPrincipal principal` to these 6 methods:
```java
Optional<PlaygroundUser> getUser(String id, PlaygroundPrincipal principal);
Optional<PlaygroundUser> getUserByUsername(String username, PlaygroundPrincipal principal);
PlaygroundUser getUserStrict(String id, PlaygroundPrincipal principal);
PlaygroundUser getUserByUsernameStrict(String username, PlaygroundPrincipal principal);
Window<PlaygroundUser> getUsers(Collection<String> ids, Scrollable scrollable, PlaygroundPrincipal principal);
Window<PlaygroundUser> getUsersFromPlayerIds(Collection<Long> playerIds, Scrollable scrollable, PlaygroundPrincipal principal);
```
Leave `createUser(Jwt)` unchanged.

**Step 2: Update implementation**

Add `PlaygroundPrincipal principal` to all 6 methods. Internal self-calls chain the principal:
```java
public PlaygroundUser getUserStrict(String id, PlaygroundPrincipal principal) {
    return getUser(id, principal).orElseThrow(() -> new ResourceNotFoundException("user", "id", id));
}

public PlaygroundUser getUserByUsernameStrict(String username, PlaygroundPrincipal principal) {
    return getUserByUsername(username, principal)
            .orElseThrow(() -> new ResourceNotFoundException("user", "username", username));
}
```

**Step 3: Update PlaygroundPrincipalJwtAuthenticationConverter (line 31-32)**

This is called DURING authentication — no principal exists yet. Use `SecurityUtil.getSystemUser()`:
```java
PlaygroundUser playgroundUser = playgroundUserService
        .getUser(source.getSubject(), SecurityUtil.getSystemUser())
        .orElseGet(() -> playgroundUserService.createUser(source));
```
Add `import com.wilton.playground.common.security.SecurityUtil;` if not present.

**Step 4: Commit**
```
refactor: add PlaygroundPrincipal to PlaygroundUserService read methods
```

---

### Task 4: GameService — Remove no-auth overloads

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/GameService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`

**Step 1: Update interface**

Remove these 3 methods:
- `Optional<Game> getGame(Long id);` (lines 27-33)
- `Game getGameStrict(Long id);` (lines 45-52)
- `Window<Game> getGames(Set<Long> ids, Scrollable scrollable);` (lines 54-61)

Add principal to the batch method:
```java
Window<Game> getGames(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);
```

**Step 2: Update implementation**

Remove these 3 method implementations:
- `getGame(Long id)` — lines 83-86
- `getGameStrict(Long id)` — lines 95-98
- `getGames(Set<Long> ids, Scrollable scrollable)` — lines 101-104

Add principal param to `getGames(Set<Long>, Scrollable, PlaygroundPrincipal)`.

Fix internal self-calls (principal is already a method parameter):
- `updateGame()` line 168: `getGameStrict(request.getId())` → `getGameStrict(request.getId(), principal)`
- `deleteGame()` line 209: `getGame(id)` → `getGame(id, principal)`

**Step 3: Commit**
```
refactor: remove no-auth overloads from GameService
```

---

### Task 5: PlayerService — Remove no-auth overloads

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/PlayerService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`

**Step 1: Update interface**

Remove these 4 methods:
- `Optional<Player> getPlayer(Long id);` (lines 23-29)
- `Player getPlayerStrict(Long id);` (lines 41-48)
- `Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable);` (line 58)
- `Window<Player> getPlayersForUsers(Set<String> userIds, Scrollable scrollable);` (line 60)

Add principal to the batch methods:
```java
Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);
Window<Player> getPlayersForUsers(Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal);
```

**Step 2: Update implementation**

Remove the 4 no-auth method implementations (lines 62-65, 75-78, 100-103, 106-110).

Add principal param to `getPlayers` and `getPlayersForUsers`.

Fix internal self-call:
- `deletePlayer()` line 155: `getPlayer(id)` → `getPlayer(id, principal)`

**Step 3: Commit**
```
refactor: remove no-auth overloads from PlayerService
```

---

### Task 6: GameParticipantService — Add principal to read methods

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/GameParticipantService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`

**Step 1: Update interface**

Add `PlaygroundPrincipal principal` to these 7 methods:
```java
Optional<TeamInstance> getTeamInstance(Long id, PlaygroundPrincipal principal);
TeamInstance getTeamInstanceStrict(Long id, PlaygroundPrincipal principal);
boolean isPlayerInGame(Long playerId, Long gameId, PlaygroundPrincipal principal);
Map<Long, Boolean> arePlayersInGame(Set<Long> playerIds, Long gameId, PlaygroundPrincipal principal);
Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);
Window<IndividualParticipant> getIndividualParticipantsByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);
Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamIds, PlaygroundPrincipal principal);
```
Add import for `PlaygroundPrincipal`.

**Step 2: Update implementation**

Add `PlaygroundPrincipal principal` to all 7 method signatures.

Fix internal self-call:
- `updateTeamInstance()` line 216: `getTeamInstanceStrict(request.getId())` → `getTeamInstanceStrict(request.getId(), principal)`

**Step 3: Commit**
```
refactor: add PlaygroundPrincipal to GameParticipantService read methods
```

---

### Task 7: ChatMessageService — Add principal to getChatMessageStrict

**Files:**
- Modify: `src/main/java/com/wilton/playground/notification/service/ChatMessageService.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java`

**Step 1: Update interface**
```java
ChatMessage getChatMessageStrict(Long id, PlaygroundPrincipal principal);
```

**Step 2: Update implementation**

Add `PlaygroundPrincipal principal` param. Fix internal self-call:
- `updateChatMessage()` line 229: `getChatMessageStrict(request.getId())` → `getChatMessageStrict(request.getId(), principal)`

**Step 3: Commit**
```
refactor: add PlaygroundPrincipal to ChatMessageService.getChatMessageStrict
```

---

### Task 8: Update all callers

**Files (main code):**
- Modify: `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`
- Modify: `src/main/java/com/wilton/playground/statistic/listener/BasketballGameListener.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`
- Modify: `src/main/java/com/wilton/playground/statistic/controller/AbstractStatisticController.java`
- Modify: `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/SystemChatMessageController.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FriendshipServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java` (for livestreamService calls)

**Files (tests):**
- Modify: `src/test/java/com/wilton/playground/core/service/impl/GameParticipantServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/core/service/impl/LivestreamServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/statistic/service/impl/BasketballBoxScoreServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/user/service/impl/FriendshipServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/user/controller/UserControllerTest.java`

#### Step 1: Event listeners (use SecurityUtil.getSystemUser())

**GameNotificationListener.java:**
- Add `import com.wilton.playground.common.security.SecurityUtil;` and `import com.wilton.playground.user.PlaygroundPrincipal;`
- Line 69: `gameService.getGameStrict(event.id())` → `gameService.getGameStrict(event.id(), SecurityUtil.getSystemUser())`
- Line 86: `gameParticipantService.getPlayersInTeamInstances(teamInstanceIds)` → `gameParticipantService.getPlayersInTeamInstances(teamInstanceIds, SecurityUtil.getSystemUser())`
- Line 101: `playgroundUserService.getUsersFromPlayerIds(playerIds, ...)` → `playgroundUserService.getUsersFromPlayerIds(playerIds, ..., SecurityUtil.getSystemUser())`
- Line 113: same pattern for the second `getUsersFromPlayerIds` call
- Line 128: `notificationService.createNotification(requests)` → `notificationService.createNotification(requests, SecurityUtil.getSystemUser())`
- Line 136: `livestreamService.endLivestreamsByGame(event.id())` → `livestreamService.endLivestreamsByGame(event.id(), SecurityUtil.getSystemUser())`

**BasketballGameListener.java:**
- Line 49: `gameParticipantService.getTeamInstancesByGameId(event.gameId(), ...)` → add `SecurityUtil.getSystemUser()` as third arg
- Line 69: same pattern

#### Step 2: GameParticipantServiceImpl (livestream calls already have principal in scope)

All `livestreamService.endLivestreamByUserAndGame(userId, gameId)` calls in `GameParticipantServiceImpl` — add `principal` as third arg. These are in methods that already have a `PlaygroundPrincipal principal` parameter:
- Line 378 (in `deleteIndividualParticipant`)
- Line 405 (in `deleteTeamInstance`)
- Line 432 (in `deleteTeamInstances`)
- Line 518 (in `removePlayerFromTeamInstance`)
- Line 540 (in `removePlayersFromTeamInstance`)

#### Step 3: Controllers with @SchemaMapping / @BatchMapping

**GameController.java (participants method, line 186-219):**
- Line 204: `gameParticipantService.getTeamInstancesByGameId(game.getId(), scrollable)` → add `principal` (already available as `@AuthenticationPrincipal` param on line 188)
- Line 212: `gameParticipantService.getIndividualParticipantsByGameId(game.getId(), scrollable)` → add `principal`

**GameParticipantController.java:**

Change private helper `getSportTypes(Set<Long> gameIds)` to `getSportTypes(Set<Long> gameIds, PlaygroundPrincipal principal)`:
```java
private Map<Long, SportType> getSportTypes(Set<Long> gameIds, PlaygroundPrincipal principal) {
    Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(gameIds.size()), Sort.by("id"));
    Window<Game> games = gameService.getGames(gameIds, scrollable, principal);
    return games.getContent().stream().collect(Collectors.toMap(Game::getId, Game::getSportType));
}

private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
    return getSportTypes(Set.of(gameId), principal).get(gameId);
}
```
Update ALL callers of `getSportType`/`getSportTypes` in the controller to pass `principal` (it's always available as `@AuthenticationPrincipal` on the enclosing method).

`player` BatchMapping (line 463-503): `playerService.getPlayers(playerIds, ...)` → add `principal` (already available as `@ContextValue` param)

`players` BatchMapping (line 574-): `gameParticipantService.getPlayersInTeamInstances(teamInstanceIds)` → add `principal` (already available as `@ContextValue` param)

**AbstractStatisticController.java:**
Add `PlaygroundPrincipal principal` param to `batchMapPlayer` and `batchMapGame`:
```java
protected <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> batchMapPlayer(
        List<T> scoreDtos, PlaygroundPrincipal principal) {
```
```java
protected <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> batchMapGame(
        List<T> scoreDtos, PlaygroundPrincipal principal) {
```
- Line 54: `playerService.getPlayers(playerIds, ...)` → add `principal`
- Line 89: `gameService.getGames(gameIds, ...)` → add `principal`
Update ALL subclass callers of `batchMapPlayer`/`batchMapGame` to pass `principal` — these are `@BatchMapping` methods that already have `@ContextValue PlaygroundPrincipal principal`.

**AbstractStatisticService.java:**
- Line 136: `gameParticipantService.arePlayersInGame(entry.getValue(), entry.getKey())` → add `principal` (available as method param)
- Line 248: `gameService.getGames(gameIds, ...)` → add `principal`. The private method `getGamesAndValidateType` needs a principal param. Trace callers up — `saveStatistics` and `deleteStatistics` both have `principal`.

**NotificationController.java:**
- Line 113: `playgroundUserService.getUsers(senderIds, ...)` → add `principal` (available as `@ContextValue` param)
- Line 156: `playgroundUserService.getUsers(accepterIds, ...)` → add `principal`
- Line 198: `gameService.getGames(gameIds, ...)` → add `principal`

**SystemChatMessageController.java:**
- Line 66: `playgroundUserService.getUsers(memberIds, ...)` → add `principal` (available as `@ContextValue` param)
- Line 111: `playgroundUserService.getUsers(memberIds, ...)` → add `principal`

**UserController.java:**
- Line 63: `playgroundUserService.getUserStrict(input.id())` → add `principal`
- Line 64: `playgroundUserService.getUserByUsernameStrict(input.username())` → add `principal`
- Line 120: `playgroundUserService.getUsers(userIds, ...)` → add `principal`
- Line 172: `playgroundUserService.getUsers(userIds, ...)` → add `principal`
- Line 216: `playerService.getPlayersForUsers(userIds, ...)` → add `principal`

**FriendshipServiceImpl.java:**
- Line 78: `notificationService.createNotification(...)` → add `principal`
- Line 104: `notificationService.createNotification(...)` → add `principal`
- Line 138: `notificationService.createNotification(...)` → add `principal`
- Line 178: `notificationService.createNotification(...)` → add `principal`
- Lines 336-337 (in `createAndSaveFriendship`): `playgroundUserService.getUserStrict(requesterId)` and `playgroundUserService.getUserStrict(addresseeId)`. The private method needs a `PlaygroundPrincipal` param. Trace callers:
  - `friend()` has principal
  - `blockUser()` has principal (via `transferBlockToPrincipalPerspective` and `createBlockedFriendship`)
  - Update `createAndSaveFriendship`, `transferBlockToPrincipalPerspective`, and `createBlockedFriendship` to accept and pass principal

#### Step 4: Update tests

**GameParticipantServiceImplTest.java:**
- `arePlayersInGame` calls (lines ~113, 126, 139): add a test principal as third arg
- `verify(livestreamService).endLivestreamByUserAndGame(...)` calls (lines ~680-681, 700, 750-751): add `any()` for the principal matcher

**LivestreamServiceImplTest.java:**
- `service.endLivestreamsByGame(1L)` calls (lines ~401, 414): add a test principal
- `service.endLivestreamByUserAndGame("user1", 1L)` calls (lines ~431, 442): add a test principal

**BasketballBoxScoreServiceImplTest.java:**
- Line ~403: `when(gameService.getGames(eq(Set.of(game.getId())), any(Scrollable.class)))` → add `any(PlaygroundPrincipal.class)` matcher
- Line ~405: `when(gameParticipantService.arePlayersInGame(any(), eq(game.getId())))` → add `any(PlaygroundPrincipal.class)` matcher

**FriendshipServiceImplTest.java:**
- Lines ~124-125: `when(playgroundUserService.getUserStrict("user-a"))` → add `any(PlaygroundPrincipal.class)` matcher

**UserControllerTest.java:**
- Lines ~54, 71, 87: `when(playgroundUserService.getUserStrict("..."))` → add `any(PlaygroundPrincipal.class)` matcher

#### Step 5: Build and test
```bash
./gradlew spotlessApply
./gradlew test
```

**Step 6: Commit**
```
refactor: update all callers to pass PlaygroundPrincipal
```

---

### Task 9: Cleanup — Remove stale Javadoc

**Files:** All modified service interfaces

Review all changed service interface methods and remove comments like "No permission checks are performed" or "No Authorization checks are performed" since every method now has a principal parameter.

**Step 1: Commit**
```
docs: remove stale no-auth Javadoc from service interfaces
```
