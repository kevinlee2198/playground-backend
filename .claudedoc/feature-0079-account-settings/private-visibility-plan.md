# Private Profile Visibility Enforcement — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When `profileVisibility: PRIVATE`, return a partial User (restricted fields nulled) consistently everywhere. Frontend drives profile page UX based on the `profileVisibility` field.

**Architecture:** Add `isProfileVisibleTo()` helper to `UserPreferencesService`. Resolve `User.profileVisibility` via `@BatchMapping` (avoids N+1). Apply partial-User masking (null firstName, lastName, biography) in: `user()` query, `HasUser` batch mapping, `Player.user` batch mapping, `Follow.follower`/`Follow.following` batch mappings, and `searchUsers`. Consent-based paths (notifications, invitations, mutation responses) are intentionally unmasked. Frontend drives profile page UX for games/stats/followers sections.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, JUnit 5/Mockito/Testcontainers

**Spec:** `.claudedoc/feature-0079-account-settings/private-profile-visibility-design.md`

**Skills:** @java-best-practice @springboot-patterns @graphql-best-practice @springboot-test-driven-development

---

## Task 1: Schema Changes + DTO Updates

**Files:**
- Modify: `src/main/resources/graphql/user.graphqls`
- Modify: `src/main/resources/graphql/player.graphqls`

- [ ] **Step 1: Update User type in user.graphqls**

Read the current `user.graphqls` first. Update the `User` type:
- `firstName: String!` → `firstName: String` with doc: `"""Null when the profile is private and viewer is not a follower."""`
- `lastName: String!` → `lastName: String` with same doc
- Add field after `displayName`: `"""The user's profile visibility setting.""" profileVisibility: ProfileVisibility!`
- `player: Player!` stays unchanged — frontend controls whether to query it for PRIVATE profiles
- Change `Player.user` from `User!` to `User` with doc: `"""Null when the viewer has a blocking relationship with this player's user."""` (fix existing mismatch)

Do NOT add a `profileVisibility` field to `UserGraphQLDto` — it will be resolved via `@BatchMapping`.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 2: Visibility Helper + Repository Method

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java`
- Modify: `src/test/java/com/wilton/playground/user/service/UserPreferencesServiceTest.java`

- [ ] **Step 1: Add batch-loading repository method**

In `UserPreferencesRepository.java`, add:

```java
List<UserPreferences> findByPlaygroundUserIdIn(Collection<String> userIds);
```

- [ ] **Step 2: Write failing tests for isProfileVisibleTo**

Add `@Nested class IsProfileVisibleTo` to `UserPreferencesServiceTest.java` with tests:
- `publicProfileVisibleToAnonymous` — PUBLIC, null principal → true
- `publicProfileVisibleToAnyone` — PUBLIC, any principal → true
- `privateProfileNotVisibleToAnonymous` — PRIVATE, null principal → false
- `privateProfileVisibleToSelf` — PRIVATE, principal matches target → true
- `privateProfileVisibleToFollower` — PRIVATE, follow exists → true
- `privateProfileNotVisibleToNonFollower` — PRIVATE, no follow → false

Add `@Mock FollowRepository followRepository` to the test class. Update `@BeforeEach` to inject it into the service constructor.

- [ ] **Step 3: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.service.UserPreferencesServiceTest"`
Expected: FAIL

- [ ] **Step 4: Implement isProfileVisibleTo**

Inject `FollowRepository` into `UserPreferencesService` constructor. Add two method overloads:

```java
@Transactional(readOnly = true)
public boolean isProfileVisibleTo(String targetUserId, PlaygroundPrincipal principal) {
    return isProfileVisibleTo(getByUserId(targetUserId), principal, targetUserId);
}

public boolean isProfileVisibleTo(UserPreferences prefs, PlaygroundPrincipal principal, String targetUserId) {
    if (prefs.getProfileVisibility() != ProfileVisibility.PRIVATE) {
        return true;
    }
    if (principal == null) {
        return false;
    }
    if (principal.id().equals(targetUserId)) {
        return true;
    }
    return followRepository.existsByFollowerIdAndFollowingId(principal.id(), targetUserId);
}
```

Also add a static helper for partial-User masking:

```java
public static void applyPartialUserMasking(UserGraphQLDto dto) {
    dto.setFirstName(null);
    dto.setLastName(null);
    dto.setBiography(null);
}
```

- [ ] **Step 5: Run tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.UserPreferencesServiceTest"`
Expected: ALL PASS

---

## Task 3: ProfileVisibility BatchMapping

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java`

- [ ] **Step 1: Add @BatchMapping for User.profileVisibility**

In `UserPreferencesController.java`, inject `UserPreferencesRepository` into the constructor. Add:

```java
@BatchMapping(typeName = "User", field = "profileVisibility")
public Map<UserGraphQLDto, ProfileVisibility> profileVisibility(List<UserGraphQLDto> users) {
    Set<String> userIds = users.stream()
            .map(UserGraphQLDto::getId)
            .collect(Collectors.toSet());
    List<UserPreferences> allPrefs = userPreferencesRepository.findByPlaygroundUserIdIn(userIds);
    Map<String, ProfileVisibility> byUserId = new HashMap<>();
    for (UserPreferences prefs : allPrefs) {
        byUserId.put(prefs.getPlaygroundUser().getId(), prefs.getProfileVisibility());
    }
    Map<UserGraphQLDto, ProfileVisibility> result = new HashMap<>();
    for (UserGraphQLDto user : users) {
        result.put(user, byUserId.getOrDefault(user.getId(), ProfileVisibility.PUBLIC));
    }
    return result;
}
```

Use `HashMap` for the response (values could theoretically be null per CLAUDE.md pattern, though here they default to PUBLIC).

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 4: Partial User in `user()` Query

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`

- [ ] **Step 1: Replace null-return with partial User**

Read `UserController.user()`. Replace the current visibility block that returns null:

```java
// REMOVE the old block that returns null for PRIVATE profiles
// REPLACE with:
UserGraphQLDto dto = conversionService.convert(user, UserGraphQLDto.class);
UserPreferences prefs = userPreferencesService.getByUserId(user.getId());
if (!userPreferencesService.isProfileVisibleTo(prefs, principal, user.getId())) {
    UserPreferencesService.applyPartialUserMasking(dto);
}
return dto;
```

Keep the blocked-user check above unchanged. Do NOT modify `getPlayer()` or the player batch mapping — `User.player` stays `Player!` and the frontend controls whether to query it.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 5: HasUser BatchMapping — Partial User Masking

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`

- [ ] **Step 1: Add partial-User masking to HasUser batch mapping**

Read the `@BatchMapping(typeName = "HasUser", field = "user")` method in `UserController.java`. After building the `UserGraphQLDto` map, add visibility masking:

1. Collect all resolved user IDs from the DTOs
2. Batch-load `UserPreferences` via `userPreferencesRepository.findByPlaygroundUserIdIn(userIds)` — inject `UserPreferencesRepository` into `UserController` if not already present
3. Build a `Map<String, UserPreferences>` by userId
4. For each PRIVATE user, delegate to `userPreferencesService.isProfileVisibleTo(prefs, principal, userId)` (the overload accepting pre-loaded prefs) — do NOT duplicate the visibility check logic inline
5. If not visible, call `UserPreferencesService.applyPartialUserMasking(dto)`

Use the `@ContextValue(required = false) PlaygroundPrincipal principal` parameter. Note: `UserController` already has `FollowRepository` injected (line 54).

**Note:** The follow check per PRIVATE user is N queries — acceptable for now, future optimization if needed.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 6: searchUsers — Partial User Masking

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`

- [ ] **Step 1: Add partial-User masking to searchUsers results**

Read `UserController.searchUsers()`. After converting results to `UserGraphQLDto`:

1. Collect all result user IDs
2. Batch-load `UserPreferences` via `userPreferencesRepository.findByPlaygroundUserIdIn(userIds)`
3. For each PRIVATE user where viewer is not self/follower, call `UserPreferencesService.applyPartialUserMasking(dto)`

The `searchUsers` method uses `@AuthenticationPrincipal PlaygroundPrincipal principal` (add if not present).

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 7: Player.user BatchMapping — Partial User Masking

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`

- [ ] **Step 1: Add partial-User masking to Player.user batch mapping**

Read the `@BatchMapping(typeName = "Player", field = "user")` method in `UserController.java` (the `playerUser()` method). This is a **separate** batch mapping from `HasUser` — `Player` does not implement `HasUser`.

After building the `UserGraphQLDto` map (and after the existing blocked-user null handling), add:

1. Collect user IDs from all non-null resolved DTOs
2. Batch-load `UserPreferences` via `userPreferencesRepository.findByPlaygroundUserIdIn(userIds)`
3. For each PRIVATE user, delegate to `userPreferencesService.isProfileVisibleTo(prefs, principal, userId)`
4. If not visible, call `UserPreferencesService.applyPartialUserMasking(dto)`

The blocked-user check (returns null) stays. PRIVATE masking is additive — blocked users get null, PRIVATE non-followers get partial User.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 8: Follow.follower / Follow.following BatchMappings — Partial User Masking

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowController.java`

- [ ] **Step 1: Add partial-User masking to Follow.follower and Follow.following batch mappings**

Read `FollowController.java`. Find the batch mappings for `Follow.follower` and `Follow.following`. `Follow` does not implement `HasUser` — these are dedicated batch mappings.

Inject `UserPreferencesRepository` and `UserPreferencesService` into `FollowController` if not already present. After building the `UserGraphQLDto` maps:

1. Collect user IDs from all resolved DTOs
2. Batch-load `UserPreferences` via `userPreferencesRepository.findByPlaygroundUserIdIn(userIds)`
3. For each PRIVATE user, delegate to `userPreferencesService.isProfileVisibleTo(prefs, principal, userId)`
4. If not visible, call `UserPreferencesService.applyPartialUserMasking(dto)`

Apply the same pattern to both `follower` and `following` batch mappings.

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

---

## Task 9: Update Existing Tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/user/controller/UserControllerGraphQlTest.java`
- Modify: `src/test/java/com/wilton/playground/user/controller/UserPreferencesControllerGraphQlTest.java`

- [ ] **Step 1: Add new controller test for private profile partial User**

Note: There are no existing controller tests for PRIVATE profiles — the existing null-return test is in the integration test file (`UserPreferencesIntegrationTest`), addressed in Task 10.

In `UserControllerGraphQlTest`, add a new test that sets up a PRIVATE user and verifies the partial User response:
- `firstName` and `lastName` are null
- `biography` is null
- `username` and `displayName` are present
- `profileVisibility` is `PRIVATE`

**Critical `@GraphQlTest` fix:** This new test queries `profileVisibility` on `User`, which is resolved via `@BatchMapping` on `UserPreferencesController`. Add `UserPreferencesController.class` to the existing controller list in the `@GraphQlTest` annotation (don't replace the existing list — append to it). Also add `@MockitoBean UserPreferencesRepository` so the batch mapping can resolve.

- [ ] **Step 2: Run all controller tests**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.*"`
Expected: ALL PASS

---

## Task 10: Integration Tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java`

- [ ] **Step 1: Update existing PRIVATE profile test**

`privateUserNotVisibleToNonFollower` should now verify a partial User instead of null:
```java
.path("user.profileVisibility").entity(String.class).isEqualTo("PRIVATE")
.path("user.username").entity(String.class).isEqualTo(TARGET_USERNAME)
.path("user.displayName").entity(String.class).isEqualTo(TARGET_DISPLAY_NAME)
.path("user.firstName").valueIsNull()
.path("user.lastName").valueIsNull()
.path("user.biography").valueIsNull()
```

- [ ] **Step 2: Add follower-can-see-full-profile test**

- Set PRIVATE → follow the user → query `user(input)` → verify full User returned (firstName, lastName present)

- [ ] **Step 3: Add searchUsers partial-User test**

- Set PRIVATE → searchUsers → verify partial User in results (displayName visible, firstName null)

- [ ] **Step 4: Add batch resolver partial-User test**

- Game roster contains PRIVATE user → verify partial User (displayName visible, firstName null)

- [ ] **Step 5: Add Follow.follower/Follow.following partial-User test**

- Set user A to PRIVATE → user B follows user A → user C queries `followers(userId: A)` → verify user A appears as partial User in follower entries (displayName visible, firstName null)

- [ ] **Step 6: Run integration tests**

Run: `./gradlew test --tests "com.wilton.playground.integration.UserPreferencesIntegrationTest"`
Expected: ALL PASS

---

## Task 11: Full Test Suite + Docs

- [ ] **Step 1: Run full test suite**

Run: `./gradlew spotlessApply && ./gradlew test`
Expected: ALL PASS

- [ ] **Step 2: Update authorization.md**

Update the Profile Visibility section in `docs/authorization.md`:
- Change `user(input)` from "returns null" to "returns partial User"
- Document the 5 masking paths (user query, searchUsers, HasUser batch, Player.user batch, Follow.follower/following batch)
- Document the consent-based paths that are intentionally unmasked (notifications, invitations, media addedBy, mutation responses, mutualFollows, blockedUsers)
- Document that games/statistics are NOT filtered by profile visibility — frontend controls profile page UX
- Note that `showGameHistory`/`showStatistics` preferences exist but are not currently enforced
