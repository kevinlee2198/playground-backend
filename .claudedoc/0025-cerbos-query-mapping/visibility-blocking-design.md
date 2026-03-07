# Visibility Blocking — Design Addendum to PlanResources Adapter

## Problem

The original PlanResources design (`design.md`) states "blocking prevents contact, not visibility." This is wrong for a sports app where games have real-world locations and times. If A blocks B but B can still see A's game at "Central Park Court 3, Saturday 2pm," the block hasn't provided real safety. Visibility blocking is a safety feature, not a preference.

## Blocking Principle: Structural vs. Social

When A blocks B (bidirectional — both A and B are affected symmetrically):

- **Structural game data** (players, stats, teams) — anonymized but present. Null identifying fields, preserve IDs and stat values.
- **Social/media content** (livestreams, game files, profiles) — completely hidden.
- **Group chats** — unaffected (Discord model).

## Visibility Rules

### Row-Level (Complete Hiding)

| Resource | Behavior | Enforcement |
|---|---|---|
| Player profile (direct fetch) | Not found | PlanResources `KIND_CONDITIONAL` |
| User profile (direct fetch) | Not found | PlanResources `KIND_CONDITIONAL` |
| Livestream | Hidden entirely | PlanResources `KIND_CONDITIONAL` |
| Resource metadata / game files | Hidden entirely | PlanResources `KIND_CONDITIONAL` |
| User search results | Hidden | Service-layer filter |

### Field-Level (Null Anonymization)

| Context | Behavior | Enforcement |
|---|---|---|
| Player in game participant list | Player fields null (name, bio, etc.), ID kept | GraphQL resolver |
| Player's user in game context | `user` field returns null | GraphQL resolver |
| Stat line (box score) | Stats visible, player identity fields null | GraphQL resolver |

### Unaffected

| Resource | Why |
|---|---|
| Game (direct fetch / feed) | Always visible — structural data preserved |
| Game stats (aggregate) | Always visible — anonymized at field level |
| Group chat rooms | Discord model — blocking doesn't affect shared groups |
| Group chat messages | Messages from blocked users remain visible |

### Behavioral Consistency

Direct fetch of a blocked player/user returns **not found**. The same player nested in a game context returns **null fields**. This is not inconsistent — these are two different authorization questions:

- **Row-level**: "Can you access this resource directly?" No → not found.
- **Field-level**: "This resource is part of a parent you CAN access. Can you see identifying fields?" No → null fields.

This follows established patterns (Facebook shows blocked users as "Facebook User" in group posts, GitHub shows suspended users as "[ghost]" in commit history).

## Cerbos Policy Changes

### New Principal Attribute: `blocked_user_ids`

A set of all user IDs the principal has blocked or been blocked by (bidirectional). Loaded once per request:

```sql
SELECT CASE WHEN requester_id = :principalId THEN addressee_id ELSE requester_id END
FROM friendship
WHERE friendship_status = 'BLOCKED'
AND (requester_id = :principalId OR addressee_id = :principalId)
```

Passed to Cerbos as `request.principal.attr.blocked_user_ids`.

### Policy Condition Pattern

Applied to player, livestream, and resource-metadata READ rules:

```yaml
condition:
  match:
    expr: |-
      !has(request.principal.attr.blocked_user_ids) ||
      size(request.principal.attr.blocked_user_ids) == 0 ||
      !(request.resource.attr.player_user_id in request.principal.attr.blocked_user_ids)
```

The `!has()` and `size() == 0` guards handle the case where the principal has blocked nobody.

### Updated PlanResources Results

| Resource | Before | After |
|---|---|---|
| game | ALWAYS_ALLOWED | ALWAYS_ALLOWED (unchanged) |
| player | ALWAYS_ALLOWED | CONDITIONAL when blocked list non-empty |
| livestream | ALWAYS_ALLOWED | CONDITIONAL when blocked list non-empty |
| resource-metadata | ALWAYS_ALLOWED | CONDITIONAL when blocked list non-empty |
| stats (all types) | ALWAYS_ALLOWED | ALWAYS_ALLOWED (unchanged) |
| chat-room / chat-message | CONDITIONAL (membership) | CONDITIONAL (membership, unchanged) |

Since principal attributes are known at plan time, Cerbos resolves the `blocked_user_ids` list and produces conditions purely on resource attributes (e.g., `NOT IN ('id1', 'id2')`). If the list is empty, Cerbos optimizes to `KIND_ALWAYS_ALLOWED`.

Anonymous users have no blocking relationships — their READ rules remain unconditional.

## JPA Adapter Attribute Mappings

The blocking conditions produce `not(in(...))` AST nodes. The adapter's existing recursive walker handles this: `not` → `cb.not(child)`, `in` → `path.in(collection)`. No new operator code needed.

New attribute mappings:

```java
// Player
"request.resource.attr.player_user_id" → new PathMapping<>(root -> root.get("userId"))

// Livestream
"request.resource.attr.livestream_creator_id" → new PathMapping<>(root -> root.get("createdBy"))

// Resource Metadata
"request.resource.attr.resource_owner" → new PathMapping<>(root -> root.get("createdBy"))
```

All use `PathMapping` — no `PredicateMapping` needed for blocking.

## Field-Level Anonymization

### Blocked User Set — Per-Request Cache

A request-scoped bean (`BlockedUserContext`) caches the blocked user ID set for the principal. Loaded lazily, shared across:

1. Cerbos `planResources()` calls (principal attribute)
2. GraphQL field-level resolvers (anonymization checks)
3. Service-layer filters (search)

```java
@Component
@RequestScope
public class BlockedUserContext {
    private Set<String> blockedUserIds; // lazily loaded

    public Set<String> getBlockedUserIds(String principalId) { ... }
    public boolean isBlocked(String userId) { ... }
}
```

### Loading via Window Pagination

Uses a derived query method with Window pagination to limit fetch size:

```java
// FriendshipRepository
Window<Friendship> findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
    String requesterId, FriendshipStatus status1,
    String addresseeId, FriendshipStatus status2,
    ScrollPosition position, Limit limit, Sort sort);
```

The `BlockedUserContext` loops through windows collecting all blocked user IDs, extracting the "other" user ID from each Friendship entity.

### Resolver Behavior

GraphQL resolvers for player/user nested in game context check `BlockedUserContext.isBlocked(userId)`. If blocked, identifying fields return `null`:

**Fields nulled:** `firstName`, `lastName`, `biography`, `age`, `height`, `weight`, `user`

**Fields preserved:** `id`, stat values, team assignment

## Service-Layer Concerns

### User Search

Blocked users filtered from search results via a JPA Specification `NOT IN` filter.

### Search for Games by Player

If the target player's user is in the viewer's blocked set, return empty results immediately (service-layer guard before the query runs).

### Unblocking

Via a "Blocked Users" settings list. Query: `WHERE requester_id = :principalId AND friendship_status = 'BLOCKED'`. Only the blocker (requester) can unblock.

## Summary of Changes

### New Files

| File | Description |
|---|---|
| `BlockedUserContext.java` | Request-scoped bean caching blocked user IDs |
| `docs/authorization-rules.md` | Frontend-facing authorization documentation |

### Modified Cerbos Policies

| File | Change |
|---|---|
| `player.yaml` | Add blocking condition to READ |
| `livestream.yaml` | Add blocking condition to READ |
| `resource_metadata.yaml` | Add blocking condition to READ |

### Modified Java Files

| File | Change |
|---|---|
| `PermissionServiceImpl` | Pass `blocked_user_ids` as principal attribute |
| Player/Livestream/ResourceMetadata attribute maps | Add new PathMappings |
| GraphQL resolvers (player/user in game context) | Add blocking check → null fields |
| User search service | Add blocking filter |
| Game-by-player search service | Short-circuit when target blocked |

### GraphQL Schema Changes

| File | Change |
|---|---|
| `player.graphqls` | Make identifying fields nullable, add description strings |

### No Changes

- Game policy (ALWAYS_ALLOWED)
- Stats policies (ALWAYS_ALLOWED, anonymization is field-level)
- Chat policies (unaffected by blocking)
- JPA adapter core (existing walker handles `not(in(...))`)
- Friendship domain model (uses existing BLOCKED status)

## Future Concerns (Not In Scope)

- **Soft limit on blocked users** (~500 cap) — add if blocking abuse becomes a concern
- **`NOT EXISTS` subquery optimization** — swap `NOT IN` for subquery if blocked lists grow large enough to affect query performance
