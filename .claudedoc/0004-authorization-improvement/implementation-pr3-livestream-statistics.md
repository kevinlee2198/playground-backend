# PR 3: Livestreams & Statistics Authorization — Implementation Plan

## Overview

This PR enforces the authorization rules defined in the product proposal for livestreams and statistics. It depends on PR 1 (Cerbos foundation: derived roles files, `ResourceAttributeEnricher` pattern, `SecurityUtil` enricher overloads) and PR 2 (Game & Participation: `statEntryMode` and `resultsFinalized` fields on the game, participant-level authorization for team/individual metadata scores). Those PRs are assumed to be merged. PR 1 establishes the derived role files and the `gameParticipant` / `gameOrganizer` / `livestreamCreator` derived roles with snake_case attribute names. The `game` table now has `stat_entry_mode` (e.g., `OPEN` / `SELF_REPORT`) and `results_finalized` (boolean) columns.

---

## 1. Cerbos Policy Changes

### 1.1 Derived Roles Background

PR 1 defines `game_organizer` and `game_participant` in `derived_roles_game.yaml` (name: `game_roles`). These roles check `request.resource.attr.game_organizer_id` and `request.resource.attr.game_participant_ids` respectively. PR 1 also defines `livestream_creator` in `derived_roles_common.yaml` (name: `common_roles`), which checks `request.resource.attr.livestream_creator_id`. No new derived roles are added in PR 3.

The derived roles this PR relies on (from PR 1):

```yaml
# derived_roles_game.yaml (name: game_roles)
- name: game_organizer
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.game_organizer_id == request.principal.id

- name: game_participant
  parentRoles: ["user"]
  condition:
    match:
      expr: request.principal.id in request.resource.attr.game_participant_ids
```

```yaml
# derived_roles_common.yaml (name: common_roles)
- name: livestream_creator
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.livestream_creator_id == request.principal.id
```

### 1.2 `cerbos/policies/livestream.yaml`

**Current state:** `start` is open to any authenticated `user`. `end` is only guarded by the `owner` derived role.

**Required state:**
- `start`: restricted to `game_organizer` or `game_participant` (not any user)
- `end`: allowed for `livestream_creator` (the streamer) or `game_organizer`
- `update`: allowed for `livestream_creator` only
- `read`: open to `anonymous` and `user`

**Updated `livestream.yaml`:**

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
    - game_roles
  resource: "livestream"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous
        - user

    - actions:
        - start
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer
        - game_participant

    - actions:
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - livestream_creator

    - actions:
        - end
      effect: EFFECT_ALLOW
      derivedRoles:
        - livestream_creator
        - game_organizer

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

Note: The `start` rule uses `roles: [user]` in combination with `derivedRoles` because Cerbos evaluates the union of roles and derived roles in a single rule — requiring `user` role AND (`game_organizer` or `game_participant`). Since `game_organizer` and `game_participant` both have `parentRoles: ["user"]`, a user must be authenticated (have the `user` role) and meet the derived-role condition. This is consistent with how derived roles are used in the existing policies.

**Resource attributes required for `livestream`:**

| Attribute | Type | Source |
|---|---|---|
| `livestream_creator_id` | string | `livestream.createdBy` (from `AbstractAuditingEntity`) |
| `game_organizer_id` | string | `game.createdBy` for the game this livestream belongs to |
| `game_participant_ids` | list of strings | user IDs of all players in the game (via `PlaygroundUser.id`, not `Player.id`) |

The `livestream_creator_id` attribute replaces the old `owner` attribute. It serves the same purpose (identifying the stream's creator) but with a semantically clear name. It is populated from `livestream.getCreatedBy()` via the `ResourceAttributeEnrichers.livestreamCreator()` factory. The `game_organizer_id` and `game_participant_ids` attributes must be added to the resource when making Cerbos calls in `LivestreamServiceImpl`.

### 1.3 `cerbos/policies/basketball_box_score.yaml`

**Current state:** `create` and `update` are open to any authenticated `user`.

**Required state:**
- `create`/`update`: restricted to `game_organizer` (always) or `game_participant` with additional conditions based on `stat_entry_mode` and `results_finalized`
- `delete`: restricted to `game_organizer` only
- After finalization (`results_finalized = true`): only `game_organizer` may create/update/delete
- `read`: open to `anonymous` and `user`

All authorization conditions for statistics — including the self-report mode check and the finalization guard — are expressed entirely in Cerbos policy conditions. The Java service layer is responsible only for gathering the context attributes and passing them to Cerbos via the enricher. This keeps Cerbos as the single source of truth for "who can do what" and prevents authorization logic from leaking into Java code.

**Updated `basketball_box_score.yaml`:**

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - common_roles
    - game_roles
  resource: "basketball-box-score"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous
        - user

    # Game organizer can always create/update stats regardless of mode or finalization
    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_organizer

    # Participants can create/update in OPEN mode when not finalized
    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_participant
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.results_finalized == false
              - expr: request.resource.attr.stat_entry_mode == "OPEN"

    # Participants can create/update in SELF_REPORT mode when not finalized AND targeting their own stats
    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_participant
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.results_finalized == false
              - expr: request.resource.attr.stat_entry_mode == "SELF_REPORT"
              - expr: request.resource.attr.target_player_user_id == request.principal.id

    # Only the game organizer can delete stats
    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_organizer

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Resource attributes required for `basketball-box-score`:**

| Attribute | Type | Source |
|---|---|---|
| `game_organizer_id` | string | `game.createdBy` |
| `game_participant_ids` | list of strings | user IDs of all players in the game |
| `results_finalized` | boolean | `game.isResultsFinalized()` |
| `stat_entry_mode` | string | `game.getStatEntryMode().name()` — `"OPEN"` or `"SELF_REPORT"` |
| `target_player_user_id` | string | user ID of the player whose stats are being created/updated |

### 1.4 Participant Metadata (team/individual scores)

Participant metadata (`team-instance` and `individual-participant` resources in Cerbos) already go through `team_instance.yaml` and a corresponding individual participant policy. PR 2 is expected to have tightened those policies to require `game_organizer` or `game_participant` for `update`. PR 3 adds finalization enforcement for those paths in the service layer. No additional Cerbos policy changes are needed for participant metadata beyond what PR 2 delivers.

---

## 2. Schema Changes

### 2.1 Fix `EndLivestreamInput` — Target by Livestream ID

**Problem:** The current `EndLivestreamInput` takes a `gameId`, which looks up the livestream by `(userId, gameId)`. This is ambiguous if a user has somehow ended their stream and there is no active one, and it also prevents the organizer from targeting a specific stream to end (since the organizer is not the stream owner).

**Fix:** Change `EndLivestreamInput` to take the livestream `id` directly.

**File:** `/home/kevinlee/workspace/playground/playground-backend/src/main/resources/graphql/livestream.graphqls`

Replace:
```graphql
input EndLivestreamInput {
    gameId: ID!
}
```

With:
```graphql
"""
End a specific livestream. The caller must be the streamer or the game organizer.
"""
input EndLivestreamInput {
    id: ID!
}
```

### 2.2 Add `UpdateLivestreamInput` and Mutation

Add an `update` mutation for changing a livestream's title and description (livestream_creator only).

**File:** `/home/kevinlee/workspace/playground/playground-backend/src/main/resources/graphql/livestream.graphqls`

Add:
```graphql
"""
Update a livestream's title or description. Only the streamer can do this.
"""
input UpdateLivestreamInput {
    id: ID!
    title: String
    description: String
}

type UpdateLivestreamResponse {
    livestream: Livestream!
}
```

And add to `schema.graphqls` Mutation type:
```graphql
updateLivestream(input: UpdateLivestreamInput!): UpdateLivestreamResponse!
```

### 2.3 Add `FinalizeGameResultsInput` / `UnfinalizeGameResultsInput` Mutations

**File:** `/home/kevinlee/workspace/playground/playground-backend/src/main/resources/graphql/game.graphqls`

Add:
```graphql
"""
Finalize game results. After finalization, only the organizer can modify scores and statistics.
The organizer can undo this with unfinalizeGameResults.
"""
input FinalizeGameResultsInput {
    id: ID!
}

type FinalizeGameResultsResponse {
    game: Game!
}

"""
Reverse finalization, allowing participants to edit scores and statistics again.
"""
input UnfinalizeGameResultsInput {
    id: ID!
}

type UnfinalizeGameResultsResponse {
    game: Game!
}
```

Expose `resultsFinalized` on the `Game` type so clients can read the current state:
```graphql
type Game implements Node & HasLocation {
    # ... existing fields ...
    """
    Whether the organizer has finalized game results. When true, only the organizer
    can modify scores and statistics.
    """
    resultsFinalized: Boolean!
    """
    The stat entry mode for this game.
    """
    statEntryMode: StatEntryMode!
}

enum StatEntryMode {
    OPEN
    SELF_REPORT
}
```

And in `schema.graphqls` Mutation type:
```graphql
finalizeGameResults(input: FinalizeGameResultsInput!): FinalizeGameResultsResponse!
unfinalizeGameResults(input: UnfinalizeGameResultsInput!): UnfinalizeGameResultsResponse!
```

---

## 3. Database Changes

Since the CLAUDE.md instructs us to always add changes to the V1 Flyway migration (because nothing is consuming this DB), all schema changes go into `V1__initial_schema.sql`.

### 3.1 Changes to the `game` table

These columns are expected to be added by PR 2. They are listed here for completeness since PR 3 depends on them:

- `stat_entry_mode TEXT NOT NULL DEFAULT 'OPEN'` — values: `OPEN`, `SELF_REPORT`
- `results_finalized BOOLEAN NOT NULL DEFAULT FALSE`

### 3.2 No additional table changes

No new tables are required for PR 3. The livestream fix (switching from `gameId` lookup to `id` lookup) is a service-layer change only.

---

## 4. Service Layer Changes

### 4.1 Livestream Service

#### 4.1.1 `LivestreamService.java`

Add the following method signatures to the interface at `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/LivestreamService.java`:

```java
Livestream updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal);

void endLivestreamsByGame(Long gameId);
```

`updateLivestream` handles the new `updateLivestream` mutation (livestream_creator only).

`endLivestreamsByGame` is an internal method used by the side-effect handlers (game ended, participant removed).

#### 4.1.2 `LivestreamServiceImpl.java`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/impl/LivestreamServiceImpl.java`

**Change `startLivestream`:** Look up the game's organizer and participant user IDs, then pass them as resource attributes when calling Cerbos using the enricher pattern.

The new flow:
1. Load the game by `request.getGameId()`.
2. Resolve participant user IDs via `gameParticipantUserIdResolver`.
3. Build a `ResourceAttributeEnricher` using `ResourceAttributeEnrichers.gameContext(game.getCreatedBy(), participantUserIds)`.
4. Call `SecurityUtil.canUserPerformActionStrict(principal, "livestream", null, START, enricher)`.

Because this is a `START` action against a new resource (no existing livestream entity), the resource ID will be null. The enricher-based overload from PR 1's `SecurityUtil` handles this correctly.

**Change `endLivestream`:** Look up by `request.getId()` (the livestream's own ID, not gameId). The organizer is allowed to end any stream in their game.

New flow:
1. Find the `Livestream` by ID (throw `ResourceNotFoundException` if absent).
2. Load the game from `livestream.getGame()`.
3. Query participant user IDs.
4. Build an enricher combining `livestream_creator_id`, `game_organizer_id`, and `game_participant_ids`:

```java
ResourceAttributeEnricher enricher = () -> {
    Map<String, PermissionAttribute> attrs = new HashMap<>();
    attrs.put("livestream_creator_id",
            PermissionAttribute.stringValue(livestream.getCreatedBy()));
    attrs.put("game_organizer_id",
            PermissionAttribute.stringValue(game.getCreatedBy()));
    attrs.put("game_participant_ids", PermissionAttribute.listValue(
            participantUserIds.stream()
                    .map(PermissionAttribute::stringValue)
                    .toList()));
    return attrs;
};
```

5. Call `SecurityUtil.canUserPerformActionStrict(principal, "livestream", livestream.getId().toString(), END, enricher)`. If denied, throw `AccessDeniedException`.
6. Set `status = COMPLETE` and save.

**Add `updateLivestream`:**
1. Find the `Livestream` by `request.getId()`.
2. Build the enricher with `livestream_creator_id = livestream.getCreatedBy()` using `ResourceAttributeEnrichers.livestreamCreator(livestream.getCreatedBy())`. No game-level attributes needed — update is livestream_creator only, and the `livestream_creator` derived role only requires `livestream_creator_id`.
3. Call `SecurityUtil.canUserPerformActionStrict(principal, "livestream", livestream.getId().toString(), UPDATE, enricher)`. If denied, throw `AccessDeniedException`.
4. Apply `callIfNotOmitted` for `title` and `description`.
5. Save and return.

**Add `endLivestreamsByGame`:**
1. Find all `LIVE` livestreams for the game using `LivestreamRepository.findByGame_IdAndStatus(Long gameId, LivestreamStatus status)` (new repository method).
2. For each, set `status = COMPLETE`.
3. `saveAll` and return.
4. This method is called internally by event listeners; it does not perform Cerbos checks (it's a system-initiated side effect). The method runs as the system user.

**Constructor:** Add `GameRepository` (already present) and a new `GameParticipantUserIdResolver` helper (see Section 4.4) as dependencies.

#### 4.1.3 New Service DTO: `UpdateLivestreamRequest.java`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/dto/UpdateLivestreamRequest.java`

```java
public class UpdateLivestreamRequest {
    private Long id;
    private ArgumentValue<String> title = ArgumentValue.omitted();
    private ArgumentValue<String> description = ArgumentValue.omitted();

    // getters and setters
}
```

Use `org.springframework.graphql.data.ArgumentValue` consistent with the existing pattern in `BasketballBoxScoreSaveRequest`.

#### 4.1.4 Change Service DTO: `EndLivestreamRequest.java`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/dto/EndLivestreamRequest.java`

Remove `gameId` field and replace with `id` (the livestream's own ID):
```java
public class EndLivestreamRequest {
    private Long id;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
}
```

### 4.2 Livestream Repository

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/repository/LivestreamRepository.java`

Remove the old method:
```java
Optional<Livestream> findByUser_IdAndGame_Id(String userId, Long gameId);
```

Add:
```java
List<Livestream> findByGame_IdAndStatus(Long gameId, LivestreamStatus status);
```

This is used by `endLivestreamsByGame` to find all `LIVE` streams for a game.

The lookup-by-ID for `endLivestream` uses the inherited `JpaRepository.findById(Long id)`.

### 4.3 Livestream Controller Changes

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/controller/LivestreamController.java`

**Change `endLivestream`:** Update the converter call — `EndLivestreamInputGraphQLDto` now has `id` instead of `gameId`.

**Add `updateLivestream` mutation mapping:**
```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public UpdateLivestreamResponseGraphQLDto updateLivestream(
        @Argument UpdateLivestreamInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
    Livestream livestream = livestreamService.updateLivestream(
            conversionService.convert(input, UpdateLivestreamRequest.class), playgroundPrincipal);
    UpdateLivestreamResponseGraphQLDto response = new UpdateLivestreamResponseGraphQLDto();
    response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
    return response;
}
```

**New DTOs (records) to create:**

- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamInputGraphQLDto.java`

  ```java
  public record UpdateLivestreamInputGraphQLDto(
          @NotNull Long id,
          ArgumentValue<String> title,
          ArgumentValue<String> description) {}
  ```

- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamResponseGraphQLDto.java`

  Standard response POJO with `LivestreamGraphQLDto livestream` field and getter/setter.

**Change existing DTO:**

`EndLivestreamInputGraphQLDto.java`: Change field from `Long gameId` to `Long id`.

**New converter:**

`/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/controller/converter/UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest.java`

Implements `Converter<UpdateLivestreamInputGraphQLDto, UpdateLivestreamRequest>`. Maps `id`, `title`, and `description`.

**Update existing converter:**

`EndLivestreamInputGraphQLDtoToEndLivestreamRequest.java`: Change `destination.setGameId(source.gameId())` to `destination.setId(source.id())`.

### 4.4 Helper: Game Participant User ID Resolver

Several services (livestream, statistics) need to resolve the set of user IDs of all participants in a game to pass as the `game_participant_ids` resource attribute. This is a cross-cutting concern.

**New class:** `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/GameParticipantUserIdResolver.java`

This is a `@Service` that takes `TeamInstanceRepository` and `IndividualParticipantRepository` as dependencies (already injected into `GameParticipantServiceImpl`) and provides:

```java
/**
 * Resolves the set of PlaygroundUser IDs (JWT sub) of all players
 * participating in a game (across all teams or as individuals).
 * Used to populate the game_participant_ids Cerbos resource attribute.
 */
@Service
public class GameParticipantUserIdResolver {

    public Set<String> resolveParticipantUserIds(Long gameId) {
        // Query the DB for all user IDs of players in this game.
        // Needs a JPQL query that joins:
        //   team_instance -> team_player -> player -> playground_user
        // OR
        //   individual_participant -> player -> playground_user
        // Return the Set<String> of playground_user.id values.
    }
}
```

**New repository query on `TeamInstanceRepository`:**

```java
@Query("""
    SELECT u.id FROM TeamInstance ti
    JOIN ti.players p
    JOIN p.user u
    WHERE ti.game.id = :gameId
    """)
Set<String> findUserIdsByGameId(@Param("gameId") Long gameId);
```

**New repository query on `IndividualParticipantRepository`:**

```java
@Query("""
    SELECT p.user.id FROM IndividualParticipant ip
    JOIN ip.player p
    WHERE ip.game.id = :gameId
    """)
Set<String> findUserIdsByGameId(@Param("gameId") Long gameId);
```

The resolver combines both queries and returns the union. The resolver calls both queries regardless of sport type (one will return an empty set for the wrong participation type — this is acceptable).

**Performance note:** This query runs on every stat or livestream auth check. Since it reads from indexed columns (`game_id` on both tables), it should be fast. No caching is added initially; if profiling shows it is a hot path, a short-lived request-scoped cache can be added later.

### 4.5 Statistics Service Changes

#### 4.5.1 `AbstractStatisticService.java`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`

**Inject `GameParticipantUserIdResolver` via constructor.**

**Change `convertSaveRequestsToEntities`:**

Step 2 (Build Permission Requests) must be changed to pass all authorization context attributes to Cerbos. Since all authorization conditions — including the self-report mode check and finalization guard — are expressed in the Cerbos policy, the Java service layer only needs to gather attributes and pass them. No Java-side finalization or self-report checks are needed.

For each `create`/`update` request, resolve the target player's user ID (needed for the `target_player_user_id` attribute in SELF_REPORT mode), then build a richer enricher:

```java
private ResourceAttributeEnricher statisticEnricher(
        Game game, Set<String> participantUserIds, String targetPlayerUserId) {
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
        attrs.put("game_participant_ids", PermissionAttribute.listValue(
                participantUserIds.stream().map(PermissionAttribute::stringValue).toList()));
        attrs.put("results_finalized", PermissionAttribute.boolValue(game.isResultsFinalized()));
        attrs.put("stat_entry_mode", PermissionAttribute.stringValue(game.getStatEntryMode().name()));
        if (targetPlayerUserId != null) {
            attrs.put("target_player_user_id", PermissionAttribute.stringValue(targetPlayerUserId));
        }
        return attrs;
    };
}
```

The call site in `convertSaveRequestsToEntities`:
1. Resolves `participantUserIds` once per game ID (before the per-request loop) using `gameParticipantUserIdResolver.resolveParticipantUserIds(gameId)`.
2. For each save request, resolves `targetPlayerUserId` from the player entity (see Section 4.5.2 below for the player query).
3. Calls `SecurityUtil.canUserPerformActionStrict(principal, resourceName, existingId, action, statisticEnricher(game, participantUserIds, targetPlayerUserId))`.

Cerbos evaluates all conditions — including finalization and self-report mode — based on the attributes provided. If any condition fails, Cerbos denies the action and `canUserPerformActionStrict` throws `AccessDeniedException`.

**Change `deleteStatistics`:** Enrich the permission resource with `game_organizer_id` and `game_participant_ids` attributes in the `checkBatchPermissions` call. Override `buildPermissionCheck` in `AbstractStatisticService` (see Section 4.5.3). For delete, `results_finalized` and `stat_entry_mode` are not needed because the Cerbos delete rule only checks `game_organizer` with no condition. However, the game context attributes (`game_organizer_id`, `game_participant_ids`) are still required so the `game_organizer` derived role can be evaluated. Include them via the enricher.

#### 4.5.2 Resolving Target Player User ID

The `BasketballBoxScoreSaveRequest` carries a `playerId` (the `Player` entity ID, a `BIGINT`). To populate `target_player_user_id`, we need the `PlaygroundUser.id` (a `TEXT`, the Keycloak `sub`). The `Player` entity has a `user` relationship: `player.getUser().getId()`.

Since we already know all `playerIds` in the batch, a single query suffices:

```java
// New method on PlayerRepository:
@Query("SELECT p FROM Player p JOIN FETCH p.user WHERE p.id IN :playerIds")
List<Player> findWithUserByIdIn(@Param("playerIds") Set<Long> playerIds);
```

Build a `Map<Long, String> playerIdToUserId` from this query result and use it to populate `target_player_user_id` in the enricher for each request.

#### 4.5.3 `AbstractConnectionService.java`

File: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/service/AbstractConnectionService.java`

The `checkBatchPermissions` method currently builds `PermissionActionsOnResource` using `buildPermissionActionsOnResource` which only sets the basic owner attribute. For statistics, extra game-level attributes are needed.

Provide an overrideable method that subclasses can override:

```java
protected PermissionActionsOnResource buildPermissionCheck(T entity, PlaygroundResourceAction action) {
    return SecurityUtil.buildPermissionActionsOnResource(resourceName, entity, action);
}
```

Subclasses (`AbstractStatisticService`) override this to inject game-level attributes via the enricher. The `checkBatchPermissions` method then calls `this.buildPermissionCheck(entity, action)` instead of the static utility.

This keeps the base class generic while allowing enrichment in subclasses.

### 4.6 Finalization Mutations

**New service method on `GameLifecycleService`:**

```java
Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal);
Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal);
```

**`GameLifecycleServiceImpl` implementation:**

Both methods:
1. Find the game by ID.
2. Call Cerbos with action `UPDATE` on the `game` resource.
   - The `game.yaml` Cerbos policy already restricts edits to the game organizer. Re-use the existing `UPDATE` action, since finalization is conceptually an update to game-level settings. The game organizer is already the only one who can update it.
   - Use `PlaygroundResourceAction.UPDATE` to keep things simple.
3. Set `game.setResultsFinalized(true)` or `false`.
4. Save and return.

**`GameController` additions:**

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public FinalizeGameResultsResponseGraphQLDto finalizeGameResults(
        @Argument FinalizeGameResultsInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
    Game game = gameLifecycleService.finalizeGameResults(input.id(), playgroundPrincipal);
    FinalizeGameResultsResponseGraphQLDto response = new FinalizeGameResultsResponseGraphQLDto();
    response.setGame(toGameGraphQLDto(game));
    return response;
}

@PreAuthorize("isAuthenticated()")
@MutationMapping
public UnfinalizeGameResultsResponseGraphQLDto unfinalizeGameResults(
        @Argument UnfinalizeGameResultsInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
    Game game = gameLifecycleService.unfinalizeGameResults(input.id(), playgroundPrincipal);
    UnfinalizeGameResultsResponseGraphQLDto response = new UnfinalizeGameResultsResponseGraphQLDto();
    response.setGame(toGameGraphQLDto(game));
    return response;
}
```

**New DTOs (records):**

- `FinalizeGameResultsInputGraphQLDto`: `record FinalizeGameResultsInputGraphQLDto(@NotNull Long id) {}`
- `FinalizeGameResultsResponseGraphQLDto`: POJO with `GameGraphQLDto game` field.
- `UnfinalizeGameResultsInputGraphQLDto`: `record UnfinalizeGameResultsInputGraphQLDto(@NotNull Long id) {}`
- `UnfinalizeGameResultsResponseGraphQLDto`: POJO with `GameGraphQLDto game` field.

All in: `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/core/controller/dto/`

**`Game` entity changes** (PR 2 is expected to add these; listed for completeness):

- `results_finalized BOOLEAN NOT NULL DEFAULT FALSE` column in V1 SQL
- `resultsFinalized` field in `Game.java`
- `stat_entry_mode TEXT NOT NULL DEFAULT 'OPEN'` column in V1 SQL
- `statEntryMode` enum field in `Game.java` using a `StatEntryMode` Java enum in `com.wilton.playground.common.core`

**`GameGraphQLDto` changes:** Add `resultsFinalized: Boolean!` and `statEntryMode: StatEntryMode!` fields to the DTO and the converter that populates it from `Game`.

---

## 5. Side Effects

### 5.1 End Livestreams When a Participant Is Removed from a Game

When a player is removed from a game, any active livestream they have for that game must be ended.

**Where:** In `GameParticipantServiceImpl`, in the methods that remove players.

The player being removed is identified by their `Player.id`. We need their `PlaygroundUser.id` to look up the livestream (since `livestream.user_id` references `playground_user.id`).

**Methods to update:**
- `removePlayerFromTeamInstance(Long teamInstanceId, Long playerId, PlaygroundPrincipal principal)`
- `removePlayersFromTeamInstance(Long teamInstanceId, Set<Long> playerIds, PlaygroundPrincipal principal)`
- `deleteIndividualParticipant(Long gameId, Long playerId, PlaygroundPrincipal principal)`

**Flow for team roster removal:**

After `teamInstanceRepository.removePlayerFromTeamInstance(teamInstanceId, playerId)` succeeds:
1. Resolve the game ID: `teamInstance.getGame().getId()` (the `TeamInstance` is already loaded).
2. For each removed `playerId`, get the user ID: use `playerRepository.findUserIdByPlayerId(playerId)` (new method on `PlayerRepository`):
   ```java
   @Query("SELECT p.user.id FROM Player p WHERE p.id = :playerId")
   Optional<String> findUserIdByPlayerId(@Param("playerId") Long playerId);
   ```
3. Call `livestreamService.endLivestreamByUserAndGame(String userId, Long gameId)` — a new service method that finds a `LIVE` stream for `(userId, gameId)` and marks it complete without a Cerbos check (it is a system-initiated action).

**New `LivestreamService` method:**

```java
/**
 * Ends the active livestream (if any) for a specific user in a specific game.
 * This is a system-initiated side effect; no authorization check is performed.
 */
void endLivestreamByUserAndGame(String userId, Long gameId);
```

Implementation in `LivestreamServiceImpl`:
```java
@Transactional
public void endLivestreamByUserAndGame(String userId, Long gameId) {
    livestreamRepository.findByUser_IdAndGame_IdAndStatus(userId, gameId, LivestreamStatus.LIVE)
            .ifPresent(ls -> {
                ls.setStatus(LivestreamStatus.COMPLETE);
                livestreamRepository.save(ls);
            });
}
```

**New `LivestreamRepository` method:**
```java
Optional<Livestream> findByUser_IdAndGame_IdAndStatus(String userId, Long gameId, LivestreamStatus status);
```

**Injection:** `GameParticipantServiceImpl` needs `LivestreamService` added as a constructor dependency. Check for circular dependency: `LivestreamService` depends on `GameRepository` and `PlaygroundUserRepository` but not on `GameParticipantService`, so there is no cycle.

### 5.2 End Livestreams When a Game Ends

When a game transitions to `COMPLETE`, all active livestreams for that game must be ended.

**Where:** In `GameNotificationListener.onGameEnd`.

Currently, `onGameEnd` only logs. Update it to also end all active livestreams:

```java
@Async
@EventListener
@Transactional
public void onGameEnd(GameFinishedEvent event) {
    log.info("Game finished: {}", event.id());
    livestreamService.endLivestreamsByGame(event.id());
}
```

`endLivestreamsByGame(Long gameId)` (defined in Section 4.1.2) runs within its own transaction (the `@Async` listener has its own thread and no inherited transaction from `GameLifecycleServiceImpl`, but is annotated `@Transactional` so it opens one). The call to `livestreamService.endLivestreamsByGame` is straightforward since `LivestreamServiceImpl` is also `@Transactional`.

**Inject `LivestreamService` into `GameNotificationListener`** as a constructor dependency. Check for circular dependency: `GameNotificationListener` depends on `GameService`, `GameMetadataService`, `GameParticipantService`, `NotificationService`, `PlaygroundUserService`, and now `LivestreamService`. `LivestreamService` depends on `LivestreamRepository`, `PlaygroundUserRepository`, `GameRepository`, `PermissionService`, and `GameParticipantUserIdResolver`. No cycle.

---

## 6. New File Summary

### 6.1 New Service Files

| File | Purpose |
|---|---|
| `/src/main/java/com/wilton/playground/core/service/dto/UpdateLivestreamRequest.java` | Service DTO for update livestream |
| `/src/main/java/com/wilton/playground/core/service/GameParticipantUserIdResolver.java` | Resolves participant user IDs for Cerbos attributes |

### 6.2 New Controller DTOs

| File | Purpose |
|---|---|
| `/src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamInputGraphQLDto.java` | Input record for `updateLivestream` mutation |
| `/src/main/java/com/wilton/playground/core/controller/dto/UpdateLivestreamResponseGraphQLDto.java` | Response POJO for `updateLivestream` |
| `/src/main/java/com/wilton/playground/core/controller/dto/FinalizeGameResultsInputGraphQLDto.java` | Input record for `finalizeGameResults` |
| `/src/main/java/com/wilton/playground/core/controller/dto/FinalizeGameResultsResponseGraphQLDto.java` | Response POJO |
| `/src/main/java/com/wilton/playground/core/controller/dto/UnfinalizeGameResultsInputGraphQLDto.java` | Input record for `unfinalizeGameResults` |
| `/src/main/java/com/wilton/playground/core/controller/dto/UnfinalizeGameResultsResponseGraphQLDto.java` | Response POJO |

### 6.3 New Converters

| File | Purpose |
|---|---|
| `/src/main/java/com/wilton/playground/core/controller/converter/UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest.java` | Converter for update livestream |

### 6.4 Modified Files Summary

| File | Change |
|---|---|
| `cerbos/policies/livestream.yaml` | Import both `common_roles` and `game_roles`; restrict `start` to participants/organizer; allow `end` for `livestream_creator` or `game_organizer`; add `update` for `livestream_creator` only |
| `cerbos/policies/basketball_box_score.yaml` | Full authorization logic in Cerbos: organizer bypass, OPEN/SELF_REPORT conditions, finalization guard, self-report target check; import both `common_roles` and `game_roles` |
| `src/main/resources/graphql/livestream.graphqls` | Change `EndLivestreamInput` to use `id`; add `UpdateLivestreamInput`, `UpdateLivestreamResponse` |
| `src/main/resources/graphql/game.graphqls` | Add `FinalizeGameResultsInput/Response`, `UnfinalizeGameResultsInput/Response`, `resultsFinalized` and `statEntryMode` on `Game`, `StatEntryMode` enum |
| `src/main/resources/graphql/schema.graphqls` | Add `updateLivestream`, `finalizeGameResults`, `unfinalizeGameResults` to Mutation type |
| `src/main/resources/db/migration/V1__initial_schema.sql` | Add `stat_entry_mode` and `results_finalized` to `game` table (if not done in PR 2) |
| `core/domain/Game.java` | Add `statEntryMode`, `resultsFinalized` fields (if not done in PR 2) |
| `core/controller/dto/GameGraphQLDto.java` | Add `resultsFinalized`, `statEntryMode` fields |
| `core/controller/converter/GameToGameGraphQLDto.java` | Map new fields |
| `core/service/GameLifecycleService.java` | Add `finalizeGameResults`, `unfinalizeGameResults` method signatures |
| `core/service/impl/GameLifecycleServiceImpl.java` | Implement finalize/unfinalize |
| `core/controller/GameController.java` | Add `finalizeGameResults`, `unfinalizeGameResults` mutations |
| `core/service/LivestreamService.java` | Add `updateLivestream`, `endLivestreamsByGame`, `endLivestreamByUserAndGame` method signatures |
| `core/service/impl/LivestreamServiceImpl.java` | Major changes: enricher-based Cerbos calls with snake_case attributes, fix `endLivestream` to use ID, add `updateLivestream`, add side-effect methods |
| `core/repository/LivestreamRepository.java` | Remove old find-by-user-and-game; add `findByGame_IdAndStatus`, `findByUser_IdAndGame_IdAndStatus` |
| `core/controller/LivestreamController.java` | Add `updateLivestream` mutation; update `endLivestream` converter call |
| `core/controller/dto/EndLivestreamInputGraphQLDto.java` | Change `gameId` to `id` |
| `core/controller/converter/EndLivestreamInputGraphQLDtoToEndLivestreamRequest.java` | Change `setGameId` to `setId` |
| `core/service/dto/EndLivestreamRequest.java` | Change `gameId` to `id` |
| `core/service/impl/GameParticipantServiceImpl.java` | Add side-effect calls to end livestreams on player removal |
| `core/repository/TeamInstanceRepository.java` | Add `findUserIdsByGameId` JPQL query |
| `core/repository/IndividualParticipantRepository.java` | Add `findUserIdsByGameId` JPQL query |
| `core/repository/PlayerRepository.java` | Add `findWithUserByIdIn` and `findUserIdByPlayerId` |
| `core/listener/GameNotificationListener.java` | Add `livestreamService.endLivestreamsByGame` call in `onGameEnd` |
| `statistic/service/impl/AbstractStatisticService.java` | Add full enricher with all game-level attributes for Cerbos; inject `GameParticipantUserIdResolver`; remove Java-side finalization and self-report checks |
| `core/service/AbstractConnectionService.java` | Add overrideable `buildPermissionCheck` hook for enrichment |
| `common/core/StatEntryMode.java` | New enum: `OPEN`, `SELF_REPORT` |

---

## 7. Testing Approach

Tests go in `src/test/java/` and use `@SpringBootTest` for integration tests.

### 7.1 Livestream Authorization Tests

**Test class:** `com.wilton.playground.core.service.impl.LivestreamServiceImplAuthTest`

Test scenarios using `@SpringBootTest` with a real Cerbos container (via `@Testcontainers` or the existing Docker Compose setup):

| Scenario | Expected Result |
|---|---|
| Participant starts a livestream for their game | Allowed |
| Game organizer (not a participant) starts a livestream | Allowed |
| Unrelated user (not organizer, not participant) tries to start a livestream | `AccessDeniedException` |
| Stream owner ends their own livestream (by ID) | Allowed |
| Game organizer ends someone else's livestream (by ID) | Allowed |
| Unrelated user tries to end a livestream they don't own and aren't the organizer | `AccessDeniedException` |
| Stream owner updates their own livestream title | Allowed |
| Game organizer (not stream owner) tries to update livestream title | `AccessDeniedException` |
| Unrelated user tries to update a livestream | `AccessDeniedException` |

### 7.2 Livestream Side Effect Tests

**Test class:** `com.wilton.playground.core.service.impl.LivestreamSideEffectTest`

| Scenario | Expected Result |
|---|---|
| Player removed from team: their LIVE stream is ended | Livestream status becomes COMPLETE |
| Player removed from team: no active stream — no-op | No error |
| Player removed from individual game: their LIVE stream is ended | Livestream status becomes COMPLETE |
| Game ended via `endGame`: all LIVE streams for the game end | All livestream statuses become COMPLETE |

### 7.3 Statistics Authorization Tests

**Test class:** `com.wilton.playground.statistic.service.impl.BasketballBoxScoreServiceImplAuthTest`

These tests verify that the Cerbos policy conditions work correctly end-to-end. Since all authorization logic (finalization guard, self-report mode, target player check) is in Cerbos, there is no Java-side auth logic to test separately — the integration tests cover the full path.

| Scenario | Expected Result |
|---|---|
| Participant creates box score for any player (OPEN mode, not finalized) | Allowed |
| Organizer creates box score for any player (OPEN mode) | Allowed |
| Unrelated user creates box score | `AccessDeniedException` |
| Participant creates their own box score (SELF_REPORT mode, not finalized) | Allowed |
| Participant tries to create another player's box score (SELF_REPORT mode) | `AccessDeniedException` |
| Organizer creates any player's box score (SELF_REPORT mode) | Allowed |
| Participant creates/updates box score when game is finalized | `AccessDeniedException` |
| Organizer creates/updates box score when game is finalized | Allowed |
| Participant tries to delete a box score | `AccessDeniedException` |
| Organizer deletes a box score | Allowed |

**Enricher correctness test:** Verify that `statisticEnricher` populates all five required attributes (`game_organizer_id`, `game_participant_ids`, `results_finalized`, `stat_entry_mode`, `target_player_user_id`) with the correct values from the game and player context.

### 7.4 Participant Metadata Score Tests

**Test class:** `com.wilton.playground.core.service.impl.GameParticipantServiceImplMetadataAuthTest`

| Scenario | Expected Result |
|---|---|
| Participant updates team score (game not finalized) | Allowed |
| Organizer updates team score (game not finalized) | Allowed |
| Unrelated user updates team score | `AccessDeniedException` |
| Participant updates team score when game is finalized | `AccessDeniedException` |
| Organizer updates team score when game is finalized | Allowed |

### 7.5 Finalization Mutation Tests

**Test class:** `com.wilton.playground.core.service.impl.GameLifecycleServiceImplFinalizeTest`

| Scenario | Expected Result |
|---|---|
| Organizer finalizes game results | `game.resultsFinalized == true` |
| Non-organizer tries to finalize game results | `AccessDeniedException` |
| Organizer unfinalizes game results | `game.resultsFinalized == false` |
| Non-organizer tries to unfinalize | `AccessDeniedException` |

---

## 8. Design Note: Cerbos PlanResources for Read Operations

### 8.1 The Problem with Post-Fetch Filtering

The current `AbstractConnectionService.checkBatchPermissions` and `SecurityUtil.filterEntities` methods implement a **post-fetch filtering** pattern: they load entities from the database, then send each entity as a separate resource to `Cerbos.checkResources()` to decide which rows the user can see. This approach has two problems:

1. **Wasted I/O**: Rows the user cannot see are fetched from the database and then discarded.
2. **Pagination distortion**: The paginated connection loop (in `AbstractConnectionService`) must over-fetch and loop multiple times to fill a page if many rows are filtered out. In the worst case, a user authorized to see zero items causes the loop to hit `MAX_LOOPS` before returning empty.

Cerbos themselves recommend against running every DB row through the policy engine for list/query operations. The recommended alternative is the **PlanResources API**.

### 8.2 How PlanResources Works

Instead of asking "is this user allowed to `READ` resource X?" for each row, `PlanResources` asks: "given this principal and this action, what conditions must a resource satisfy?" Cerbos returns one of three responses:

| Response Kind | Meaning | Action |
|---|---|---|
| `KIND_ALWAYS_ALLOWED` | All resources of this type are visible | Skip filtering entirely |
| `KIND_ALWAYS_DENIED` | No resources of this type are visible | Return empty result immediately |
| `KIND_CONDITIONAL` | Visibility depends on resource attributes | Translate the AST into a database query predicate |

For `KIND_CONDITIONAL`, Cerbos returns an Abstract Syntax Tree (AST) of conditions — the same CEL expressions from the policy, but expressed as a filter tree that can be translated into SQL `WHERE` clauses (or JPA `Specification` predicates). This pushes authorization filtering into the database query itself, eliminating wasted I/O and pagination distortion.

### 8.3 Scope: Writes vs. Reads

**This distinction is critical for PR 3's design:**

- **WRITE operations** (stat create/update/delete, livestream start/end/update, finalize/unfinalize): These operate on a **single known resource instance** per mutation. The service loads the entity, builds the enricher with all context attributes, and calls `CheckResources` once. This is the correct and idiomatic Cerbos pattern. **The PR 3 approach of pushing all conditions (finalization, self-report mode) into Cerbos policies is correct for writes.**

- **READ/LIST operations** (listing livestreams, querying statistics, paginated connections): These return **collections** of resources. The current post-fetch pattern sends N entities to Cerbos per page fetch. **These should migrate to PlanResources** so that authorization predicates are applied at the database layer.

### 8.4 Migration Path for AbstractConnectionService

The `AbstractConnectionService` is the primary candidate for PlanResources migration. The current flow:

```
1. Fetch page from DB  →  2. checkBatchPermissions (N Cerbos calls)  →  3. Filter  →  4. Loop if page incomplete
```

The target flow with PlanResources:

```
1. PlanResources(principal, action, resource_type)  →  2. Translate AST to JPA Specification  →  3. Fetch page from DB with spec applied  →  done
```

**Implementation sketch (future PR):**

```java
// In AbstractConnectionService or a new PlanResourcesQueryService:
public <T> Specification<T> buildAuthorizationSpec(
        PermissionPrincipal principal,
        String resourceName,
        PlaygroundResourceAction action) {

    PlanResourcesResponse plan = cerbosClient.plan(
            Principal.newInstance(principal.getId(), principal.getRoles()),
            Resource.newInstance(resourceName),
            action.name().toLowerCase());

    return switch (plan.getRequestResult().getFilter().getKind()) {
        case KIND_ALWAYS_ALLOWED -> Specification.where(null); // no filter
        case KIND_ALWAYS_DENIED -> (root, query, cb) -> cb.disjunction(); // always false
        case KIND_CONDITIONAL -> translateAstToSpec(plan.getRequestResult().getFilter().getCondition());
    };
}
```

The AST-to-Specification translator would map Cerbos attribute references (e.g., `request.resource.attr.game_organizer_id`) to JPA entity paths (e.g., `root.get("game").get("createdBy")`). This requires a mapping registry from Cerbos attribute names to JPA paths, which is resource-type-specific.

### 8.5 What This Means for PR 3

1. **No changes to WRITE paths in this PR.** The `CheckResources` approach for stat saves, livestream mutations, and finalization is correct. All conditions belong in Cerbos policies.

2. **The `checkBatchPermissions` override in `AbstractStatisticService` (Section 4.5.3) is an interim measure.** It correctly enriches each entity with game-level attributes for batch `CheckResources` calls. When PlanResources is adopted, this override will be replaced by a `Specification` that applies the same conditions at the query layer.

3. **`SecurityUtil.filterEntities` calls for reads are also interim.** Any `filterEntities` usage in livestream or statistics read paths should be noted as a PlanResources migration candidate.

4. **The `GameParticipantUserIdResolver` (Section 4.4) remains useful.** Even with PlanResources, write operations still need to resolve participant user IDs for the enricher. The resolver may also be needed to translate PlanResources AST conditions that reference `game_participant_ids` into subquery joins.

### 8.6 PlanResources is Out of Scope for PR 3

PlanResources migration is a cross-cutting infrastructure change that affects `AbstractConnectionService`, `SecurityUtil.filterEntities`, `PermissionService`, and potentially every paginated query in the application. It should be its own dedicated PR (after the authorization foundation PRs 1-5 are merged) because:

- It requires building an AST-to-JPA-Specification translator, which is non-trivial
- It changes the fundamental read authorization pattern across all modules
- It can be adopted incrementally — start with the simplest resource types (e.g., livestream reads) and expand

PR 3's write-path changes are correct and do not conflict with a future PlanResources adoption. The enricher pattern established in PR 1 provides the attribute vocabulary that PlanResources will also use — the same attribute names (`game_organizer_id`, `game_participant_ids`, `results_finalized`, `stat_entry_mode`, `target_player_user_id`) appear in both the Cerbos policies (evaluated by PlanResources) and the enrichers (used by CheckResources for writes).

---

## 9. Open Questions and Decisions Made

1. **Self-report mode and participant metadata scores:** Decided that self-report mode applies only to box scores (detailed per-player stats), not to team/individual score totals. "Self-report your own points/rebounds" does not extend to "self-report your team's total score." Participant metadata updates always use the open-mode rule: organizer or any participant can update.

2. **`EndLivestreamInput` breaking change:** The change from `gameId` to `id` is a breaking change on the GraphQL schema. Per CLAUDE.md: "Currently nothing is consuming this API so its design can change dynamically. Do not worry about breaking changes. Always aim for the most correct GraphQL design." The `id`-based approach is correct because multiple streams can exist per game (one per user), and the organizer needs to target a specific stream.

3. **Finalization action vs. UPDATE action in Cerbos:** Finalize/unfinalize reuses the `UPDATE` action on the `game` resource. This is acceptable because only the organizer (game owner) can update a game. No new Cerbos action or policy rule is required.

4. **Side effects run in separate transaction:** The `GameNotificationListener` is `@Async` and `@Transactional`, so it starts a new transaction. `endLivestreamsByGame` runs within this transaction. If it fails, the game status transition is already committed (the transaction is separate from the `endGame` transaction). This is acceptable — a failed side effect should be logged and retried, not rolled back. The game ending is the source of truth; stream cleanup is best-effort.

5. **All authorization logic in Cerbos:** Finalization and self-report mode checks are expressed entirely as Cerbos policy conditions, not as Java-side guards in `AbstractStatisticService`. This keeps Cerbos as the single source of truth for "who can do what" and prevents authorization logic from leaking into Java code. The Java service layer is responsible only for gathering and passing the correct context attributes to Cerbos via the enricher.

6. **`GameParticipantUserIdResolver` scope:** This is a `@Service` (singleton). The queries it runs are read-only and fast. If performance becomes a concern, a request-scoped cache using a thread-local or Spring's request scope can be added. For now, no caching.

7. **`owner` derived role removed:** PR 1 renamed the `owner` derived role to semantically clear names (`livestream_creator`, `message_author`, etc.). All references to `owner` as an attribute name or derived role in this PR use `livestream_creator_id` / `livestream_creator` instead. The attribute key `livestream_creator_id` is populated from `livestream.getCreatedBy()` via `ResourceAttributeEnrichers.livestreamCreator()`.
