# GraphQL Schema Review

## 1. `BoxScoreSavedEvent` is basketball-only

**Severity: High** | **Effort: Medium** | **File: game.graphqls:1210-1214**

```graphql
type BoxScoreSavedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  basketballBoxScores: [BasketballBoxScore!]!  # Only basketball!
}
```

This is subscribed to via `gameEvents(gameId: ID!)` but only handles basketball. Football, tennis, pickleball, baseball, volleyball stats saves produce no event. Either:
- Make it sport-polymorphic with a `union StatisticsSaved = BasketballBoxScore | FootballOffensiveStats | ...`
- Or create per-sport events: `BasketballBoxScoreSavedEvent`, `FootballOffensiveStatsSavedEvent`, etc.

---

## 2. `ConfirmUploadResult` has two success types

**Severity: High** | **Effort: Low** | **File: resource.graphqls:178**

**Decision: Refactor using Option B (separate mutations).** Decided via 3-agent debate.

```graphql
# CURRENT (problematic)
union ConfirmUploadResult = ConfirmUploadResponse | ConfirmGameMediaUploadResponse | ResourceNotFoundError
```

The client calling `confirmUpload` gets two different success shapes depending on context (`resource: Resource!` vs `gameMedia: GameMedia!`). The client must already know which upload context it used to parse the result.

### Why this must change

1. **Cross-module dependency inversion.** `common.file.controller.ResourceController` imports `core.service.GameMediaService` and `core.controller.dto.ConfirmGameMediaUploadResponseGraphQLDto`. In a Spring Modulith project, `common` depending on `core` is a dependency inversion that cannot be fixed without splitting the mutation -- the return type `GameMedia` forces `common` to know about `core` regardless of how the GameMedia is created.
2. **Two success types in one union.** The client must branch on `__typename` to get at the actual payload, despite already knowing the context. Each mutation should have one predictable success shape.
3. **Implementation cost is bounded.** One new `@MutationMapping`, one input record, one result union, one test. Existing DTO and test coverage moves, not duplicates.

### Approach: Option B -- Separate mutations

`confirmUpload` stays for non-game uploads (profile pictures). A new `confirmGameMediaUpload` mutation moves into the `core` module where it belongs.

### Change map

| File | Change |
|------|--------|
| `resource.graphqls` | Simplify union: `ConfirmUploadResult = ConfirmUploadResponse \| ResourceNotFoundError`. Remove `ConfirmGameMediaUploadResponse` from this file. |
| `game-media.graphqls` | Add new mutation type, input, and result union: `confirmGameMediaUpload(input: ConfirmGameMediaUploadInput!): ConfirmGameMediaUploadResult!`. Add `input ConfirmGameMediaUploadInput { resourceId: ID! }`. Add `union ConfirmGameMediaUploadResult = ConfirmGameMediaUploadResponse \| ResourceNotFoundError \| GameNotFoundError`. |
| `schema.graphqls` | Add `confirmGameMediaUpload` to the `Mutation` type. |
| `ResourceController.java` | Remove the game media branch (lines 111-116). Remove `GameMediaService` import and constructor dependency. The method now always returns `ConfirmUploadResponseGraphQLDto` or `ResourceNotFoundError`. |
| `core` module controller (new method in existing `GameMediaController.java` or similar) | Add `@MutationMapping confirmGameMediaUpload(...)` that calls `resourceService.confirmUpload()` + `gameMediaService.createGameMediaForUpload()` and returns `ConfirmGameMediaUploadResponseGraphQLDto`. |
| `ResultUnionTypeResolverConfiguration.java` | Add `wiringBuilder.type("ConfirmGameMediaUploadResult", b -> b.typeResolver(resolver))`. |
| `ResourceControllerGraphQlTest.java` | Remove game media confirm test (if any). |
| New or existing test in `core` | Add test for `confirmGameMediaUpload` mutation covering success and not-found cases. |

### Dissenting view

The strongest counterargument: the client already knows its upload context, so two inline fragments are trivial -- the "problem" has near-zero client cost. If the cross-module dependency didn't exist, keeping the current design would be defensible. The schema issue alone is a style preference; the module boundary violation is what makes it a mandate.

---

## 3. `followers`/`following` are root queries, not User fields

**Severity: Medium** | **Effort: Medium** | **File: schema.graphqls:111-131**

```graphql
type Query {
  followers(userId: ID!, ...): FollowConnection!
  following(userId: ID!, ...): FollowConnection!
}
```

In a graph API, these belong on `User`:

```graphql
type User {
  followers(first: Int, after: String): FollowConnection!
  following(first: Int, after: String): FollowConnection!
}
```

This lets clients query `user(input: ...) { followers { ... } }` naturally and avoids an extra round-trip or parallel query. Same argument applies to the 10 statistics root queries -- they could live on `Game` or `Player`.

---

## 4. `CurrentUser` is missing `followerCount`/`followingCount`

**Severity: Medium** | **Effort: Low** | **File: user.graphqls:53-66**

`User` has both counts but `CurrentUser` doesn't. The client can't render the logged-in user's own profile counts from `me` -- it needs a separate `user(input: { id: "..." })` query. Add them:

```graphql
type CurrentUser implements Node {
  # ... existing fields ...
  followerCount: Int!
  followingCount: Int!
  profileVisibility: ProfileVisibility!
}
```

`profileVisibility` is also absent -- it's only on `UserPreferences` (via extend), but `User` exposes it directly. The "my profile" view needs it readily available.

---

## 5. No unread counts for chat or notifications

**Severity: Medium** | **Effort: Medium**

For a social/sports app, clients need badge counts:
- `ChatRoom` has no `unreadMessageCount: Int!`
- `CurrentUser` / notifications have no `unreadNotificationCount: Int!`

Without these, the app must fetch full lists and count client-side, or poll repeatedly. These are essential fields for mobile badge rendering and conversation list UI.

---

## 6. `PlayerNotFoundError` missing from all statistics save unions

**Severity: Medium** | **Effort: Low** | **File: statistics.graphqls**

Every statistics save mutation takes a `playerId` but the result unions don't include `PlayerNotFoundError`:

```graphql
union SaveBasketballBoxScoreResult = SaveBasketballBoxScoreResponse | GameNotFoundError | InvalidSportTypeError
# No PlayerNotFoundError -- but playerId is an input!
```

This applies to all 20+ statistics mutations. If a player ID is invalid, the error falls through to the generic GraphQL errors array instead of being typed.

---

## 7. Statistics queries bloat root Query

**Severity: Low** | **Effort: High** | **File: schema.graphqls:226-333**

10 separate root queries for sport-specific statistics. These would be more natural as fields on `Game` or `Player`:

```graphql
type Game {
  basketballBoxScores(first: Int, after: String): BasketballBoxScoreConnection!
  # ... etc
}

type Player {
  basketballBoxScores(input: BasketballBoxScoreFilterInput!, ...): BasketballBoxScoreConnection!
  # ... etc
}
```

This moves the relationship into the graph and removes the need for `gameIds`/`playerIds` filter inputs.

---

---

## 8. Spring Modulith not enforced

**Severity: High** | **Effort: High**

The `ConfirmUploadResult` issue (#2) is a symptom of a systemic module boundary problem. See [modulith-refactoring.md](modulith-refactoring.md) for the full analysis, proposed structure, and incremental sequencing plan.

---

## Summary

| # | Issue | Severity | Effort |
|---|-------|----------|--------|
| 1 | BoxScoreSavedEvent basketball-only | **High** | Medium |
| 2 | ~~ConfirmUploadResult two success types~~ | ~~**High**~~ | ~~Low~~ | **Fixed** |
| 3 | ~~followers/following as root queries~~ | ~~**Medium**~~ | ~~Medium~~ | **Fixed** |
| 4 | ~~CurrentUser missing counts/visibility~~ | ~~**Medium**~~ | ~~Low~~ | **Fixed** |
| 5 | No unread counts | **Medium** | Medium |
| 6 | PlayerNotFoundError missing from stats | **Medium** | Low |
| 7 | Stats queries bloating root Query | **Low** | High |
| 8 | Spring Modulith not enforced | **High** | High |