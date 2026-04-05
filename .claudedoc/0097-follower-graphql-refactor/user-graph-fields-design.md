# User Graph Fields Design

Addresses graphql-schema-review.md issues #3 and #4.

## Decisions

- **Flat fields** on `User` — no grouping object for follow-related fields
- **`User` only** for `followers`/`following` connections — `CurrentUser` gets scalars only
- **Breaking change** — remove root queries, no deprecation (nothing consumes the API yet)

## Issue 3: Move followers/following to User type fields

### Schema

Remove from `Query` in `schema.graphqls`:

```graphql
# DELETE these two root queries
followers(userId: ID!, first: Int, after: String, last: Int, before: String): FollowConnection!
following(userId: ID!, first: Int, after: String, last: Int, before: String): FollowConnection!
```

Add to `User` in `user.graphqls`:

```graphql
type User implements Node {
    # ... existing fields ...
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
}
```

`mutualFollows` and `blockedUsers` stay as root queries — they're viewer-scoped with no natural parent type.

### Backend

**`FollowController.java`:**
- Change `@QueryMapping followers(...)` to `@SchemaMapping(typeName = "User", field = "followers")` taking a `UserGraphQLDto` source parameter. Extract `userId` from `source.getId()` instead of `@Argument`.
- Same for `following(...)`.
- Remove the `@Argument String userId` parameter from both methods.

**N+1 tradeoff:** `@SchemaMapping` resolves per-parent (not batched). `@BatchMapping` cannot be used here because it returns `Map<Source, Result>` — incompatible with per-item paginated `Window<T>` results. This is acceptable because `followers`/`following` connections are only queried when drilling into a single user profile, never in list contexts (search results, notifications, etc.). Clients select these fields only on the `user(input:)` query, so the N+1 case doesn't arise in practice.

### Frontend

**`playground-web-client/src/app/[locale]/user/[username]/actions.ts`:**
- `loadFollowers()`: change from root `followers(userId:)` query to `user(input: { id }) { followers(...) { ... } }`
- `loadFollowing()`: same pattern
- No component changes needed — data flows through props

## Issue 4: Add missing scalars to CurrentUser

### Schema

Add to `CurrentUser` in `user.graphqls`:

```graphql
type CurrentUser implements Node {
    # ... existing fields ...
    """Number of users who follow the current user."""
    followerCount: Int!
    """Number of users the current user follows."""
    followingCount: Int!
    """The current user's profile visibility setting."""
    profileVisibility: ProfileVisibility!
}
```

**Why `profileVisibility` directly on `CurrentUser`:** `me { preferences { profileVisibility } }` already works today via the `preferences` field. Adding it as a top-level field mirrors `User.profileVisibility`, avoids the extra resolver hop for profile header rendering, and keeps `CurrentUser` consistent with `User` for fields the frontend needs on the profile screen.

### Backend

**`FollowController.java`** — Add `@BatchMapping` methods for `CurrentUser`:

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

**Generic helper refactor:** `resolveCount` is currently typed as `List<UserGraphQLDto>` → `Map<UserGraphQLDto, Integer>`. Java generics invariance means `List<CurrentUserGraphQLDto>` won't compile. Make the helper generic:

```java
private <T extends UserGraphQLDto> Map<T, Integer> resolveCount(
        List<T> users, Function<Set<String>, Map<String, Long>> countFn)
```

Same applies to `resolveFollowState` if `viewerFollowsUser`/`userFollowsViewer` are ever needed on `CurrentUser`.

**`UserPreferencesController.java`** — Add `@BatchMapping` for `CurrentUser`:

```java
@BatchMapping(typeName = "CurrentUser", field = "profileVisibility")
public Map<CurrentUserGraphQLDto, ProfileVisibility> currentUserProfileVisibility(
        List<CurrentUserGraphQLDto> users) {
    // Extract shared helper from the existing User batch mapping
}
```

Same generic type issue — extract a shared `<T extends UserGraphQLDto>` helper for the profileVisibility resolution logic.

### Frontend

**`playground-web-client/src/components/auth/actions.ts`** — Add fields to `me` query:

```typescript
me: {
    // ... existing fields ...
    followerCount: true,
    followingCount: true,
    profileVisibility: true,
}
```

No component changes needed — components already render these fields from props.

## Testing

**Issue 3 — breaking test changes:**
- `FollowControllerGraphQlTest.Followers.followers_returnsFollowConnection()` — rewrite GraphQL document from root `followers(userId:)` to `user(input: { id: ... }) { followers(...) { ... } }`. Add stub for `playgroundUserService.getUserStrict(...)` since the `user` query now drives resolution.
- `FollowControllerGraphQlTest.Following.following_returnsFollowConnection()` — same rewrite pattern.
- The `@GraphQlTest` class declaration may need `UserController.class` added to controllers if not already present (it is already included).
- Verify the old root queries return errors when queried directly.

**Issue 4 — new tests:**
- Add test cases to verify `me { followerCount followingCount profileVisibility }` returns correct values.
- Can extend existing `UserControllerGraphQlTest` or `UserPreferencesControllerGraphQlTest`.

## Not in scope

- `followers`/`following` connections on `CurrentUser` (use `user(input:)` for paginated lists)
- Grouping follow fields into a wrapper type
- Deprecation strategy (breaking change is fine per CLAUDE.md)
