# Private Profile Visibility Enforcement — Design Spec

**Goal:** When a user sets `profileVisibility: PRIVATE`, non-followers see a partial User object with restricted fields nulled out — consistently, everywhere the User type is resolved.

**Scope:** Backend partial-User masking + schema changes on the existing `feature/0079-account-settings` branch. Frontend null-safety and profile page UX tracked separately.

**Design principle:** Keep auth logic simple. The backend's only job is to mask the User object. The frontend queries the user, sees `profileVisibility: PRIVATE`, and decides not to load profile sections (followers, games, stats). Games and statistics have their own access controls (game privacy levels) — player profile visibility does not intrude on those.

---

## Design Summary

### What Non-Followers See (Partial User)

| Field | Visible | Rationale |
|-------|---------|-----------|
| `id` | Yes | Needed for follow button |
| `username` | Yes | Basic identity / discovery |
| `displayName` | Yes | Display name is public identity |
| `profilePicture` | Yes | Visual recognition |
| `profileVisibility` | Yes | Tells frontend the visibility level (PUBLIC/PRIVATE) |
| `followerCount` | Yes | Instagram model — counts visible |
| `followingCount` | Yes | Instagram model — counts visible |
| `viewerFollowsUser` | Yes | Frontend needs this for "Follow to see profile" CTA |
| `firstName` | **No** | Restricted — nulled out |
| `lastName` | **No** | Restricted — nulled out |
| `biography` | **No** | Personal content |
| `player` | Yes | `User.player` stays `Player!` — frontend simply doesn't query it for PRIVATE profiles. Game displays use `TeamInstance.players` / `IndividualParticipant.player` (not `User.player`), so no game rendering is affected. |

### Where Backend Enforcement Applies

Partial-User masking (null `firstName`, `lastName`, `biography`) applies to these User resolution paths:

| Path | Controller / Method | Rationale |
|------|-------------------|-----------|
| `user(input)` query | `UserController.user()` | Direct profile lookup — returns partial User instead of null |
| `searchUsers` query | `UserController.searchUsers()` | Discovery — partial User for PRIVATE profiles |
| `HasUser` batch mapping | `UserController.user()` batch (`GameMember`, `ChatRoomMember`, chat messages) | Game/chat contexts — mask personal identity |
| `Follow.follower` / `Follow.following` batch | `FollowController` | Follower lists — followers didn't consent to full name being shown to third parties |
| `Player.user` batch | `UserController.playerUser()` | Game rosters — PRIVATE user playing a game didn't consent to profile details shown to random viewers |

### Consent-Based — No Masking Needed

These paths resolve `User` without masking because the user took a voluntary action that implies consent:

| Path | Controller | Consent Rationale |
|------|-----------|-------------------|
| `NewFollowerNotification.follower` | `NotificationController` | They followed you — consented to being visible to you |
| `GameInvitation.inviter` | `GameInvitationController` | They invited you — consented |
| `GameInvitation.invitee` | `GameInvitationController` | You invited them — you already know who they are |
| `GameInvitationReceivedNotification.inviter` | `NotificationController` | They invited you — consented |
| `MemberJoinedChatMessage.member` / `MemberLeftChatMessage.member` | `SystemChatMessageController` | They joined/left a chat — voluntary action |
| `mutualFollows` query | `FollowController` | Your own data — you follow each other |
| `blockedUsers` query | `FollowController` | You blocked them — you know who they are |
| `FollowUserResponse.user` / `UnfollowUserResponse.user` | `FollowController` | Mutation response for the action you just performed |
| `ImageMedia.addedBy` / `VideoMedia.addedBy` / `LivestreamMedia.addedBy` / `LinkMedia.addedBy` | `GameMediaController` | User uploaded media to a game — consented to being identified as uploader |

### What the Frontend Controls

The frontend queries `user(input)` and checks `profileVisibility`. If `PRIVATE` and `viewerFollowsUser` is false:
- Don't load followers/following lists
- Don't load game history
- Don't load statistics
- Show "Follow to see full profile" CTA

This avoids backend visibility checks in `GameController` and statistics controllers entirely.

### What Has Its Own Access Controls

| Domain | Access Control | Rationale |
|--------|---------------|-----------|
| Games | Game privacy level (public/protected/private) | Games have their own privacy model — player profile visibility doesn't override it |
| Statistics | Governed by game privacy | Stats are game context — if you can see the game, you can see the stats |
| Game rosters | Game privacy level | Participants are visible if the game is visible (as partial User if PRIVATE profile) |

---

## GraphQL Schema Changes

### User Type

```graphql
type User implements Node {
    id: ID!
    username: String!
    displayName: String!
    """
    The user's profile visibility setting.
    When PRIVATE and the viewer is not a follower, restricted fields
    (firstName, lastName, biography) will be null.
    """
    profileVisibility: ProfileVisibility!
    """Null when the profile is private and viewer is not a follower."""
    firstName: String       # was String!
    """Null when the profile is private and viewer is not a follower."""
    lastName: String        # was String!
    biography: String
    player: Player!
    viewerFollowsUser: Boolean
    userFollowsViewer: Boolean
    followerCount: Int!
    followingCount: Int!
    profilePicture: Resource
}
```

**Breaking changes (acceptable per CLAUDE.md — nothing consumes the API yet):**
- `firstName`: `String!` → `String`
- `lastName`: `String!` → `String`
- New field: `profileVisibility: ProfileVisibility!`

**Note:** `User.player` stays `Player!`. Game displays access players via `TeamInstance.players` and `IndividualParticipant.player` (not `User.player`). The frontend simply doesn't query `User.player` for PRIVATE profiles.

### Player Type

```graphql
type Player implements Node {
    id: ID!
    age: Int
    height: Float
    weight: Float
    """Null when the viewer has a blocking relationship with this player's user."""
    user: User              # was User! — fix existing schema/implementation mismatch
}
```

**Fix:** `Player.user` changes from `User!` to `User` to match the existing blocking anonymization behavior (already returns `null` for blocked users, but schema incorrectly declares non-null).

---

## Backend Architecture

### Visibility Check Helper

Add a method to `UserPreferencesService` so masking logic is reusable:

```java
// In UserPreferencesService
public boolean isProfileVisibleTo(String targetUserId, PlaygroundPrincipal principal) {
    UserPreferences prefs = getByUserId(targetUserId);
    return isProfileVisibleTo(prefs, principal, targetUserId);
}

public boolean isProfileVisibleTo(UserPreferences prefs, PlaygroundPrincipal principal, String targetUserId) {
    if (prefs.getProfileVisibility() != ProfileVisibility.PRIVATE) {
        return true; // PUBLIC — always visible
    }
    if (principal == null) {
        return false; // anonymous can't see PRIVATE
    }
    if (principal.id().equals(targetUserId)) {
        return true; // self always visible
    }
    return followRepository.existsByFollowerIdAndFollowingId(principal.id(), targetUserId);
}
```

This requires injecting `FollowRepository` into `UserPreferencesService`.

### Partial User Masking Helper

```java
public static void applyPartialUserMasking(UserGraphQLDto dto) {
    dto.setFirstName(null);
    dto.setLastName(null);
    dto.setBiography(null);
}
```

Three fields. One helper. No flags.

### Modified Files

| File | Change |
|------|--------|
| `user.graphqls` | `firstName`/`lastName` nullable, add `profileVisibility` |
| `player.graphqls` | `Player.user` nullable (fix existing blocking mismatch) |
| `UserPreferencesRepository` | Add `findByPlaygroundUserIdIn(Collection<String>)` for batch loading |
| `UserPreferencesService` | Add `isProfileVisibleTo()` helper (with overload accepting pre-loaded prefs), inject `FollowRepository`, add `applyPartialUserMasking()` |
| `UserPreferencesController` | Add `@BatchMapping(typeName = "User", field = "profileVisibility")` |
| `UserController.user()` | Return partial User instead of null for PRIVATE profiles |
| `UserController` `HasUser` batch mapping | Apply partial-User masking for PRIVATE profiles |
| `UserController` `Player.user` batch mapping | Apply partial-User masking for PRIVATE profiles |
| `UserController.searchUsers()` | Apply partial-User masking for PRIVATE profiles in results |
| `FollowController` `Follow.follower`/`Follow.following` batch mappings | Apply partial-User masking for PRIVATE profiles |

### `profileVisibility` via @BatchMapping (avoids N+1)

The `profileVisibility` field on `User` is resolved via a `@BatchMapping` on `UserPreferencesController`, NOT set on `UserGraphQLDto` directly:

```java
@BatchMapping(typeName = "User", field = "profileVisibility")
public Map<UserGraphQLDto, ProfileVisibility> profileVisibility(List<UserGraphQLDto> users) {
    Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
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

### Partial User Logic in `user()` Query

Instead of returning `null` for PRIVATE profiles:

```java
UserGraphQLDto dto = conversionService.convert(user, UserGraphQLDto.class);
UserPreferences prefs = userPreferencesService.getByUserId(user.getId());
if (!userPreferencesService.isProfileVisibleTo(prefs, principal, user.getId())) {
    UserPreferencesService.applyPartialUserMasking(dto);
}
return dto;
```

### `HasUser` BatchMapping — Partial User Masking

The `@BatchMapping(typeName = "HasUser", field = "user")` resolves `User` for types implementing `HasUser` (`GameMember`, `ChatRoomMember`, chat messages). After building the `UserGraphQLDto` map:

1. Batch-load `UserPreferences` for all resolved user IDs
2. For each PRIVATE user where viewer is not a follower, call `applyPartialUserMasking(dto)`

### `Player.user` BatchMapping — Partial User Masking

The `@BatchMapping(typeName = "Player", field = "user")` resolves `User` for players in game rosters. This is a **separate** batch mapping from `HasUser` (`Player` does not implement `HasUser`). Same pattern:

1. Batch-load `UserPreferences` for all resolved user IDs
2. For each PRIVATE user where viewer is not a follower, call `applyPartialUserMasking(dto)`

Note: This mapping already handles blocked users (returns null). The PRIVATE masking is additive — blocked users still get null, PRIVATE non-followed users get partial User.

### `Follow.follower` / `Follow.following` BatchMapping — Partial User Masking

`FollowController` has dedicated batch mappings for `Follow.follower` and `Follow.following` (`Follow` does not implement `HasUser`). Same pattern:

1. Batch-load `UserPreferences` for all resolved user IDs
2. For each PRIVATE user where viewer is not a follower, call `applyPartialUserMasking(dto)`

### `searchUsers` — Partial User Masking

After converting results to `UserGraphQLDto`:

1. Batch-load `UserPreferences` for all result user IDs
2. For each PRIVATE user where viewer is not a follower, call `applyPartialUserMasking(dto)`

---

## Testing Strategy

### Unit Tests
- `UserPreferencesService.isProfileVisibleTo()` — PUBLIC/PRIVATE × anonymous/self/follower/non-follower
- `UserController.user()` — partial User for PRIVATE non-follower, full User for follower
- `UserController` HasUser batch mapping — partial User for PRIVATE profiles in batch context
- `UserController.searchUsers()` — partial User for PRIVATE profiles in search results

### Integration Tests
- Create user → set PRIVATE → query as non-follower → verify partial User with `profileVisibility: PRIVATE` and nulled fields
- Set PRIVATE → follow the user → verify full User returned
- Set PRIVATE → searchUsers → verify partial User in results (displayName visible, firstName null)
- Game roster contains PRIVATE user → verify partial User (displayName visible, firstName null)

### `@GraphQlTest` Considerations
- Any controller test querying `profileVisibility` on `User` must include `UserPreferencesController.class` in the `@GraphQlTest` annotation (since `profileVisibility` is resolved via `@BatchMapping` on that controller).
- Tests must mock `UserPreferencesRepository` when `profileVisibility` is in the selection set.

---

## Documentation Updates

Update `docs/authorization.md` to reflect the new visibility model:
- Change `user(input)` from "returns null" to "returns partial User"
- Document the 5 masking paths (user query, searchUsers, HasUser batch, Player.user batch, Follow.follower/following batch)
- Document the consent-based paths that are intentionally unmasked (notifications, invitations, media addedBy, mutation responses, mutualFollows, blockedUsers)
- Document that games/statistics are NOT filtered by profile visibility — frontend controls profile page UX
- Note that `showGameHistory`/`showStatistics` preferences exist but are not currently enforced

---

## What Is NOT In Scope

- Frontend null-safety fixes and profile page UX (tracked separately — frontend team reviewing)
- `User.player` nullability — stays `Player!`, frontend doesn't query it for PRIVATE profiles. Game displays use `TeamInstance.players` / `IndividualParticipant.player` (not `User.player`). Note: `Player.user` IS changed to `User` (nullable) — this is a different field, fixing an existing blocking mismatch.
- Backend enforcement on followers/following, games, statistics, player queries (frontend controls visibility of these sections based on `profileVisibility`)
- `showGameHistory`/`showStatistics` enforcement (these preferences exist in `UserPreferences` but are not enforced — future consideration)
- Follow request/approval workflow (follows remain instant, no approval needed)
- Activity feed changes (already scoped to followed users)
