# Implementation Plan: PR 2 — Game & Participation Authorization

## Overview

PR 2 builds on the foundation established in PR 1. It tightens Cerbos authorization policies for games, team instances, and individual participants, adds three new fields to the `Game` entity (`visibility`, `resultsFinalized`, `statEntryMode`), and introduces authorization checks for individual participant operations that currently have none.

All changes are confined to the `core` Spring Modulith module plus the shared `cerbos/policies/` directory.

---

## 1. Database Changes

### 1.1 Modify V1__initial_schema.sql

Per the CLAUDE.md convention, breaking changes go directly into the V1 migration. Add three columns to the `game` table.

**File:** `src/main/resources/db/migration/V1__initial_schema.sql`

Locate the `CREATE TABLE game` block and add three columns:

```sql
CREATE TABLE game
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_seq'),
    sport_type         TEXT        NOT NULL,
    game_status        TEXT        NOT NULL,
    start_date         TIMESTAMPTZ NOT NULL,
    end_date           TIMESTAMPTZ,
    location_id        BIGINT,
    visibility         TEXT        NOT NULL DEFAULT 'PUBLIC',
    results_finalized  BOOLEAN     NOT NULL DEFAULT FALSE,
    stat_entry_mode    TEXT        NOT NULL DEFAULT 'OPEN',
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_game_location FOREIGN KEY (location_id) REFERENCES location (id)
);
```

**Rationale for column design:**
- `visibility TEXT NOT NULL DEFAULT 'PUBLIC'` — stored as a string enum (matching the pattern used by `sport_type`, `game_status`). Values: `PUBLIC`, `PRIVATE`.
- `results_finalized BOOLEAN NOT NULL DEFAULT FALSE` — a simple boolean flag. PR 3 will add the mutation to flip it; this PR only adds the column and entity field.
- `stat_entry_mode TEXT NOT NULL DEFAULT 'OPEN'` — stored as a string enum. Values: `OPEN`, `SELF_REPORT`. PR 3 will enforce this in stat-entry logic; this PR only adds the column and entity field.

No new sequences or indexes are needed. The existing `game_status_start_date_idx`, `game_sport_start_date_idx`, and `created_by_idx` indexes are unaffected.

---

## 2. Entity and Enum Changes

### 2.1 New enum: GameVisibility

**File (new):** `src/main/java/com/wilton/playground/common/core/GameVisibility.java`

Place it in `common/core` alongside the existing `GameStatus.java` and `SportType.java` enums.

```java
package com.wilton.playground.common.core;

public enum GameVisibility {
    PUBLIC,
    PRIVATE
}
```

### 2.2 New enum: StatEntryMode

**File (new):** `src/main/java/com/wilton/playground/common/core/StatEntryMode.java`

```java
package com.wilton.playground.common.core;

public enum StatEntryMode {
    OPEN,
    SELF_REPORT
}
```

### 2.3 Update Game entity

**File:** `src/main/java/com/wilton/playground/core/domain/Game.java`

Add three new fields with JPA annotations, following the exact conventions already used for `gameStatus` and `sportType`:

```java
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.StatEntryMode;

// Inside the Game class body:

@NotNull
@Column(name = "visibility")
@Enumerated(value = EnumType.STRING)
private GameVisibility visibility = GameVisibility.PUBLIC;

@NotNull
@Column(name = "results_finalized")
private boolean resultsFinalized = false;

@NotNull
@Column(name = "stat_entry_mode")
@Enumerated(value = EnumType.STRING)
private StatEntryMode statEntryMode = StatEntryMode.OPEN;
```

Add the corresponding getters and setters following the existing pattern:

```java
public GameVisibility getVisibility() {
    return visibility;
}

public void setVisibility(GameVisibility visibility) {
    this.visibility = visibility;
}

public boolean isResultsFinalized() {
    return resultsFinalized;
}

public void setResultsFinalized(boolean resultsFinalized) {
    this.resultsFinalized = resultsFinalized;
}

public StatEntryMode getStatEntryMode() {
    return statEntryMode;
}

public void setStatEntryMode(StatEntryMode statEntryMode) {
    this.statEntryMode = statEntryMode;
}
```

---

## 3. Cerbos Policy Changes

### 3.1 Update game.yaml — restrict mutating actions to organizer only

**File:** `cerbos/policies/game.yaml`

Current state: `update`, `start`, `end` are allowed for all `user` role. `delete` is not explicitly allowed for `user` (falls through to the owner wildcard), but the pattern is inconsistent. This PR makes the intent explicit.

**New policy:**

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - game_roles
  resource: "game"
  rules:
    - actions:
        - create
        - read
      effect: EFFECT_ALLOW
      roles:
        - user

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous

    - actions:
        - update
        - start
        - end
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Key change:** `update`, `start`, `end`, and `delete` are now restricted to the `game_organizer` derived role (defined in PR 1's `derived_roles_game.yaml`). The `game_organizer` derived role matches when `request.resource.attr.game_organizer_id == request.principal.id`.

**Note on the `game_organizer` derived role:** PR 1 defines this derived role in `derived_roles_game.yaml` (name: `game_roles`). This PR imports `game_roles` to access it. The `game_organizer` check previously relied on the `owner` derived role which mapped to `createdBy`. Now the service must explicitly pass `game_organizer_id` via the enricher. For the Game entity, this is `game.getCreatedBy()` — the same value, but explicitly declared.

The `read` action remains open to both `user` and `anonymous` because per the proposal, all games (public and private) are viewable by anyone with the link — visibility controls joining, not viewing.

### 3.2 Update team_instance.yaml — introduce fine-grained actions

**File:** `cerbos/policies/team_instance.yaml`

Current state: `create`, `read`, `update` are open to all `user`. `delete` goes to the owner wildcard. This is too permissive — the current `owner` derived role checks `createdBy` on the TeamInstance itself, which is not the right concept. The game organizer must be checked, not the team instance creator.

**New policy:**

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - game_roles
  resource: "team-instance"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - user
        - anonymous

    - actions:
        - create
        - update
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - add_player
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - add_player
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.game_visibility == "PUBLIC"

    - actions:
        - remove_player
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - remove_player
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.principal.id in request.resource.attr.team_member_ids

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Resource attributes required:**
- `game_organizer_id` (string): the `createdBy` of the parent game. Used by the `game_organizer` derived role.
- `game_visibility` (string): `"PUBLIC"` or `"PRIVATE"`. Used by the `add_player` self-join rule.
- `team_member_ids` (list of strings): the user IDs of all players currently on this team. Used by the `remove_player` self-leave rule.

**Note on `game_organizer` derived role for team-instance:** The `game_organizer` derived role is defined in PR 1's `derived_roles_game.yaml` (name: `game_roles`) and matches when `request.resource.attr.game_organizer_id == request.principal.id`. This PR imports `game_roles` to access it. The resource attribute key is `game_organizer_id` to make the intent explicit.

### 3.3 New policy file: individual_participant.yaml

**File (new):** `cerbos/policies/individual_participant.yaml`

Currently there are zero authorization checks on individual participant operations. This new policy covers `create` (add to game) and `delete` (remove from game).

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - game_roles
  resource: "individual-participant"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - user
        - anonymous

    - actions:
        - create
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - create
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.game_visibility == "PUBLIC"

    - actions:
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_organizer

    - actions:
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.participant_user_id == request.principal.id

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Resource attributes required:**
- `game_organizer_id` (string): the `createdBy` of the parent game. Used by the `game_organizer` derived role.
- `game_visibility` (string): `"PUBLIC"` or `"PRIVATE"`. Used by the `create` self-join rule.
- `participant_user_id` (string): the user ID of the player being added or removed. This is a scalar string, not a list. Used by the `delete` self-leave rule.

**Note on `create` resource:** For the `create` action on an individual-participant, there is no pre-existing entity to attach attributes to — it is a new resource being created. The Cerbos `create` check uses a resource with no `id` but carries `game_organizer_id` and `game_visibility` as attributes via the `individualParticipantEnricher`. This matches exactly how the `team-instance` `create` check works (see `canUserPerformActionStrict` with `entity = null` in `GameParticipantServiceImpl`). The service layer builds the resource with the game's attributes before calling Cerbos.

---

## 4. Service Layer Changes

### 4.1 PlaygroundResourceAction enum — add new actions

**File:** `src/main/java/com/wilton/playground/common/security/service/dto/PlaygroundResourceAction.java`

Add two new action values for the team instance player roster operations:

```java
public enum PlaygroundResourceAction {
    READ,
    CREATE,
    UPDATE,
    DELETE,
    START,
    END,
    ADD,
    REMOVE,
    CONFIRM,
    ADD_PLAYER,
    REMOVE_PLAYER;

    public static PlaygroundResourceAction fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundResourceAction.class, enumName);
    }
}
```

`ADD_PLAYER` maps to the Cerbos action string `"add_player"` and `REMOVE_PLAYER` maps to `"remove_player"`. The `getResourceActionsAsStrings()` method on `PermissionActionsOnResource` already lowercases all action names, so `ADD_PLAYER.toString().toLowerCase()` produces `"add_player"` — matching the Cerbos policy action name.

### 4.2 SecurityUtil — no changes in PR 2

`SecurityUtil.java` is **not modified** in PR 2. PR 1 already added the `ResourceAttributeEnricher` functional interface, the `ResourceAttributeEnrichers` factory class, and the overloaded `canUserPerformActionStrict(..., ResourceAttributeEnricher enricher)` and `buildPermissionActionsOnResource(..., ResourceAttributeEnricher enricher)` methods. PR 2 uses those PR 1 additions directly.

No raw `Map<String, PermissionAttribute>` overloads are added to `SecurityUtil`. The `ResourceAttributeEnricher` pattern from PR 1 replaces any need for such overloads — enrichers encapsulate the attribute-building logic cleanly and are the single source of truth for resource attributes.

### 4.3 GameServiceImpl — pass visibility to create/update and explicit game_organizer_id

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`

**createGame method:** After setting `gameToSave.setSportType(...)`, set the visibility and statEntryMode from the request:

```java
gameToSave.setVisibility(request.getVisibility());      // defaults to PUBLIC if not provided
gameToSave.setStatEntryMode(request.getStatEntryMode()); // defaults to OPEN if not provided
// resultsFinalized defaults to false via entity field default — no explicit set needed
```

**updateGame method:** After the existing `callIfNotOmitted` blocks, add:

```java
callIfNotOmitted(request.getVisibility(), game::setVisibility);
callIfNotOmitted(request.getStatEntryMode(), game::setStatEntryMode);
```

**Authorization calls — explicit `game_organizer_id` via enricher:** The `owner` derived role no longer exists in the Cerbos policies. `GameServiceImpl.updateGame`, `deleteGame`, `startGame` (in `GameLifecycleServiceImpl`), and `endGame` must now pass `game_organizer_id` explicitly via an enricher. Use the `ResourceAttributeEnrichers.gameOrganizer(...)` factory method provided by PR 1:

```java
canUserPerformActionStrict(
        permissionService, principal, GAME_RESOURCE_NAME, game, PlaygroundResourceAction.UPDATE,
        ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy()));
```

Apply the same enricher call pattern to `deleteGame`, `startGame`, and `endGame`. The value passed is `game.getCreatedBy()` — semantically identical to the old `owner` attribute, but now explicitly named `game_organizer_id` as the enricher declares.

### 4.4 GameParticipantServiceImpl — game context attributes for team-instance checks

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`

This is the most significant change. Every authorization check that touches `team-instance` or `individual-participant` resources must now supply the `game_organizer_id` and `game_visibility` attributes (and for remove_player, `team_member_ids`). All attribute-building uses the `ResourceAttributeEnricher` functional interface from PR 1.

**Helper method — team-instance enricher:**

Add a private helper method that returns a `ResourceAttributeEnricher` for a team-instance resource given its parent game:

```java
private ResourceAttributeEnricher teamInstanceEnricher(Game game, TeamInstance teamInstance) {
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
        attrs.put("game_visibility", PermissionAttribute.stringValue(game.getVisibility().name()));
        if (teamInstance != null) {
            List<PermissionAttribute> memberUserIds = teamInstance.getPlayers().stream()
                    .filter(p -> p.getPlaygroundUser() != null)
                    .map(p -> PermissionAttribute.stringValue(p.getPlaygroundUser().getId()))
                    .toList();
            attrs.put("team_member_ids", PermissionAttribute.listValue(memberUserIds));
        }
        return attrs;
    };
}
```

Note: `TeamInstance.getPlayers()` returns `Set<Player>`. The `Player` entity has `getPlaygroundUser()` which returns the `PlaygroundUser` entity with the Keycloak user ID string. The service must ensure players are loaded with their `playgroundUser` association. Since `createTeamInstance` calls `playerRepository.getReferenceById()`, this does not eagerly load the user. The `lockTeamInstanceForPlayerUpdate` method calls `teamInstanceRepository.findWithLockById()`, which does not load the players collection either. For the `add_player` and `remove_player` actions, we need the player list — the `TeamInstanceRepository` already has `findAllByIdIn` with `@EntityGraph(attributePaths = "players")`. To get the user IDs, we need an additional join. See section 4.4.1 for the repository query addition.

**Helper method — individual-participant enricher:**

```java
private ResourceAttributeEnricher individualParticipantEnricher(Game game, Player participantPlayer) {
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
        attrs.put("game_visibility", PermissionAttribute.stringValue(game.getVisibility().name()));
        if (participantPlayer != null && participantPlayer.getPlaygroundUser() != null) {
            attrs.put("participant_user_id",
                    PermissionAttribute.stringValue(participantPlayer.getPlaygroundUser().getId()));
        }
        return attrs;
    };
}
```

**createIndividualParticipant — add authorization check:**

Currently this method has NO authorization check. Add one after the sport type validation:

```java
@Override
@Transactional
public IndividualParticipant createIndividualParticipant(
        CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
    Game game = gameRepository
            .findById(request.getGameId())
            .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));
    SportType.SportSubtype subtype = gameMetadataService.getSubtype(game);
    if (ParticipationType.INDIVIDUAL != subtype.getParticipationType()) {
        throw new IllegalArgumentException(
                "Sport " + game.getSportType() + " " + subtype + " does not support individual participants");
    }

    // NEW: fetch the player being added to get their user ID for the policy check
    Player player = playerRepository.findById(request.getPlayerId())
            .orElseThrow(() -> new ResourceNotFoundException("player", "id", request.getPlayerId()));

    // NEW: authorization check — organizer always, self-join on public game
    canUserPerformActionStrict(
            permissionService,
            principal,
            INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
            null,   // no existing entity for create
            PlaygroundResourceAction.CREATE,
            individualParticipantEnricher(game, player));

    IndividualParticipant individualParticipant = new IndividualParticipant();
    individualParticipant.setPlayer(player); // use the already-loaded player
    individualParticipant.setGame(game);

    IndividualParticipant saved = individualParticipantRepository.save(individualParticipant);
    participantMetadataService.createIndividualMetadata(saved);
    return saved;
}
```

Note: This changes `playerRepository.getReferenceById()` to `playerRepository.findById()` because we need the actual player entity with its associations loaded, not just a proxy.

**deleteIndividualParticipant — add authorization check:**

Currently has NO authorization check:

```java
@Override
@Transactional
public Optional<IndividualParticipant> deleteIndividualParticipant(
        Long gameId, Long playerId, PlaygroundPrincipal principal) {
    Optional<IndividualParticipant> participantOptional =
            individualParticipantRepository.findByGame_IdAndPlayer_Id(gameId, playerId);
    if (participantOptional.isEmpty()) {
        return participantOptional;
    }
    IndividualParticipant participant = participantOptional.get();
    Game game = participant.getGame(); // lazy-loaded, fine within transaction

    // NEW: load player with user for the policy check
    Player player = participant.getPlayer(); // lazy-loaded
    // Ensure playgroundUser is accessible — see repository note below

    // NEW: authorization check — organizer always, self-leave always
    canUserPerformActionStrict(
            permissionService,
            principal,
            INDIVIDUAL_PARTICIPANT_RESOURCE_NAME,
            participant,
            PlaygroundResourceAction.DELETE,
            individualParticipantEnricher(game, player));

    individualParticipantRepository.delete(participant);
    return participantOptional;
}
```

**createTeamInstance (single) — update auth check:**

The current check passes `null` as the entity, which means no attributes are set. Update to pass the game attributes:

```java
@Override
@Transactional
public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
    // Fetch the game first so we can get its organizer and visibility
    Game game = gameRepository
            .findById(request.getGameId())
            .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, null,
            PlaygroundResourceAction.CREATE, teamInstanceEnricher(game, null));

    TeamInstance teamInstanceToSave = createTeamInstanceFromRequest(request, game);
    TeamInstance saved = teamInstanceRepository.save(teamInstanceToSave);
    participantMetadataService.createTeamMetadata(saved);
    return saved;
}
```

Note: The private `createTeamInstance(CreateTeamInstanceRequest)` helper currently both fetches the game AND creates the entity. Rename it to `createTeamInstanceFromRequest(request, game)` to accept the already-fetched game and avoid a redundant DB call. The game is now loaded once in the public method.

**createTeamInstances (bulk) — update auth check:**

```java
@Override
@Transactional
public List<TeamInstance> createTeamInstances(
        List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
    if (requests.isEmpty()) {
        return List.of();
    }
    // All requests in a bulk add must be for the same game — validated by the schema @oneOf on input
    Long gameId = requests.getFirst().getGameId();
    Game game = gameRepository
            .findById(gameId)
            .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, null,
            PlaygroundResourceAction.CREATE, teamInstanceEnricher(game, null));

    List<TeamInstance> teamInstancesToSave =
            requests.stream().map(r -> createTeamInstanceFromRequest(r, game)).toList();
    List<TeamInstance> savedTeamInstances = teamInstanceRepository.saveAll(teamInstancesToSave);
    savedTeamInstances.forEach(participantMetadataService::createTeamMetadata);
    return savedTeamInstances;
}
```

**updateTeamInstance (single) — update auth check:**

The existing check uses the `TeamInstance` entity, but that entity has `createdBy` set to whoever called `addGameParticipant`, not the game organizer. The existing `owner` derived role in Cerbos would therefore be checking the wrong person. Replace the attribute building:

```java
@Override
@Transactional
public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
    TeamInstance teamInstance = getTeamInstanceStrict(request.getId());
    Game game = teamInstance.getGame(); // lazy load is fine inside @Transactional

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, teamInstance,
            PlaygroundResourceAction.UPDATE, teamInstanceEnricher(game, null));

    updateTeamInstanceFields(request, teamInstance);
    callIfNotOmitted(request.getMetadata(), metadataInput -> {
        participantMetadataService.updateTeamMetadata(
                teamInstance.getId(), teamInstance.getGame().getSportType(), metadataInput);
    });
    return teamInstanceRepository.save(teamInstance);
}
```

Rename the private `updateTeamInstance(request, teamInstance)` helper to `updateTeamInstanceFields` to avoid naming conflicts.

**updateTeamInstances (bulk) — update auth check:**

The `filterEntities` call uses the old attribute pattern. Replace it with a per-entity permission check using enrichers and a fail-all policy: if any single item is unauthorized, reject the entire batch.

```java
@Override
@Transactional
public List<TeamInstance> updateTeamInstances(
        List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
    Set<Long> ids = requests.stream().map(UpdateTeamInstanceRequest::getId).collect(Collectors.toSet());
    List<TeamInstance> teamInstances = teamInstanceRepository.findAllById(ids);

    // Build per-entity permission checks with game organizer attributes
    List<PermissionActionsOnResource> checks = teamInstances.stream()
            .map(ti -> {
                Game game = ti.getGame();
                return SecurityUtil.buildPermissionActionsOnResource(
                        TEAM_INSTANCE_RESOURCE_NAME, ti, PlaygroundResourceAction.UPDATE,
                        teamInstanceEnricher(game, null));
            })
            .toList();

    PermissionPrincipal permPrincipal =
            SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);
    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> results =
            permissionService.hasPermission(permPrincipal, checks);

    // Fail-all: if ANY entity is unauthorized, reject the entire batch
    boolean anyDenied = results.values().stream()
            .anyMatch(actionMap -> !Boolean.TRUE.equals(actionMap.get(PlaygroundResourceAction.UPDATE)));
    if (anyDenied) {
        throw new AccessDeniedException(
                "User cannot update all requested team instances. Batch operations require authorization for every item.");
    }

    Map<Long, TeamInstance> teamInstanceMap =
            teamInstances.stream().collect(Collectors.toMap(TeamInstance::getId, Function.identity()));

    for (UpdateTeamInstanceRequest request : requests) {
        TeamInstance teamInstance = teamInstanceMap.get(request.getId());
        if (teamInstance != null) {
            updateTeamInstanceFields(request, teamInstance);
            callIfNotOmitted(request.getMetadata(), metadataInput -> {
                participantMetadataService.updateTeamMetadata(
                        teamInstance.getId(), teamInstance.getGame().getSportType(), metadataInput);
            });
        }
    }

    return teamInstanceRepository.saveAll(teamInstanceMap.values());
}
```

**deleteTeamInstance (single) — update auth check:**

```java
@Override
@Transactional
public Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal) {
    Optional<TeamInstance> teamInstanceOptional = getTeamInstance(id);
    if (teamInstanceOptional.isEmpty()) {
        return teamInstanceOptional;
    }
    TeamInstance teamInstance = teamInstanceOptional.get();
    Game game = teamInstance.getGame();

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, teamInstance,
            PlaygroundResourceAction.DELETE, teamInstanceEnricher(game, null));
    teamInstanceRepository.deleteById(id);
    return teamInstanceOptional;
}
```

**deleteTeamInstances (bulk) — update auth check:**

Mirror the `updateTeamInstances` batch permission approach: use `SecurityUtil.buildPermissionActionsOnResource` with `teamInstanceEnricher`, collect all results, and apply the fail-all check before proceeding. If any team instance is unauthorized, throw `AccessDeniedException` for the entire batch.

**lockTeamInstanceForPlayerUpdate — update to use add_player / remove_player actions:**

Currently this private helper performs an `UPDATE` check. Split this into two separate helpers, or parameterize by action, since `add_player` and `remove_player` are now distinct Cerbos actions:

```java
private TeamInstance lockTeamInstanceForAddPlayer(Long teamInstanceId, PlaygroundPrincipal principal) {
    TeamInstance teamInstance = teamInstanceRepository
            .findWithLockById(teamInstanceId)
            .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
    Game game = teamInstance.getGame();

    // Load players with their user associations for the team_member_ids attribute
    TeamInstance teamInstanceWithPlayers = teamInstanceRepository
            .findWithPlayersAndUsersByIdIn(Set.of(teamInstanceId))
            .stream().findFirst()
            .orElse(teamInstance);

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, teamInstance,
            PlaygroundResourceAction.ADD_PLAYER, teamInstanceEnricher(game, teamInstanceWithPlayers));
    return teamInstance;
}

private TeamInstance lockTeamInstanceForRemovePlayer(Long teamInstanceId, PlaygroundPrincipal principal) {
    TeamInstance teamInstance = teamInstanceRepository
            .findWithLockById(teamInstanceId)
            .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId));
    Game game = teamInstance.getGame();

    // Load players with their user associations for the team_member_ids attribute
    TeamInstance teamInstanceWithPlayers = teamInstanceRepository
            .findWithPlayersAndUsersByIdIn(Set.of(teamInstanceId))
            .stream().findFirst()
            .orElse(teamInstance);

    canUserPerformActionStrict(
            permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, teamInstance,
            PlaygroundResourceAction.REMOVE_PLAYER, teamInstanceEnricher(game, teamInstanceWithPlayers));
    return teamInstance;
}
```

Update `addPlayerToTeamInstance`, `addPlayersToTeamInstance`, `removePlayerFromTeamInstance`, and `removePlayersFromTeamInstance` to call the appropriate lock method.

### 4.4.1 TeamInstanceRepository — add eager-load query for players with users

**File:** `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java`

The existing `findAllByIdIn(Set<Long> ids)` loads players but does not eagerly load `player.playgroundUser`. Add a new query that joins through to the user:

```java
@EntityGraph(attributePaths = {"players", "players.playgroundUser"})
@Query("SELECT ti FROM TeamInstance ti WHERE ti.id IN :ids")
List<TeamInstance> findWithPlayersAndUsersByIdIn(@Param("ids") Set<Long> ids);
```

This is used by the `lockTeamInstanceForAddPlayer` and `lockTeamInstanceForRemovePlayer` helpers to get the user IDs of current team members.

### 4.4.2 IndividualParticipantRepository — add eager-load query

**File:** `src/main/java/com/wilton/playground/core/repository/IndividualParticipantRepository.java`

The `findByGame_IdAndPlayer_Id` method returns a lazy proxy for `player` and `player.playgroundUser`. For the delete authorization check, we need the player's user ID. Add:

```java
@EntityGraph(attributePaths = {"player", "player.playgroundUser", "game"})
@Query("SELECT ip FROM IndividualParticipant ip WHERE ip.game.id = :gameId AND ip.player.id = :playerId")
Optional<IndividualParticipant> findWithPlayerAndGameByGame_IdAndPlayer_Id(
        @Param("gameId") Long gameId, @Param("playerId") Long playerId);
```

Use this in `deleteIndividualParticipant` instead of the plain `findByGame_IdAndPlayer_Id`.

Similarly, the `PlayerRepository` needs to support loading a player with its `playgroundUser`:

**File:** `src/main/java/com/wilton/playground/core/repository/PlayerRepository.java`

```java
@EntityGraph(attributePaths = "playgroundUser")
Optional<Player> findWithUserById(Long id);
```

Use this in `createIndividualParticipant` when fetching the player for the auth attribute.

---

## 5. GraphQL Schema Changes

**File:** `src/main/resources/graphql/game.graphqls`

### 5.1 New enums

Add two new GraphQL enums. Place them near the top of the file with the other enums (`GameStatus`, `SportType`, etc.):

```graphql
"""
Whether a game is open for self-joining or invite-only.
"""
enum GameVisibility {
  PUBLIC
  PRIVATE
}

"""
Who can enter statistics for a game.
"""
enum StatEntryMode {
  OPEN
  SELF_REPORT
}
```

### 5.2 Update the Game type

Add the three new fields to the `Game` type:

```graphql
type Game implements Node & HasLocation {
  id: ID!
  startDate: DateTime!
  endDate: DateTime
  sportType: SportType!
  gameStatus: GameStatus!
  metadata: GameMetadata!
  location: Location
  """
  Whether this game is open for anyone with a player profile to join, or invite-only.
  """
  visibility: GameVisibility!
  """
  Whether the game organizer has locked scores and statistics from further edits by participants.
  """
  resultsFinalized: Boolean!
  """
  Who can enter statistics for this game.
  """
  statEntryMode: StatEntryMode!
  """
  Participants in a game. Relay / Connection pagination. Will either be teams or individuals
  """
  participants(
    first: Int
    after: String
    last: Int
    before: String
  ): GameParticipantConnection!
  livestreams(
    first: Int
    after: String
    last: Int
    before: String
  ): LivestreamConnection!
  """
  Media (photos, videos) attached to this game.
  """
  media(
    first: Int
    after: String
    last: Int
    before: String
  ): ResourceConnection!
  """
  The current user's friends who are players in this game.
  ...
  """
  viewerFriendPlayers: ViewerFriendPlayers!
}
```

### 5.3 Update CreateBasketballGameInput, CreateFootballGameInput, CreateTennisGameInput

Add optional `visibility` and `statEntryMode` fields to each sport-specific create input. These are optional with server-side defaults of `PUBLIC` and `OPEN` respectively:

```graphql
input CreateBasketballGameInput {
  startDate: DateTime!
  location: LocationInput
  metadata: CreateBasketballGameMetadataInput!
  """
  Defaults to PUBLIC if not provided.
  """
  visibility: GameVisibility
  """
  Defaults to OPEN if not provided.
  """
  statEntryMode: StatEntryMode
}

input CreateFootballGameInput {
  startDate: DateTime!
  location: LocationInput
  metadata: CreateFootballGameMetadataInput!
  visibility: GameVisibility
  statEntryMode: StatEntryMode
}

input CreateTennisGameInput {
  startDate: DateTime!
  location: LocationInput
  metadata: CreateTennisGameMetadataInput!
  visibility: GameVisibility
  statEntryMode: StatEntryMode
}
```

### 5.4 Update UpdateGameInput

Add optional `visibility` and `statEntryMode` fields. `resultsFinalized` is intentionally omitted here — it is a separate organizer action (finalize/unfinalize game results) that will be added in PR 3.

```graphql
input UpdateGameInput {
  id: ID!
  startDate: DateTime
  location: LocationInput
  """
  Sport-specific game configuration. Must match the game's sport type.
  If null will not be updated.
  """
  metadata: GameMetadataInput
  """
  If null will not be updated.
  """
  visibility: GameVisibility
  """
  If null will not be updated.
  """
  statEntryMode: StatEntryMode
}
```

---

## 6. Controller and DTO / Converter Changes

### 6.1 GraphQL DTO records — update sport-specific create input records

**Files:**
- `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateBasketballGameInputGraphQLDto.java`
- `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateFootballGameInputGraphQLDto.java`
- `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateTennisGameInputGraphQLDto.java`

Each is currently a record. Add two nullable fields for the new inputs. Since these are records with positional components, follow the existing pattern and add the new fields at the end of each record:

```java
// CreateBasketballGameInputGraphQLDto.java
public record CreateBasketballGameInputGraphQLDto(
        @NotNull Instant startDate,
        @NotNull CreateBasketballGameMetadataInputGraphQLDto metadata,
        LocationInputGraphQLDto location,
        GameVisibilityGraphQLDto visibility,       // nullable — defaults to PUBLIC on server
        StatEntryModeGraphQLDto statEntryMode) {}  // nullable — defaults to OPEN on server
```

The GraphQL enum values will be deserialized into Java enums. The simplest approach is to use the `GameVisibility` and `StatEntryMode` Java enums directly in the records (they live in `common/core`), since Spring GraphQL's default enum coercion handles this automatically.

```java
public record CreateBasketballGameInputGraphQLDto(
        @NotNull Instant startDate,
        @NotNull CreateBasketballGameMetadataInputGraphQLDto metadata,
        LocationInputGraphQLDto location,
        GameVisibility visibility,
        StatEntryMode statEntryMode) {}
```

Same change for `CreateFootballGameInputGraphQLDto` and `CreateTennisGameInputGraphQLDto`.

### 6.2 UpdateGameInputGraphQLDto record

**File:** `src/main/java/com/wilton/playground/core/controller/dto/UpdateGameInputGraphQLDto.java`

Add two new `ArgumentValue` fields following the existing pattern. `ArgumentValue` is used for update inputs to distinguish "not provided" from "set to null":

```java
public record UpdateGameInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<Instant> startDate,
        ArgumentValue<LocationInputGraphQLDto> location,
        ArgumentValue<GameMetadataInputGraphQLDto> metadata,
        ArgumentValue<GameVisibility> visibility,
        ArgumentValue<StatEntryMode> statEntryMode) {}
```

### 6.3 Service request DTOs

**CreateGameRequest** — `src/main/java/com/wilton/playground/core/service/dto/CreateGameRequest.java`

Add two new fields:

```java
private GameVisibility visibility = GameVisibility.PUBLIC;
private StatEntryMode statEntryMode = StatEntryMode.OPEN;
```

Add getters and setters following the existing pattern.

**UpdateGameRequest** — `src/main/java/com/wilton/playground/core/service/dto/UpdateGameRequest.java`

Add two new `ArgumentValue` fields:

```java
private ArgumentValue<GameVisibility> visibility = ArgumentValue.omitted();
private ArgumentValue<StatEntryMode> statEntryMode = ArgumentValue.omitted();
```

Add getters and setters.

### 6.4 Converters

**CreateGameInputGraphQLDtoToCreateGameRequest**

**File:** `src/main/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequest.java`

In each sport branch, after setting the metadata, also set `visibility` and `statEntryMode` from the input, using `Objects.requireNonNullElse` to apply the default:

```java
if (source.basketball() != null) {
    destination.setSportType(SportType.BASKETBALL);
    destination.setStartDate(source.basketball().startDate());
    destination.setMetadata(new BasketballGameMetadataRequest(...));
    if (source.basketball().location() != null) { ... }
    destination.setVisibility(
            Objects.requireNonNullElse(source.basketball().visibility(), GameVisibility.PUBLIC));
    destination.setStatEntryMode(
            Objects.requireNonNullElse(source.basketball().statEntryMode(), StatEntryMode.OPEN));
}
// Same for football and tennis branches
```

**UpdateGameInputGraphQLDtoToUpdateGameRequest** (may need to be created if not present)

**File to check:** `src/main/java/com/wilton/playground/core/controller/converter/` — search for an existing `UpdateGameInputGraphQLDto` converter.

If one does not exist (the `GameController` currently calls `conversionService.convert(input, UpdateGameRequest.class)` so it must exist), locate it and add:

```java
destination.setVisibility(source.visibility().map(v -> v));  // ArgumentValue passthrough
destination.setStatEntryMode(source.statEntryMode().map(m -> m));
```

Or more concisely, since `ArgumentValue` is passed through as-is:

```java
destination.setVisibility(source.visibility());
destination.setStatEntryMode(source.statEntryMode());
```

**GameToGameGraphQLDto converter**

**File:** `src/main/java/com/wilton/playground/core/controller/converter/GameToGameGraphQLDto.java`

Add the three new fields to the conversion:

```java
destination.setVisibility(source.getVisibility());
destination.setResultsFinalized(source.isResultsFinalized());
destination.setStatEntryMode(source.getStatEntryMode());
```

**GameGraphQLDto**

**File:** `src/main/java/com/wilton/playground/core/controller/dto/GameGraphQLDto.java`

Add three new fields and their getters/setters:

```java
private GameVisibility visibility;
private boolean resultsFinalized;
private StatEntryMode statEntryMode;
```

---

## 7. Summary of Authorization Check Changes by Method

| Method | Before | After |
|--------|--------|-------|
| `GameServiceImpl.createGame` | `canUserPerformActionStrict(... null, CREATE)` | No change — create is open to all authenticated users, no game-specific attributes needed |
| `GameServiceImpl.updateGame` | `canUserPerformActionStrict(... game, UPDATE)` — implicit `owner` via `createdBy` | Use enricher: `ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy())` |
| `GameServiceImpl.deleteGame` | `canUserPerformActionStrict(... game, DELETE)` — implicit `owner` | Use enricher: `ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy())` |
| `GameLifecycleServiceImpl.startGame` | `canUserPerformActionStrict(... game, START)` — implicit `owner` | Use enricher: `ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy())` |
| `GameLifecycleServiceImpl.endGame` | `canUserPerformActionStrict(... game, END)` — implicit `owner` | Use enricher: `ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy())` |
| `GameParticipantServiceImpl.createTeamInstance` | `canUserPerformActionStrict(... null, CREATE)` — no attributes | Use `teamInstanceEnricher(game, null)` — passes `game_organizer_id` + `game_visibility` |
| `GameParticipantServiceImpl.createTeamInstances` | `canUserPerformActionStrict(... null, CREATE)` — no attributes | Use `teamInstanceEnricher(game, null)` |
| `GameParticipantServiceImpl.updateTeamInstance` | `canUserPerformActionStrict(... teamInstance, UPDATE)` — uses `teamInstance.createdBy` as `owner` | Use `teamInstanceEnricher(game, null)` — passes `game_organizer_id` from game |
| `GameParticipantServiceImpl.updateTeamInstances` | `filterEntities(... UPDATE)` — uses entity `owner`, silently filters | Fail-all batch check using `SecurityUtil.buildPermissionActionsOnResource` + `teamInstanceEnricher` |
| `GameParticipantServiceImpl.deleteTeamInstance` | `canUserPerformActionStrict(... teamInstance, DELETE)` — uses `teamInstance.createdBy` | Use `teamInstanceEnricher(game, null)` |
| `GameParticipantServiceImpl.deleteTeamInstances` | `filterEntities(... DELETE)` — silently filters | Fail-all batch check using `SecurityUtil.buildPermissionActionsOnResource` + `teamInstanceEnricher` |
| `GameParticipantServiceImpl.addPlayerToTeamInstance` | `canUserPerformActionStrict(... teamInstance, UPDATE)` | Change to `ADD_PLAYER` action + `teamInstanceEnricher(game, teamInstanceWithPlayers)` |
| `GameParticipantServiceImpl.addPlayersToTeamInstance` | `canUserPerformActionStrict(... teamInstance, UPDATE)` | Change to `ADD_PLAYER` action + `teamInstanceEnricher` |
| `GameParticipantServiceImpl.removePlayerFromTeamInstance` | `canUserPerformActionStrict(... teamInstance, UPDATE)` | Change to `REMOVE_PLAYER` action + `teamInstanceEnricher(game, teamInstanceWithPlayers)` |
| `GameParticipantServiceImpl.removePlayersFromTeamInstance` | `canUserPerformActionStrict(... teamInstance, UPDATE)` | Change to `REMOVE_PLAYER` action + `teamInstanceEnricher` |
| `GameParticipantServiceImpl.createIndividualParticipant` | **None (no auth check)** | Add CREATE check with `individualParticipantEnricher(game, player)` |
| `GameParticipantServiceImpl.deleteIndividualParticipant` | **None (no auth check)** | Add DELETE check with `individualParticipantEnricher(game, player)` |
| `GameParticipantServiceImpl.updateIndividualParticipant` | `canUserPerformActionStrict(... participant, UPDATE)` | TBD (out of scope for PR 2 per proposal, but note existing check uses wrong owner) |
| `GameParticipantServiceImpl.updateIndividualParticipants` | `filterEntities(... UPDATE)` | TBD (out of scope for PR 2) |

---

## 8. Testing Approach

### 8.1 Cerbos policy unit tests

Cerbos policies should be validated using the Cerbos test framework or by writing integration tests against a running Cerbos container.

For each policy, write test cases in `cerbos/policies/testdata/` (if Cerbos test runner is configured) or as Spring integration tests:

**game.yaml tests:**
- User A (not organizer) calling `update` on User B's game — expect DENY
- User A (organizer) calling `update` on their own game — expect ALLOW
- User A (organizer) calling `start`, `end`, `delete` — expect ALLOW
- User A (not organizer) calling `start`, `end`, `delete` — expect DENY
- Anonymous calling `read` — expect ALLOW
- Authenticated non-organizer calling `read` — expect ALLOW

**team_instance.yaml tests:**
- Game organizer calling `create` — expect ALLOW
- Non-organizer calling `create` — expect DENY
- Game organizer calling `add_player` — expect ALLOW (both public and private games)
- Non-organizer calling `add_player` on PUBLIC game — expect ALLOW (self-join)
- Non-organizer calling `add_player` on PRIVATE game — expect DENY
- Game organizer calling `remove_player` — expect ALLOW
- Team member (by user ID in `team_member_ids`) calling `remove_player` — expect ALLOW (self-leave)
- Non-member calling `remove_player` — expect DENY

**individual_participant.yaml tests:**
- Game organizer calling `create` — expect ALLOW (both public and private games)
- Non-organizer calling `create` on PUBLIC game — expect ALLOW (self-join)
- Non-organizer calling `create` on PRIVATE game — expect DENY
- Game organizer calling `delete` — expect ALLOW
- The participant themselves calling `delete` — expect ALLOW (self-leave, `participant_user_id` matches principal)
- Non-organizer, non-participant calling `delete` — expect DENY

### 8.2 Service integration tests

Write `@SpringBootTest` integration tests for the methods that gained new authorization checks:

**File (new):** `src/test/java/com/wilton/playground/core/service/GameParticipantAuthorizationTest.java`

Test scenarios:
1. `createIndividualParticipant` — organizer of a public game can add any player
2. `createIndividualParticipant` — non-organizer can self-join a public game (principal's user ID matches the player being added)
3. `createIndividualParticipant` — non-organizer cannot add someone else to a public game
4. `createIndividualParticipant` — non-organizer cannot join a private game
5. `deleteIndividualParticipant` — organizer can remove any participant
6. `deleteIndividualParticipant` — participant can remove themselves (self-leave)
7. `deleteIndividualParticipant` — non-organizer non-participant cannot remove a participant
8. `addPlayerToTeamInstance` — organizer of a public game can add any player
9. `addPlayerToTeamInstance` — non-organizer can self-add to a public game
10. `addPlayerToTeamInstance` — non-organizer cannot add someone else to a public game
11. `addPlayerToTeamInstance` — non-organizer cannot add anyone to a private game
12. `removePlayerFromTeamInstance` — organizer can remove any player
13. `removePlayerFromTeamInstance` — team member can remove themselves
14. `removePlayerFromTeamInstance` — non-organizer non-member cannot remove a player

### 8.3 Entity and migration tests

**`PlaygroundApplicationTests.java`** already exists and will verify the application context loads. The migration changes to V1 will be validated when the test database is initialized.

Consider adding a test that verifies `Game` entity defaults:
- A newly created `Game` has `visibility = PUBLIC`
- A newly created `Game` has `resultsFinalized = false`
- A newly created `Game` has `statEntryMode = OPEN`

---

## 9. File Change Summary

### New files
| File | Description |
|------|-------------|
| `src/main/java/com/wilton/playground/common/core/GameVisibility.java` | New enum for game visibility |
| `src/main/java/com/wilton/playground/common/core/StatEntryMode.java` | New enum for stat entry mode |
| `cerbos/policies/individual_participant.yaml` | New Cerbos policy for individual participants |

### Modified files
| File | Change |
|------|--------|
| `src/main/resources/db/migration/V1__initial_schema.sql` | Add `visibility`, `results_finalized`, `stat_entry_mode` columns to `game` table |
| `src/main/java/com/wilton/playground/core/domain/Game.java` | Add three new fields + getters/setters |
| `cerbos/policies/game.yaml` | Restrict `update`, `start`, `end`, `delete` to `game_organizer` derived role |
| `cerbos/policies/team_instance.yaml` | Replace open `create`/`update`/`delete` with `game_organizer`-only; add `add_player`/`remove_player` actions |
| `src/main/java/com/wilton/playground/common/security/service/dto/PlaygroundResourceAction.java` | Add `ADD_PLAYER`, `REMOVE_PLAYER` values |
| `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java` | Wire `visibility` and `statEntryMode` in create/update; use `ResourceAttributeEnrichers.gameOrganizer(...)` enricher in auth calls |
| `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java` | Add auth checks to individual participant ops; update team-instance checks to use game attributes and new action types |
| `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java` | Add `findWithPlayersAndUsersByIdIn` with `@EntityGraph` |
| `src/main/java/com/wilton/playground/core/repository/IndividualParticipantRepository.java` | Add `findWithPlayerAndGameByGame_IdAndPlayer_Id` with `@EntityGraph` |
| `src/main/java/com/wilton/playground/core/repository/PlayerRepository.java` | Add `findWithUserById` with `@EntityGraph` |
| `src/main/resources/graphql/game.graphqls` | Add `GameVisibility` and `StatEntryMode` enums; add fields to `Game` type; update create and update inputs |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateBasketballGameInputGraphQLDto.java` | Add `visibility`, `statEntryMode` record components |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateFootballGameInputGraphQLDto.java` | Add `visibility`, `statEntryMode` record components |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateTennisGameInputGraphQLDto.java` | Add `visibility`, `statEntryMode` record components |
| `src/main/java/com/wilton/playground/core/controller/dto/UpdateGameInputGraphQLDto.java` | Add `visibility`, `statEntryMode` `ArgumentValue` record components |
| `src/main/java/com/wilton/playground/core/service/dto/CreateGameRequest.java` | Add `visibility`, `statEntryMode` fields |
| `src/main/java/com/wilton/playground/core/service/dto/UpdateGameRequest.java` | Add `visibility`, `statEntryMode` `ArgumentValue` fields |
| `src/main/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequest.java` | Map new fields in all sport branches |
| `src/main/java/com/wilton/playground/core/controller/converter/GameToGameGraphQLDto.java` | Map `visibility`, `resultsFinalized`, `statEntryMode` |
| `src/main/java/com/wilton/playground/core/controller/dto/GameGraphQLDto.java` | Add `visibility`, `resultsFinalized`, `statEntryMode` fields |
| (UpdateGame converter — locate existing one) | Map new `visibility`, `statEntryMode` fields |

---

## 10. Implementation Notes and Pitfalls

### 10.1 The `game_organizer` derived role dependency on PR 1

This PR's Cerbos policies use a `game_organizer` derived role that is defined in PR 1's `derived_roles_game.yaml` (name: `game_roles`). The derived role condition is:

```yaml
- name: game_organizer
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.game_organizer_id == request.principal.id
```

All three game-domain policies in this PR (`game.yaml`, `team_instance.yaml`, `individual_participant.yaml`) import `game_roles` to access this derived role. The service layer passes `game_organizer_id` as a resource attribute via the `ResourceAttributeEnricher` — using `game.getCreatedBy()` as the value. The attribute key `game_organizer_id` is explicitly declared by the enricher and matches the derived role condition exactly.

### 10.2 The `team-instance` `create` action uses a null entity

When calling Cerbos for the `create` action on a new team instance (before it exists), the entity is `null`. The enricher overload of `canUserPerformActionStrict` creates a `PermissionResource` with no `id`. This is fine for Cerbos — it will evaluate the `game_organizer` derived role using only the `game_organizer_id` attribute (no `id` needed). The existing `game` create check in `GameServiceImpl.createGame` already does this with `null`.

### 10.3 `team_member_ids` is a list in Cerbos

The Cerbos `in` operator can be applied as `request.principal.id in request.resource.attr.team_member_ids` because `team_member_ids` is passed as a `PermissionAttribute.listValue(...)`. The `PermissionAttribute.listValue(List<PermissionAttribute>)` factory method already exists in the codebase and produces the correct `AttributeValue.listValue(...)` for the Cerbos SDK.

### 10.4 Lazy loading within `@Transactional` methods

All service methods are annotated `@Transactional`. Lazy loading of `teamInstance.getGame()` and `participant.getGame()` will work correctly within the same transaction. The only risk is in the `lockTeamInstanceForPlayerUpdate` helper which currently calls `findWithLockById` — this returns a `TeamInstance` but does not eagerly load `game`. Since the service method is `@Transactional`, a subsequent call to `teamInstance.getGame()` will trigger a lazy load within the same session, which is safe.

### 10.5 `resultsFinalized` — field only, no mutation in this PR

Per the proposal, PR 2 adds the field to the entity and schema but does NOT add any mutation to toggle it. The `finalize` and `unfinalize` mutations are PR 3's responsibility. The field will always be `false` for all games in this PR. Exposing it in the GraphQL schema now is harmless and allows front-end teams to prepare.

### 10.6 Elimination of the `owner` derived role

The `owner` derived role no longer exists anywhere in the Cerbos policy set after PR 1. The concept of `owner` was both ambiguous (who created the entity vs. who owns the game?) and implicit (it auto-mapped to `createdBy` in `SecurityUtil`). PR 1 removes it entirely. The new `game_organizer` derived role is semantically correct — it identifies the person who created the game, not whoever last saved a sub-entity — and is explicitly declared by passing `game_organizer_id` via the enricher. Since nothing is consuming this API in production, there are no backward compatibility concerns.

### 10.7 PR 2 uses PR 1's enricher pattern exclusively

PR 2 uses the `ResourceAttributeEnricher` functional interface and `ResourceAttributeEnrichers` factory methods from PR 1. No raw `Map<String, PermissionAttribute>` overloads are added to `SecurityUtil` in PR 2. The enrichers (`teamInstanceEnricher`, `individualParticipantEnricher`) are private helper methods in `GameParticipantServiceImpl` that return `ResourceAttributeEnricher` lambdas. All `canUserPerformActionStrict` and `buildPermissionActionsOnResource` calls use the enricher overloads provided by PR 1.
