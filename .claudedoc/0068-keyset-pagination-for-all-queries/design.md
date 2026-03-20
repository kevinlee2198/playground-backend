# 0068 - Keyset Pagination for All Queries

## Summary

Switch all pagination in the codebase from offset-based (`ScrollPosition.offset()`) to keyset-based (`ScrollPosition.keyset()`). Keyset pagination is O(1) for any page depth vs offset's O(n), and it naturally aligns with the Relay cursor-based connection spec the GraphQL schema uses.

The rule: **always use keyset pagination unless there is a specific reason not to.** There is currently no such reason anywhere in this codebase.

---

## Background

Spring Data JPA's `Window<T>` supports both pagination strategies. The strategy is determined at runtime by the `ScrollPosition` type passed to the repository:

- `ScrollPosition.offset()` → `OFFSET n LIMIT m` (current default everywhere except `friendsActivityFeed`)
- `ScrollPosition.keyset()` → `WHERE (col1, col2) < (?, ?) LIMIT m` (used only by `friendsActivityFeed`)

The GraphQL Relay cursor spec (`first`/`after`/`last`/`before`) works with both. Spring GraphQL encodes the position (offset index or keyset column values) as the cursor string. Clients are unaware of the underlying strategy. Since nothing consumes this API yet, the cursor format change is non-breaking.

---

## Changes

### Category 1: User-facing `@QueryMapping` methods

These accept `ScrollSubrange` from Spring GraphQL and return `Window<T>` mapped to Relay connections.

**Change**: `GraphQLScrollUtil.defaultScrollPosition(subrange)` → `GraphQLScrollUtil.defaultKeysetPosition(subrange)`

| # | Controller | Method | Sort columns |
|---|-----------|--------|-------------|
| 1 | `GameController` | `games()` | User-provided + `id` tiebreaker (already present) |
| 2 | `NotificationController` | `notifications()` | `createdDate` DESC + needs `id` tiebreaker |
| 3 | `ChatRoomController` | `chatRooms()` | `lastModifiedDate` DESC + needs `id` tiebreaker |
| 4 | `ChatMessageController` | `chatMessages()` | `createdDate` ASC + needs `id` tiebreaker |
| 5 | `FriendController` | `friendships()` | Needs audit — may need `id` tiebreaker |
| 6 | `BasketballBoxScoreController` | `basketballBoxScores()` | Needs audit — may need `id` tiebreaker |

### Category 2: Nested field `@SchemaMapping` methods

These accept `ScrollSubrange` from a parent type's field and return `Window<T>`.

**Change**: Same — `defaultScrollPosition` → `defaultKeysetPosition`

| # | Controller | Method | Sort columns |
|---|-----------|--------|-------------|
| 7 | `GameParticipantController` | `participants()` | `id` ASC |
| 8 | `GameMemberController` | `members()` | Needs audit |
| 9 | `LivestreamController` | `livestreams()` | Needs audit |
| 10 | `ResourceController` | `gameMedia()` | Needs audit |
| 11 | `ChatRoomController` | `members()` | Needs audit |

### Category 3: Internal `@BatchMapping` with manual pagination loops

These loop through pages using `window.positionAt(window.size() - 1)` to fetch all entities in batches.

**Change**: Switch the initial `ScrollPosition.offset()` to `ScrollPosition.keyset()` at the start of the loop.

| # | Controller | Method |
|---|-----------|--------|
| 12 | `ChatMessageController` | `replyTo()` batch |
| 13 | `ChatRoomController` | `chatRoom()` batch |
| 14 | `NotificationController` | `sender()` batch |
| 15 | `NotificationController` | `accepter()` batch |
| 16 | `NotificationController` | `game()` batch |
| 17 | `FriendController` | `friendship()` batch |
| 18 | `GameParticipantController` | `player()` batch |
| 19 | `LocationController` | `location()` batch |
| 20 | `AbstractStatisticController` | `batchMapPlayer()` |

### Category 4: `Scrollable.ofSize()` and `Scrollable.unbounded()` single-fetch operations

These fetch a bounded set of entities in one shot. Currently use `ScrollPosition.offset()` and `Sort.unsorted()`.

**Change**: Switch to `ScrollPosition.keyset()` and add `Sort.by("id")` (keyset requires a sort for well-defined ordering).

| # | Location | Current |
|---|---------|---------|
| 21 | `Scrollable.ofSize(int)` | `ScrollPosition.offset()`, `Sort.unsorted()` |
| 22 | `Scrollable.unbounded()` | `ScrollPosition.offset()`, `Sort.unsorted()` |
| 23 | `GameController.gameMetadata()` batch | Uses `Scrollable(offset(), Limit, Sort.by("id"))` — just switch position |
| 24 | `GameParticipantController` metadata batches | Uses `Scrollable.ofSize()` |
| 25 | `NotificationController` bounded batches | Uses `Scrollable.ofSize()` |

### Already correct (no changes needed)

- `FeedController.friendsActivityFeed()` — already uses `defaultKeysetPosition` with `KeysetWindows` native SQL

---

## Sort tiebreaker rule

Keyset pagination requires a **unique tiebreaker** as the last sort column. Without it, rows with identical sort values produce ambiguous cursor positions and can be duplicated or skipped across pages.

**Rule**: Every query must end its sort with a unique column (typically `id`).

Audit each query and add `.and(Sort.by("id"))` where missing. The `games()` query already does this.

---

## Implementation plan

1. Update `Scrollable.ofSize()` and `Scrollable.unbounded()` to use `ScrollPosition.keyset()` and `Sort.by("id")`
2. Switch all Category 1-2 methods: `defaultScrollPosition` → `defaultKeysetPosition`
3. Switch all Category 3 methods: initial `ScrollPosition.offset()` → `ScrollPosition.keyset()`
4. Audit and add `id` tiebreaker to all sorts that don't have one
5. Run full test suite (`./gradlew test`)
6. Fix any failures

---

## Risks

- **Spring Data JPA keyset + complex Specifications**: The `games()` query uses `JpaSpecificationExecutor.findBy()` with Cerbos-generated specs that have joins and subqueries. Keyset pagination adds its own WHERE clause based on sort columns — this should compose correctly via AND, but needs testing.
- **Sort.unsorted() incompatibility**: Keyset pagination with no sort is undefined. All `Scrollable.ofSize()` / `unbounded()` callers must have a sort. Adding `Sort.by("id")` to the factory methods handles this.
- **No API consumers**: Cursor format changes are non-breaking since nothing consumes this API yet.
