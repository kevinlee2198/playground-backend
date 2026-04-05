# User Graph Fields Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move `followers`/`following` from root queries to `User` type fields, and add `followerCount`/`followingCount`/`profileVisibility` scalars to `CurrentUser`.

**Architecture:** Schema-first changes to `.graphqls` files, then update controllers from `@QueryMapping` to `@SchemaMapping` for connections, add `@BatchMapping` for `CurrentUser` scalars with generic helpers to share logic with existing `User` batch mappings.

**Tech Stack:** Spring Boot 4, Spring GraphQL (`@SchemaMapping`, `@BatchMapping`), JUnit 5, Mockito, WebGraphQlTester

**Spec:** `.claudedoc/0095-modulith-refactor/user-graph-fields-design.md`

---

## File Map

| File | Action | Responsibility |
|------|--------|---------------|
| `src/main/resources/graphql/schema.graphqls` | Modify | Remove `followers`/`following` root queries |
| `src/main/resources/graphql/user.graphqls` | Modify | Add connections to `User`, scalars to `CurrentUser` |
| `src/main/java/.../user/controller/FollowController.java` | Modify | `@QueryMapping` → `@SchemaMapping`, generic `resolveCount`, `CurrentUser` batch mappings |
| `src/main/java/.../user/controller/UserPreferencesController.java` | Modify | Generic `resolveProfileVisibility`, `CurrentUser` batch mapping |
| `src/test/.../user/controller/FollowControllerGraphQlTest.java` | Modify | Rewrite followers/following tests, add CurrentUser count tests |
| `src/test/.../user/controller/UserPreferencesControllerGraphQlTest.java` | Modify | Add CurrentUser profileVisibility test |

---

### Task 1: Schema changes

**Files:**
- Modify: `src/main/resources/graphql/schema.graphqls:109-129`
- Modify: `src/main/resources/graphql/user.graphqls:4-48,50-66`

- [ ] **Step 1: Remove root queries from schema.graphqls**

Delete lines 109-129 (the `followers` and `following` root queries) from the `Query` type. The block to remove:

```graphql
  """
  Get followers of a user (paginated).
  Ordered by follow date DESC (most recent followers first).
  """
  followers(
    userId: ID!
    first: Int
    after: String
    last: Int
    before: String
  ): FollowConnection!
  """
  Get users that a user follows (paginated).
  Ordered by follow date DESC (most recently followed first).
  """
  following(
    userId: ID!
    first: Int
    after: String
    last: Int
    before: String
  ): FollowConnection!
```

`mutualFollows` and `blockedUsers` stay — they're viewer-scoped with no natural parent type.

- [ ] **Step 2: Add connection fields to User in user.graphqls**

Add after the `profilePicture` field (line 47), before the closing `}` of `User`:

```graphql
    """
    Users who follow this user (paginated).
    Ordered by follow date DESC (most recent followers first).
    """
    followers(first: Int, after: String, last: Int, before: String): FollowConnection!
    """
    Users this user follows (paginated).
    Ordered by follow date DESC (most recently followed first).
    """
    following(first: Int, after: String, last: Int, before: String): FollowConnection!
```

- [ ] **Step 3: Add scalar fields to CurrentUser in user.graphqls**

Add after the `profilePicture` field (line 65), before the closing `}` of `CurrentUser`:

```graphql
    """
    Number of users who follow the current user.
    """
    followerCount: Int!
    """
    Number of users the current user follows.
    """
    followingCount: Int!
    """
    The current user's profile visibility setting.
    """
    profileVisibility: ProfileVisibility!
```

- [ ] **Step 4: Verify schema parses**

Run: `./gradlew classes`
Expected: BUILD SUCCESSFUL (schema compiles, but tests will fail since controllers haven't been updated yet)

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/graphql/schema.graphqls src/main/resources/graphql/user.graphqls
git commit -m "schema: move followers/following to User, add scalars to CurrentUser"
```

---

### Task 2: Move followers/following to @SchemaMapping

**Files:**
- Modify: `src/main/java/.../user/controller/FollowController.java:85-115`
- Test: `src/test/.../user/controller/FollowControllerGraphQlTest.java:710-810`

- [ ] **Step 0: Fix stubPublicVisibility helper**

The `stubPublicVisibility` helper (lines 113-117) only stubs `getByUserId` but the rewritten tests now route through `UserController.user()` which also calls `isProfileVisibleTo`. Update the helper to stub both:

```java
    private void stubPublicVisibility(String userId) {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        when(userPreferencesService.getByUserId(userId)).thenReturn(prefs);
        when(userPreferencesService.isProfileVisibleTo(eq(prefs), any(), eq(userId)))
                .thenReturn(true);
    }
```

- [ ] **Step 1: Rewrite the Followers test**

Replace the `Followers` nested class (lines 710-757) in `FollowControllerGraphQlTest.java`. The test now queries through `user(input:)` and needs stubs for `UserController.user()` resolution:

```java
    @Nested
    class Followers {

        @Test
        void followers_returnsFollowConnection() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            // Stubs for user() query resolution
            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");

            // Stubs for followers @SchemaMapping
            PlaygroundUser followerUser = buildUser("user-follower", "follower");
            Follow follow = buildFollow(1L, followerUser, targetUser);
            FollowGraphQLDto followDto = buildFollowDto(1L, "user-follower", "user-2");

            Window<Follow> window = Window.from(List.of(follow), ScrollPosition::offset, false);
            when(followService.getFollowers(eq("user-2"), any(), any())).thenReturn(window);
            when(conversionService.convert(follow, FollowGraphQLDto.class)).thenReturn(followDto);

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                followers(first: 10) {
                                  edges {
                                    cursor
                                    node {
                                      id
                                      createdDate
                                    }
                                  }
                                  pageInfo {
                                    hasNextPage
                                    hasPreviousPage
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("user.followers.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("1")
                    .path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("user.followers.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }
```

- [ ] **Step 2: Rewrite the Following test**

Replace the `Following` nested class (lines 763-810) in `FollowControllerGraphQlTest.java`:

```java
    @Nested
    class Following {

        @Test
        void following_returnsFollowConnection() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser sourceUser = buildUser("user-1", "viewer");
            UserGraphQLDto sourceUserDto = buildUserDto("user-1", "viewer");

            // Stubs for user() query resolution
            when(playgroundUserService.getUserStrict(eq("user-1"), any())).thenReturn(sourceUser);
            when(conversionService.convert(sourceUser, UserGraphQLDto.class)).thenReturn(sourceUserDto);
            stubPublicVisibility("user-1");

            // Stubs for following @SchemaMapping
            PlaygroundUser followingUser = buildUser("user-2", "targetuser");
            Follow follow = buildFollow(2L, sourceUser, followingUser);
            FollowGraphQLDto followDto = buildFollowDto(2L, "user-1", "user-2");

            Window<Follow> window = Window.from(List.of(follow), ScrollPosition::offset, false);
            when(followService.getFollowing(eq("user-1"), any(), any())).thenReturn(window);
            when(conversionService.convert(follow, FollowGraphQLDto.class)).thenReturn(followDto);

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-1" }) {
                                following(first: 10) {
                                  edges {
                                    cursor
                                    node {
                                      id
                                      createdDate
                                    }
                                  }
                                  pageInfo {
                                    hasNextPage
                                    hasPreviousPage
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("user.following.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("2")
                    .path("user.following.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("user.following.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest$Followers" --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest$Following"`
Expected: FAIL — the `@QueryMapping` methods still exist but the schema no longer has the root queries, and `@SchemaMapping` methods don't exist yet.

- [ ] **Step 4: Update FollowController — change @QueryMapping to @SchemaMapping**

Replace the `followers` method (lines 85-99) in `FollowController.java`:

```java
    @SchemaMapping(typeName = "User", field = "followers")
    public Window<FollowGraphQLDto> followers(
            UserGraphQLDto source,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return followService
                .getFollowers(
                        source.getId(),
                        new Scrollable(position, limit, FOLLOW_DEFAULT_SORT),
                        BlockedUserContext.orEmpty(blockedUserContext))
                .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
    }
```

Replace the `following` method (lines 101-115):

```java
    @SchemaMapping(typeName = "User", field = "following")
    public Window<FollowGraphQLDto> following(
            UserGraphQLDto source,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return followService
                .getFollowing(
                        source.getId(),
                        new Scrollable(position, limit, FOLLOW_DEFAULT_SORT),
                        BlockedUserContext.orEmpty(blockedUserContext))
                .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
    }
```

Add import at top of `FollowController.java`:

```java
import org.springframework.graphql.data.method.annotation.SchemaMapping;
```

Key changes:
- `@QueryMapping` → `@SchemaMapping(typeName = "User", field = "...")`
- First parameter is now `UserGraphQLDto source` instead of `@Argument String userId`
- `userId` → `source.getId()`
- Keep `import ...Argument` — still used by mutation methods

Note: These are `@SchemaMapping` (per-parent), not `@BatchMapping`. This is an intentional N+1 tradeoff — `@BatchMapping` cannot return paginated `Window<T>` per item. This is acceptable because clients only request `followers`/`following` when drilling into a single user profile, never in list contexts.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/FollowController.java
git add src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java
git commit -m "feat: move followers/following from root queries to User type fields"
```

---

### Task 3: CurrentUser followerCount/followingCount batch mappings

**Files:**
- Modify: `src/main/java/.../user/controller/FollowController.java:259-276`
- Test: `src/test/.../user/controller/FollowControllerGraphQlTest.java`

- [ ] **Step 1: Write failing test for CurrentUser followerCount**

Add a new nested class after the `FollowingCount` nested class (after line 982) in `FollowControllerGraphQlTest.java`:

```java
    // =========================================================================
    // BatchMapping: CurrentUser.followerCount
    // =========================================================================

    @Nested
    class CurrentUserFollowerCount {

        @Test
        void followerCount_returnsCountForCurrentUser() {
            var principal = createPrincipal("current-user-id");
            setAuthentication(principal);

            PlaygroundUser user = buildUser("current-user-id", "testuser");
            when(playgroundUserService.getUserStrict(eq("current-user-id"), eq(principal)))
                    .thenReturn(user);
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("current-user-id", 25L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("current-user-id", 10L));

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                followerCount
                                followingCount
                              }
                            }
                            """)
                    .execute()
                    .path("me.id")
                    .entity(String.class)
                    .isEqualTo("current-user-id")
                    .path("me.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("me.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(10);
        }
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest$CurrentUserFollowerCount"`
Expected: FAIL — no `@BatchMapping(typeName = "CurrentUser")` exists yet.

- [ ] **Step 3: Make resolveCount generic and add CurrentUser batch mappings**

In `FollowController.java`, replace the `resolveCount` helper (lines 269-276):

```java
    private <T extends UserGraphQLDto> Map<T, Integer> resolveCount(
            List<T> users, Function<Set<String>, Map<String, Long>> countFn) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Map<String, Long> counts = countFn.apply(userIds);
        Map<T, Integer> result = new HashMap<>();
        users.forEach(u -> result.put(u, counts.getOrDefault(u.getId(), 0L).intValue()));
        return result;
    }
```

Add the `CurrentUser` batch mappings after the existing `followingCount` method (after line 267):

```java
    @BatchMapping(typeName = "CurrentUser", field = "followerCount")
    public Map<CurrentUserGraphQLDto, Integer> currentUserFollowerCount(List<CurrentUserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowers);
    }

    @BatchMapping(typeName = "CurrentUser", field = "followingCount")
    public Map<CurrentUserGraphQLDto, Integer> currentUserFollowingCount(List<CurrentUserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowing);
    }
```

Add import at top of file:

```java
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest$CurrentUserFollowerCount"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/FollowController.java
git add src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java
git commit -m "feat: add followerCount/followingCount batch mappings for CurrentUser"
```

---

### Task 4: CurrentUser profileVisibility batch mapping

**Files:**
- Modify: `src/main/java/.../user/controller/UserPreferencesController.java:65-78`
- Test: `src/test/.../user/controller/UserPreferencesControllerGraphQlTest.java`

- [ ] **Step 1: Write failing test for CurrentUser profileVisibility**

Add a new nested class in `UserPreferencesControllerGraphQlTest.java` after the `UpdateUserPreferences` nested class:

```java
    // =========================================================================
    // BatchMapping: CurrentUser.profileVisibility
    // =========================================================================

    @Nested
    class CurrentUserProfileVisibility {

        @Test
        void profileVisibility_returnsVisibilityForCurrentUser() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            PlaygroundUser user = new PlaygroundUser();
            user.setId("user-1");
            user.setUsername("testuser");
            user.setFirstName("Test");
            user.setLastName("User");
            user.setDisplayName("Test User");

            when(playgroundUserService.getUserStrict(eq("user-1"), eq(principal))).thenReturn(user);

            UserPreferences prefs = new UserPreferences();
            prefs.setProfileVisibility(ProfileVisibility.PRIVATE);
            prefs.setPlaygroundUser(user);
            when(userPreferencesRepository.findByPlaygroundUserIdIn(Set.of("user-1")))
                    .thenReturn(List.of(prefs));

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                profileVisibility
                              }
                            }
                            """)
                    .execute()
                    .path("me.id")
                    .entity(String.class)
                    .isEqualTo("user-1")
                    .path("me.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.UserPreferencesControllerGraphQlTest$CurrentUserProfileVisibility"`
Expected: FAIL — no `@BatchMapping(typeName = "CurrentUser", field = "profileVisibility")` exists.

- [ ] **Step 3: Extract generic helper and add CurrentUser batch mapping**

In `UserPreferencesController.java`, extract a generic helper from the existing `profileVisibility` batch mapping and add the `CurrentUser` variant.

Replace the existing `profileVisibility` method (lines 65-78) with:

```java
    @BatchMapping(typeName = "User", field = "profileVisibility")
    public Map<UserGraphQLDto, ProfileVisibility> profileVisibility(List<UserGraphQLDto> users) {
        return resolveProfileVisibility(users);
    }

    @BatchMapping(typeName = "CurrentUser", field = "profileVisibility")
    public Map<CurrentUserGraphQLDto, ProfileVisibility> currentUserProfileVisibility(
            List<CurrentUserGraphQLDto> users) {
        return resolveProfileVisibility(users);
    }

    private <T extends UserGraphQLDto> Map<T, ProfileVisibility> resolveProfileVisibility(List<T> users) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<UserPreferences> allPrefs = userPreferencesRepository.findByPlaygroundUserIdIn(userIds);
        Map<String, ProfileVisibility> byUserId = new HashMap<>();
        for (UserPreferences prefs : allPrefs) {
            byUserId.put(prefs.getPlaygroundUser().getId(), prefs.getProfileVisibility());
        }
        Map<T, ProfileVisibility> result = new HashMap<>();
        for (T user : users) {
            result.put(user, byUserId.getOrDefault(user.getId(), ProfileVisibility.PUBLIC));
        }
        return result;
    }
```

Note: `CurrentUserGraphQLDto` is already imported in this file — no import change needed.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.UserPreferencesControllerGraphQlTest$CurrentUserProfileVisibility"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java
git add src/test/java/com/wilton/playground/user/controller/UserPreferencesControllerGraphQlTest.java
git commit -m "feat: add profileVisibility batch mapping for CurrentUser"
```

---

### Task 5: Full build verification

- [ ] **Step 1: Run full test suite**

Run: `./gradlew test`
Expected: ALL PASS

- [ ] **Step 2: Run spotless formatting**

Run: `./gradlew spotlessApply`

- [ ] **Step 3: Re-run tests after formatting**

Run: `./gradlew test`
Expected: ALL PASS

- [ ] **Step 4: Final commit if formatting changed anything**

```bash
git add -A
git commit -m "style: apply spotless formatting"
```
