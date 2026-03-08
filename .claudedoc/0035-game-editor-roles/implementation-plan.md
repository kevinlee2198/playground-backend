# Game Editor Roles Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Replace the implicit `createdBy`-based game organizer with an explicit GameMember join table supporting OWNER and EDITOR roles.

**Architecture:** Mirrors the existing ChatRoomMember/ChatRoomRole pattern. New `GameMember` entity with `GameRole` enum (OWNER, EDITOR). Cerbos derived roles `game_organizer` replaced by `game_owner` + `game_editor`. All services that currently read `game.getCreatedBy()` for authorization switch to loading `GameMember` records via repository. GraphQL schema gets `viewerGameRole`, `members` connection, and editor management mutations.

**Tech Stack:** Spring Boot 4, Spring Data JPA, Cerbos ABAC, Spring GraphQL, PostgreSQL/Flyway, JUnit 5/Mockito

**Design doc:** `.claudedoc/0035-game-editor-roles/design.md`

---

### Task 1: Database Migration + Domain Model

Add the `game_member` table to the V1 Flyway migration and create the JPA entities.

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/java/com/wilton/playground/common/core/GameRole.java`
- Create: `src/main/java/com/wilton/playground/core/domain/GameMember.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/Game.java`
- Create: `src/main/java/com/wilton/playground/core/repository/GameMemberRepository.java`

**Step 1: Add `game_member` table to V1 migration**

Add after the `game` table indexes (around line 115) in `V1__initial_schema.sql`:

```sql
CREATE SEQUENCE game_member_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE game_member (
    id BIGINT PRIMARY KEY DEFAULT nextval('game_member_seq'),
    game_id BIGINT NOT NULL,
    user_id TEXT NOT NULL,
    role TEXT NOT NULL,
    created_by TEXT,
    last_modified_by TEXT,
    created_date TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT game_member_game_user_uq UNIQUE (game_id, user_id),
    CONSTRAINT fk_game_member_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_member_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
```

Also remove the `created_by_idx` index from the game table:
```sql
-- REMOVE this line:
CREATE INDEX created_by_idx ON game (created_by);
```

**Step 2: Create `GameRole` enum**

```java
package com.wilton.playground.common.core;

public enum GameRole {
    OWNER,
    EDITOR
}
```

Place in `common.core` package (game-related enums already live here; `ChatRoomRole` follows a similar pattern but lives in `common.notification`).

**Step 3: Create `GameMember` entity**

Mirror `ChatRoomMember` exactly:

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(name = "game_member", uniqueConstraints = @UniqueConstraint(columnNames = {"game_id", "user_id"}))
public class GameMember extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_member_seq_gen")
    @SequenceGenerator(name = "game_member_seq_gen", sequenceName = "game_member_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser user;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "role")
    private GameRole role;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Game getGame() { return game; }
    public void setGame(Game game) { this.game = game; }
    public PlaygroundUser getUser() { return user; }
    public void setUser(PlaygroundUser user) { this.user = user; }
    public GameRole getRole() { return role; }
    public void setRole(GameRole role) { this.role = role; }
}
```

**Step 4: Update `Game` entity — add relationship and remove `created_by_idx`**

Remove the `@Index(name = "created_by_idx", columnList = "created_by")` entry from the `@Table(indexes = {...})` annotation on `Game.java` (no longer the source of truth for ownership).

Add to `Game.java` alongside the other `@OneToMany` fields:

```java
@OneToMany(mappedBy = "game", cascade = CascadeType.ALL, orphanRemoval = true)
private Set<GameMember> gameMembers = new HashSet<>();

public Set<GameMember> getGameMembers() { return gameMembers; }
public void setGameMembers(Set<GameMember> gameMembers) { this.gameMembers = gameMembers; }
```

**Step 5: Create `GameMemberRepository`**

```java
package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMember;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameMemberRepository extends JpaRepository<GameMember, Long> {
    Optional<GameMember> findByGameIdAndUserId(Long gameId, String userId);

    List<GameMember> findByGameId(Long gameId);

    /**
     * Batch lookup for @BatchMapping. Uses @EntityGraph to eagerly fetch the game
     * association, avoiding N+1 lazy loads when mapping results by game ID.
     */
    @EntityGraph(attributePaths = "game")
    List<GameMember> findByGameIdInAndUserId(Set<Long> gameIds, String userId);

    Window<GameMember> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);
}
```

**Step 6: Build and verify**

Run: `./gradlew spotlessApply && ./gradlew test`

**Step 7: Commit**

```
feat: add GameMember entity, GameRole enum, and game_member table
```

---

### Task 2: Cerbos Policy Updates

Replace `game_organizer` with `game_owner` + `game_editor` across all Cerbos policies.

**Files:**
- Modify: `cerbos/policies/derived_roles_game.yaml`
- Modify: `cerbos/policies/game.yaml`
- Modify: `cerbos/policies/team_instance.yaml`
- Modify: `cerbos/policies/individual_participant.yaml`
- Modify: `cerbos/policies/livestream.yaml`
- Modify: `cerbos/policies/basketball_box_score.yaml`

**Step 1: Update derived roles**

Replace `derived_roles_game.yaml` entirely:

```yaml
---
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: game_roles
  definitions:
    - name: game_owner
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.game_owner_id == request.principal.id

    - name: game_editor
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.game_editor_ids

    - name: game_participant
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.game_participant_ids

    - name: team_member
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.team_member_ids
```

**Step 2: Update `game.yaml`**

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

    # Owner and editor can update, start, end, finalize
    - actions:
        - update
        - start
        - end
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_owner
        - game_editor

    # Only owner can delete, manage editors, transfer
    - actions:
        - delete
        - add_editor
        - remove_editor
        - transfer_ownership
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_owner

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Step 3: Update `team_instance.yaml`**

Replace all `game_organizer` references with `game_owner` and `game_editor`:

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
        - game_owner
        - game_editor

    - actions:
        - add_player
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_owner
        - game_editor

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
        - game_owner
        - game_editor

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

**Step 4: Update `individual_participant.yaml`**

Replace all `game_organizer` with both `game_owner` and `game_editor`:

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
        - game_owner
        - game_editor

    - actions:
        - create
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.game_visibility == "PUBLIC"

    - actions:
        - update
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_owner
        - game_editor

    - actions:
        - update
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.participant_user_id == request.principal.id

    - actions:
        - delete
      effect: EFFECT_ALLOW
      roles:
        - user
      derivedRoles:
        - game_owner
        - game_editor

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

**Step 5: Update `livestream.yaml`**

Replace `game_organizer` with `game_owner` and `game_editor`:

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
        - user
      condition:
        match:
          expr: |-
            !has(request.principal.attr.blocked_user_ids) ||
            size(request.principal.attr.blocked_user_ids) == 0 ||
            !(request.resource.attr.livestream_creator_id in request.principal.attr.blocked_user_ids)

    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous

    - actions:
        - start
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor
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
        - game_owner
        - game_editor

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Step 6: Update `basketball_box_score.yaml`**

Replace `game_organizer` with `game_owner` and `game_editor`:

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - game_roles
  resource: "basketball-box-score"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous
        - user

    # Game owner/editor can always create/update stats regardless of mode or finalization
    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor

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

    # Only the game owner can delete stats
    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

**Step 7: Do NOT commit yet**

⚠️ **Tasks 2, 3, and 4 MUST be implemented as a single commit.** Changing Cerbos policies (Task 2) without updating enricher signatures (Task 3) and service callers (Task 4) will break compilation — not just tests. Proceed directly to Task 3.

---

### Task 3: ResourceAttributeEnrichers Update

Replace `gameOrganizer`-based enrichers with `game_owner_id` + `game_editor_ids` enrichers.

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`
- Modify: `src/test/java/com/wilton/playground/common/security/ResourceAttributeEnrichersTest.java`

**Step 1: Update constants and add new enricher methods**

In `ResourceAttributeEnrichers.java`:

Replace the constant:
```java
static final String GAME_ORGANIZER_ID = "game_organizer_id";
```
with:
```java
static final String GAME_OWNER_ID = "game_owner_id";
static final String GAME_EDITOR_IDS = "game_editor_ids";
```

Replace `gameOrganizer()` with:
```java
/**
 * Enricher that sets game_owner_id and game_editor_ids attributes.
 * Use on the game resource itself for authorization checks.
 *
 * @param ownerUserId  user ID of the game owner
 * @param editorUserIds user IDs of game editors
 */
public static ResourceAttributeEnricher gameOwnership(String ownerUserId, List<String> editorUserIds) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    return () -> Map.of(
            GAME_OWNER_ID, PermissionAttribute.stringValue(ownerUserId),
            GAME_EDITOR_IDS, editors);
}
```

Update `participantGameContext()`:
```java
public static ResourceAttributeEnricher participantGameContext(
        String ownerUserId, List<String> editorUserIds, GameVisibility visibility) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    return () -> Map.of(
            GAME_OWNER_ID, PermissionAttribute.stringValue(ownerUserId),
            GAME_EDITOR_IDS, editors,
            GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
}
```

Update `individualParticipantContext()`:
```java
public static ResourceAttributeEnricher individualParticipantContext(
        String ownerUserId, List<String> editorUserIds,
        GameVisibility visibility, String participantUserId) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put(GAME_OWNER_ID, PermissionAttribute.stringValue(ownerUserId));
        attrs.put(GAME_EDITOR_IDS, editors);
        attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
        if (participantUserId != null) {
            attrs.put(PARTICIPANT_USER_ID, PermissionAttribute.stringValue(participantUserId));
        }
        return attrs;
    };
}
```

Update `teamInstanceContext()`:
```java
public static ResourceAttributeEnricher teamInstanceContext(
        String ownerUserId, List<String> editorUserIds,
        GameVisibility visibility, List<String> memberUserIds) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put(GAME_OWNER_ID, PermissionAttribute.stringValue(ownerUserId));
        attrs.put(GAME_EDITOR_IDS, editors);
        attrs.put(GAME_VISIBILITY, PermissionAttribute.stringValue(visibility.name()));
        if (memberUserIds != null) {
            attrs.put(TEAM_MEMBER_IDS, toUserIdList(memberUserIds));
        }
        return attrs;
    };
}
```

Update `gameContext()`:
```java
public static ResourceAttributeEnricher gameContext(
        String ownerUserId, List<String> editorUserIds, List<String> participantUserIds) {
    PermissionAttribute editors = toUserIdList(editorUserIds);
    PermissionAttribute participantList = toUserIdList(participantUserIds);
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put(GAME_OWNER_ID, PermissionAttribute.stringValue(ownerUserId));
        attrs.put(GAME_EDITOR_IDS, editors);
        attrs.put("game_participant_ids", participantList);
        return attrs;
    };
}
```

Add `gameMemberList()` classifier (mirrors `chatRoomMemberList()`):
```java
/**
 * Classifies a list of game members by role and delegates to
 * {@link #gameOwnership(String, List)}.
 *
 * @param members          the full list of game members
 * @param userIdExtractor  function that returns the user ID from a member
 * @param roleExtractor    function that returns the GameRole from a member
 * @param <M>              the member type
 * @return a ResourceAttributeEnricher with game_owner_id and game_editor_ids
 */
public static <M> ResourceAttributeEnricher gameMemberList(
        List<M> members, Function<M, String> userIdExtractor, Function<M, GameRole> roleExtractor) {
    String ownerId = null;
    List<String> editorIds = new ArrayList<>();
    for (M m : members) {
        String uid = userIdExtractor.apply(m);
        switch (roleExtractor.apply(m)) {
            case OWNER -> ownerId = uid;
            case EDITOR -> editorIds.add(uid);
        }
    }
    return gameOwnership(ownerId, editorIds);
}
```

Add the `GameRole` import at the top:
```java
import com.wilton.playground.common.core.GameRole;
```

**Step 2: Update enricher tests**

Replace all test methods in `ResourceAttributeEnrichersTest.java` that reference `game_organizer_id` with the new attribute names `game_owner_id` and `game_editor_ids`. Update method calls to use new signatures with `ownerUserId, editorUserIds` parameters.

Key test changes:
- `gameOrganizer_*` tests → `gameOwnership_*` tests checking for `game_owner_id` and `game_editor_ids`
- `participantGameContext_*` tests → update to pass `(ownerUserId, editorUserIds, visibility)` and check for `game_owner_id` + `game_editor_ids` + `game_visibility`
- `individualParticipantContext_*` tests → update to pass 4 params and check for `game_owner_id` + `game_editor_ids`
- `teamInstanceContext_*` tests → update to pass 4 params and check for `game_owner_id` + `game_editor_ids`
- `gameContext_*` tests → update to pass 3 params and check for `game_owner_id` + `game_editor_ids` + `game_participant_ids`
- Add `gameMemberList_*` tests mirroring the `chatRoomMemberList` patterns

**Step 3: Do NOT build or commit yet**

⚠️ Enricher signature changes will break service callers until Task 4 is complete. Proceed directly to Task 4.

---

### Task 4: Service Layer Migration (combined commit with Tasks 2+3)

Update all services that call `game.getCreatedBy()` for authorization to use `GameMemberRepository` instead.

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/LivestreamServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`
- Modify: all corresponding test files

**Step 1: Create a shared helper for resolving game ownership**

Create `src/main/java/com/wilton/playground/core/service/GameOwnershipResolver.java`:

```java
package com.wilton.playground.core.service;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameOwnershipResolver {
    private final GameMemberRepository gameMemberRepository;

    public GameOwnershipResolver(GameMemberRepository gameMemberRepository) {
        this.gameMemberRepository = gameMemberRepository;
    }

    public record GameOwnership(String ownerId, List<String> editorIds) {}

    @Transactional(readOnly = true)
    public GameOwnership resolve(Long gameId) {
        List<GameMember> members = gameMemberRepository.findByGameId(gameId);
        String ownerId = null;
        List<String> editorIds = new ArrayList<>();
        for (GameMember m : members) {
            String uid = m.getUser().getId();
            switch (m.getRole()) {
                case OWNER -> ownerId = uid;
                case EDITOR -> editorIds.add(uid);
            }
        }
        return new GameOwnership(ownerId, editorIds);
    }
}
```

**Step 2: Update `GameServiceImpl`**

Add `GameOwnershipResolver` dependency. Replace all `game.getCreatedBy()` calls:

```java
// Before:
ResourceAttributeEnrichers.gameOrganizer(value.getCreatedBy())

// After:
var ownership = gameOwnershipResolver.resolve(value.getId());
ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds())
```

Update `GAME_ATTR_MAP`:
```java
private static final Map<String, AttributeMapping<Game>> GAME_ATTR_MAP = Map.of(
        "request.resource.attr.game_owner_id",
        new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));
```

Note: This mapping is a temporary approximation. The game READ policy produces ALWAYS_ALLOWED (both `user` and `anonymous` can read), so this mapping is never exercised. Correct JOIN-based mapping can be added when needed.

Also update `createGame()` to create the OWNER membership:

```java
@Override
@Transactional
public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
    // ... existing game creation logic ...
    Game savedGame = gameRepository.save(gameToSave);

    // Create OWNER membership for the creating user
    GameMember ownerMember = new GameMember();
    ownerMember.setGame(savedGame);
    ownerMember.setUser(playgroundUserRepository.getReferenceById(principal.id()));
    ownerMember.setRole(GameRole.OWNER);
    gameMemberRepository.save(ownerMember);

    // Create sport-specific metadata
    gameMetadataService.createGameMetadata(savedGame, request.getMetadata());

    return savedGame;
}
```

This requires adding `PlaygroundUserRepository` and `GameMemberRepository` as dependencies.

**Step 3: Update `GameLifecycleServiceImpl`**

Add `GameOwnershipResolver` dependency. Replace all:
```java
ResourceAttributeEnrichers.gameOrganizer(game.getCreatedBy())
```
with:
```java
var ownership = gameOwnershipResolver.resolve(game.getId());
ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds())
```

Apply to: `startGame()`, `endGame()`, `finalizeGameResults()`, `unfinalizeGameResults()`.

**Step 4: Update `GameParticipantServiceImpl`**

Add `GameOwnershipResolver` dependency.

⚠️ **N+1 prevention:** The enricher methods are called per-entity in batch operations (e.g., `assertBatchPermitted` calls the enricher function once per team instance). Do NOT call `gameOwnershipResolver.resolve()` inside the enricher methods. Instead, pre-resolve ownership and pass it in.

Update the private enricher methods to accept pre-resolved ownership:

```java
private ResourceAttributeEnricher teamInstanceEnricher(
        Game game, GameOwnershipResolver.GameOwnership ownership, TeamInstance teamInstance) {
    List<String> memberUserIds = null;
    if (teamInstance != null) {
        memberUserIds = teamInstance.getPlayers().stream()
                .filter(p -> p.getPlaygroundUser() != null)
                .map(p -> p.getPlaygroundUser().getId())
                .toList();
    }
    return ResourceAttributeEnrichers.teamInstanceContext(
            ownership.ownerId(), ownership.editorIds(), game.getVisibility(), memberUserIds);
}

private ResourceAttributeEnricher individualParticipantEnricher(
        Game game, GameOwnershipResolver.GameOwnership ownership, Player participantPlayer) {
    String participantUserId = null;
    if (participantPlayer != null && participantPlayer.getPlaygroundUser() != null) {
        participantUserId = participantPlayer.getPlaygroundUser().getId();
    }
    return ResourceAttributeEnrichers.individualParticipantContext(
            ownership.ownerId(), ownership.editorIds(), game.getVisibility(), participantUserId);
}
```

At every call site, resolve ownership once before the batch/permission check:

```java
// Single-entity operations: resolve before the permission call
var ownership = gameOwnershipResolver.resolve(game.getId());
canUserPerformActionStrict(..., teamInstanceEnricher(game, ownership, teamInstance));

// Batch operations: resolve once per game, then pass into lambda
var ownership = gameOwnershipResolver.resolve(game.getId());
assertBatchPermitted(..., ti -> teamInstanceEnricher(ti.getGame(), ownership, null), ...);
```

For batch operations on multiple games, pre-resolve all unique game IDs into a map:

```java
Map<Long, GameOwnershipResolver.GameOwnership> ownershipMap = new HashMap<>();
for (TeamInstance ti : teamInstances) {
    ownershipMap.computeIfAbsent(ti.getGame().getId(),
            gameOwnershipResolver::resolve);
}
assertBatchPermitted(..., ti -> teamInstanceEnricher(ti.getGame(), ownershipMap.get(ti.getGame().getId()), null), ...);
```

**Step 5: Update `LivestreamServiceImpl`**

Add `GameOwnershipResolver` dependency. Replace all `game.getCreatedBy()` references in enrichers:

In `startLivestream()`:
```java
var ownership = gameOwnershipResolver.resolve(game.getId());
ResourceAttributeEnrichers.gameContext(
        ownership.ownerId(), ownership.editorIds(), List.copyOf(participantUserIds))
```

In `endLivestream()` and `updateLivestream()`, replace the inline enricher:
```java
ResourceAttributeEnricher enricher = () -> {
    var ownership = gameOwnershipResolver.resolve(game.getId());
    Map<String, PermissionAttribute> attrs = new HashMap<>();
    attrs.put("livestream_creator_id", PermissionAttribute.stringValue(livestream.getCreatedBy()));
    attrs.put("game_owner_id", PermissionAttribute.stringValue(ownership.ownerId()));
    attrs.put("game_editor_ids", toUserIdList(ownership.editorIds()));
    attrs.put("game_participant_ids",
            PermissionAttribute.listValue(participantUserIds.stream()
                    .map(PermissionAttribute::stringValue)
                    .toList()));
    return attrs;
};
```

Note: The inline enrichers in `endLivestream` and `updateLivestream` can't use the pre-built helper methods because they also need `livestream_creator_id`. Consider refactoring these to use a composite approach, or keep the inline lambda for now.

**Step 6: Update `AbstractStatisticService`**

Add `GameOwnershipResolver` dependency. Pass through the constructor chain from `BasketballBoxScoreServiceImpl` (and any other subclasses).

⚠️ **N+1 prevention:** The `statisticEnricher()` must NOT call `gameOwnershipResolver.resolve()` inside the lambda. The enricher is called per-row in `convertSaveRequestsToEntities`. Instead, pre-resolve ownership per game in the bulk pre-fetch section of `convertSaveRequestsToEntities`, then pass the resolved data to the enricher.

Add ownership pre-fetch alongside the existing `gameIdToParticipantUserIds` pre-fetch in `convertSaveRequestsToEntities`:

```java
// Pre-resolve game ownership per unique game (avoids N+1 in per-row enricher)
Map<Long, GameOwnershipResolver.GameOwnership> gameIdToOwnership = new HashMap<>();
for (Long gameId : gameIds) {
    gameIdToOwnership.put(gameId, gameOwnershipResolver.resolve(gameId));
}
```

Then pass the pre-resolved ownership to the enricher call in the per-request loop:

```java
var ownership = gameIdToOwnership.get(req.getGameId());
ResourceAttributeEnricher enricher = statisticEnricher(game, ownership, participantUserIds, targetPlayerUserId);
```

Update `statisticEnricher()` to accept pre-resolved ownership instead of resolving inside the lambda:

```java
private ResourceAttributeEnricher statisticEnricher(
        Game game, GameOwnershipResolver.GameOwnership ownership,
        Set<String> participantUserIds, String targetPlayerUserId) {
    return () -> {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("game_owner_id", PermissionAttribute.stringValue(ownership.ownerId()));
        attrs.put("game_editor_ids",
                PermissionAttribute.listValue(ownership.editorIds().stream()
                        .map(PermissionAttribute::stringValue)
                        .toList()));
        attrs.put("game_participant_ids",
                PermissionAttribute.listValue(participantUserIds.stream()
                        .map(PermissionAttribute::stringValue)
                        .toList()));
        attrs.put("results_finalized", PermissionAttribute.boolValue(game.isResultsFinalized()));
        attrs.put("stat_entry_mode",
                PermissionAttribute.stringValue(game.getStatEntryMode().name()));
        if (targetPlayerUserId != null) {
            attrs.put("target_player_user_id", PermissionAttribute.stringValue(targetPlayerUserId));
        }
        return attrs;
    };
}
```

**Step 7: Update all service tests**

Every test that mocks or sets up `game.getCreatedBy()` for authorization checks needs to:
1. Add `GameOwnershipResolver` mock
2. Stub `gameOwnershipResolver.resolve(gameId)` to return a `GameOwnership(ownerId, editorIds)`
3. Remove direct `getCreatedBy()` expectations where they were used for authorization

Affected test files:
- `GameServiceImplTest.java`
- `GameLifecycleServiceImplTest.java`
- `GameParticipantServiceImplTest.java`
- `LivestreamServiceImplTest.java`
- `BasketballBoxScoreServiceImplTest.java`
- `SecurityUtilEnricherTest.java`

**Step 8: Build and verify**

Run: `./gradlew spotlessApply && ./gradlew test`

All existing tests should pass with the new ownership resolution.

**Step 9: Commit (combined Tasks 2+3+4)**

```
feat: replace game_organizer with game_owner + game_editor roles

Update Cerbos policies, ResourceAttributeEnrichers, and all services
to use GameMember-based ownership instead of createdBy.
```

---

### Task 5: GraphQL Schema + Filter Changes

Add GameRole, GameMember types, viewerGameRole, members connection, editor management mutations. Replace `createdBy` filter with `organizedByMe`.

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/GameFilterInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/QueryGameRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/GameFilterInputGraphQLDtoToQueryGameRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameSpecificationBuilder.java`

**Step 1: Add types to `game.graphqls`**

Add near the top (after the enums):

```graphql
"""
Management roles for a game, independent from being a participant.
"""
enum GameRole {
  OWNER
  EDITOR
}

"""
A user with a management role in a game.
"""
type GameMember implements Node {
  id: ID!
  user: User!
  role: GameRole!
}

type GameMemberEdge implements Edge {
  cursor: String!
  node: GameMember!
}

type GameMemberConnection implements Connection {
  edges: [GameMemberEdge!]!
  pageInfo: PageInfo!
}
```

Add fields to the `Game` type:

```graphql
type Game implements Node & HasLocation {
  # ... existing fields ...
  """
  The current viewer's management role in this game, if any. Null if the viewer
  has no management role (or is unauthenticated). Independent from being a
  participant.
  """
  viewerGameRole: GameRole
  """
  Management members of this game (owner + editors). For the editor management screen.
  """
  members(
    first: Int
    after: String
    last: Int
    before: String
  ): GameMemberConnection!
}
```

Replace `createdBy` in `GameFilterInput`:

```graphql
input GameFilterInput {
  startAfter: DateTime
  startBefore: DateTime
  sportType: SportType
  playerId: ID
  gameStatus: GameStatus
  """
  When true, only returns games where the current viewer is an OWNER or EDITOR.
  """
  organizedByMe: Boolean
}
```

Add mutation inputs and results:

```graphql
# ============================================================================
# Game Editor Management
# ============================================================================

"""
Add a user as an editor to a game.
"""
input AddGameEditorInput {
  gameId: ID!
  userId: ID!
}

type AddGameEditorResponse {
  gameMember: GameMember!
}

"""
Remove an editor from a game.
"""
input RemoveGameEditorInput {
  gameId: ID!
  userId: ID!
}

type RemoveGameEditorResponse {
  id: ID!
}

"""
Transfer game ownership to another user.
The current owner becomes an editor.
"""
input TransferGameOwnershipInput {
  gameId: ID!
  userId: ID!
}

type TransferGameOwnershipResponse {
  gameMember: GameMember!
}

union AddGameEditorResult = AddGameEditorResponse | GameNotFoundError | UserNotFoundError
union RemoveGameEditorResult = RemoveGameEditorResponse | GameNotFoundError | UserNotFoundError
union TransferGameOwnershipResult = TransferGameOwnershipResponse | GameNotFoundError | UserNotFoundError
```

**Step 2: Add mutations to `schema.graphqls`**

Add after the `unfinalizeGameResults` mutation:

```graphql
"""
Add a user as an editor to a game. Only the game owner can do this.
"""
addGameEditor(input: AddGameEditorInput!): AddGameEditorResult!
"""
Remove an editor from a game. Only the game owner can do this.
"""
removeGameEditor(input: RemoveGameEditorInput!): RemoveGameEditorResult!
"""
Transfer game ownership to another user. The current owner becomes an editor.
Only the game owner can do this.
"""
transferGameOwnership(input: TransferGameOwnershipInput!): TransferGameOwnershipResult!
```

**Step 3: Update filter DTOs**

Update `GameFilterInputGraphQLDto.java`:
```java
public record GameFilterInputGraphQLDto(
        Long playerId,
        Instant startAfter,
        Instant startBefore,
        SportType sportType,
        GameStatus gameStatus,
        Boolean organizedByMe) {}
```

Update `QueryGameRequest.java` — replace `createdBy` field with `organizedByMe`:
```java
private Boolean organizedByMe;

public Boolean getOrganizedByMe() { return organizedByMe; }
public void setOrganizedByMe(Boolean organizedByMe) { this.organizedByMe = organizedByMe; }
```
Remove the `createdBy` field and its getter/setter.

Update `GameFilterInputGraphQLDtoToQueryGameRequest.java`:
```java
@Override
public @Nullable QueryGameRequest convert(GameFilterInputGraphQLDto source) {
    QueryGameRequest queryGameRequest = new QueryGameRequest();
    queryGameRequest.setGameStatus(source.gameStatus());
    queryGameRequest.setPlayerId(source.playerId());
    queryGameRequest.setSportType(source.sportType());
    queryGameRequest.setStartAfter(source.startAfter());
    queryGameRequest.setStartBefore(source.startBefore());
    queryGameRequest.setOrganizedByMe(source.organizedByMe());
    return queryGameRequest;
}
```

**Step 4: Update `GameSpecificationBuilder`**

Replace the `createdBy` filter with `organizedByMe`. This requires a JOIN to `game_member`:

```java
// Replace the "Created By Filter" section:

// 3. Organized By Me Filter
if (Boolean.TRUE.equals(filter.getOrganizedByMe()) && filter.getViewerUserId() != null) {
    Join<Game, GameMember> memberJoin = root.join("gameMembers", JoinType.INNER);
    predicates.add(cb.equal(memberJoin.get("user").get("id"), filter.getViewerUserId()));
    query.distinct(true);
}
```

This requires `QueryGameRequest` to carry the viewer's user ID. Add to `QueryGameRequest`:
```java
private String viewerUserId;

public String getViewerUserId() { return viewerUserId; }
public void setViewerUserId(String viewerUserId) { this.viewerUserId = viewerUserId; }
```

And set it in `GameServiceImpl.getGames()` **before** the anonymous principal substitution (which replaces null principal with an anonymous sentinel). This is important — the `organizedByMe` filter must be a no-op for anonymous users:

```java
// Set viewer ID BEFORE the anonymous substitution below, so anonymous users get null
if (Boolean.TRUE.equals(request.getOrganizedByMe()) && principal != null) {
    request.setViewerUserId(principal.id());
}

if (principal == null) {
    principal = SecurityUtil.getAnonymousUser();
}
```

Add imports for `GameMember` in `GameSpecificationBuilder`.

**Step 5: Build and verify**

Run: `./gradlew spotlessApply && ./gradlew test`

**Step 6: Commit**

```
feat: add GameRole/GameMember GraphQL types and replace createdBy filter with organizedByMe
```

---

### Task 6: GameMember Service + Controller

Create the service for managing game editors and the GraphQL controller for new mutations and schema mappings.

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameMemberService.java`
- Create: `src/main/java/com/wilton/playground/core/service/impl/GameMemberServiceImpl.java`
- Create: `src/main/java/com/wilton/playground/core/controller/GameMemberController.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/GameMemberGraphQLDto.java`
- Create: controller DTOs for inputs/responses
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java`

**Step 1: Create `GameMemberService` interface**

```java
package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.data.domain.Window;

public interface GameMemberService {
    GameMember addEditor(Long gameId, String userId, PlaygroundPrincipal principal);

    GameMember removeEditor(Long gameId, String userId, PlaygroundPrincipal principal);

    GameMember transferOwnership(Long gameId, String userId, PlaygroundPrincipal principal);

    Window<GameMember> getMembers(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    GameRole getViewerRole(Long gameId, String userId);

    /**
     * Batch lookup for @BatchMapping — returns the viewer's role per game ID.
     * Uses a single query via GameMemberRepository.findByGameIdInAndUserId().
     */
    Map<Long, GameRole> getMembersByGameIds(Set<Long> gameIds, String userId);
}
```

**Step 2: Create `GameMemberServiceImpl`**

Follow the `ChatRoomServiceImpl` pattern for member management:

```java
package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameMemberServiceImpl implements GameMemberService {
    private final GameMemberRepository gameMemberRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;

    @Autowired
    public GameMemberServiceImpl(
            GameMemberRepository gameMemberRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver) {
        this.gameMemberRepository = gameMemberRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    @Override
    @Transactional
    public GameMember addEditor(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository.findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(permissionService, principal, GAME_RESOURCE_NAME, game,
                PlaygroundResourceAction.ADD_EDITOR,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        // Check if user already has a role
        gameMemberRepository.findByGameIdAndUserId(gameId, userId).ifPresent(existing -> {
            throw new IllegalStateException("User already has role " + existing.getRole() + " in this game");
        });

        GameMember member = new GameMember();
        member.setGame(game);
        member.setUser(playgroundUserRepository.getReferenceById(userId));
        member.setRole(GameRole.EDITOR);
        return gameMemberRepository.save(member);
    }

    @Override
    @Transactional
    public GameMember removeEditor(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository.findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(permissionService, principal, GAME_RESOURCE_NAME, game,
                PlaygroundResourceAction.REMOVE_EDITOR,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        GameMember member = gameMemberRepository.findByGameIdAndUserId(gameId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("game_member", "userId", userId));

        if (member.getRole() == GameRole.OWNER) {
            throw new IllegalStateException("Cannot remove the owner. Use transferOwnership first.");
        }

        gameMemberRepository.delete(member);
        return member;
    }

    @Override
    @Transactional
    public GameMember transferOwnership(Long gameId, String userId, PlaygroundPrincipal principal) {
        Game game = gameRepository.findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(gameId);
        canUserPerformActionStrict(permissionService, principal, GAME_RESOURCE_NAME, game,
                PlaygroundResourceAction.TRANSFER_OWNERSHIP,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        // Demote current owner to editor
        GameMember currentOwner = gameMemberRepository.findByGameIdAndUserId(gameId, principal.id())
                .orElseThrow(() -> new IllegalStateException("Current owner membership not found"));
        currentOwner.setRole(GameRole.EDITOR);
        gameMemberRepository.save(currentOwner);

        // Promote target to owner (create if not already a member)
        GameMember newOwner = gameMemberRepository.findByGameIdAndUserId(gameId, userId)
                .orElseGet(() -> {
                    GameMember m = new GameMember();
                    m.setGame(game);
                    m.setUser(playgroundUserRepository.getReferenceById(userId));
                    return m;
                });
        newOwner.setRole(GameRole.OWNER);
        return gameMemberRepository.save(newOwner);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameMember> getMembers(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return gameMemberRepository.findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public GameRole getViewerRole(Long gameId, String userId) {
        if (userId == null) {
            return null;
        }
        return gameMemberRepository.findByGameIdAndUserId(gameId, userId)
                .map(GameMember::getRole)
                .orElse(null);
    }
}
```

**Step 3: Add new `PlaygroundResourceAction` values**

Add to `PlaygroundResourceAction.java`:
```java
ADD_EDITOR,
REMOVE_EDITOR,
TRANSFER_OWNERSHIP,
```

These map to the Cerbos actions `add_editor`, `remove_editor`, `transfer_ownership` added in Task 2.

Note: The existing `TRANSFER` enum value becomes unused after this change (it was used for chat room ownership transfer). Verify whether `TRANSFER` is still referenced anywhere; if not, remove it to avoid dead code.

**Step 4: Create `GameMemberGraphQLDto`**

```java
package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.GameRole;

public class GameMemberGraphQLDto {
    private Long id;
    private String userId;
    private GameRole role;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public GameRole getRole() { return role; }
    public void setRole(GameRole role) { this.role = role; }
}
```

**Step 5: Create input/response DTOs**

Create record DTOs for the mutations following existing patterns:

```java
// AddGameEditorInputGraphQLDto.java
public record AddGameEditorInputGraphQLDto(Long gameId, String userId) {}

// RemoveGameEditorInputGraphQLDto.java
public record RemoveGameEditorInputGraphQLDto(Long gameId, String userId) {}

// TransferGameOwnershipInputGraphQLDto.java
public record TransferGameOwnershipInputGraphQLDto(Long gameId, String userId) {}

// Response DTOs with setters for the controller
// AddGameEditorResponseGraphQLDto.java
// RemoveGameEditorResponseGraphQLDto.java
// TransferGameOwnershipResponseGraphQLDto.java
```

**Step 6: Create `GameMemberController`**

```java
package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.AddGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMemberGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameEditorInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TransferGameOwnershipInputGraphQLDto;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameMemberController {
    private final GameMemberService gameMemberService;

    public GameMemberController(GameMemberService gameMemberService) {
        this.gameMemberService = gameMemberService;
    }

    @BatchMapping(typeName = "Game", field = "viewerGameRole")
    public Map<GameGraphQLDto, GameRole> viewerGameRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        // Use imperative loop — Collectors.toMap throws NPE on null values
        Map<GameGraphQLDto, GameRole> result = new HashMap<>();
        if (principal == null) {
            for (GameGraphQLDto game : games) {
                result.put(game, null);
            }
            return result;
        }

        Set<Long> gameIds = games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        var membersByGame = gameMemberService.getMembersByGameIds(gameIds, principal.id());

        for (GameGraphQLDto game : games) {
            result.put(game, membersByGame.get(game.getId()));
        }
        return result;
    }

    @SchemaMapping(typeName = "Game", field = "members")
    public Window<GameMemberGraphQLDto> members(
            GameGraphQLDto game, ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Window<GameMember> members = gameMemberService.getMembers(
                game.getId(), new Scrollable(position, limit, sort), principal);
        return members.map(this::toDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameEditor(
            @Argument AddGameEditorInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.addEditor(input.gameId(), input.userId(), principal);
            AddGameEditorResponseGraphQLDto response = new AddGameEditorResponseGraphQLDto();
            response.setGameMember(toDto(member));
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameEditor(
            @Argument RemoveGameEditorInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.removeEditor(input.gameId(), input.userId(), principal);
            RemoveGameEditorResponseGraphQLDto response = new RemoveGameEditorResponseGraphQLDto();
            response.setId(member.getId());
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object transferGameOwnership(
            @Argument TransferGameOwnershipInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMember member = gameMemberService.transferOwnership(input.gameId(), input.userId(), principal);
            TransferGameOwnershipResponseGraphQLDto response = new TransferGameOwnershipResponseGraphQLDto();
            response.setGameMember(toDto(member));
            return response;
        } catch (ResourceNotFoundException e) {
            return e.getResourceName().equals(GAME_RESOURCE_NAME)
                    ? new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue())
                    : new UserNotFoundError(e.getMessage(), (String) e.getFieldValue());
        }
    }

    private GameMemberGraphQLDto toDto(GameMember member) {
        GameMemberGraphQLDto dto = new GameMemberGraphQLDto();
        dto.setId(member.getId());
        dto.setUserId(member.getUser().getId());
        dto.setRole(member.getRole());
        return dto;
    }
}
```

Add the `getMembersByGameIds` implementation to `GameMemberServiceImpl` (interface method already declared in Step 1):

```java
@Override
@Transactional(readOnly = true)
public Map<Long, GameRole> getMembersByGameIds(Set<Long> gameIds, String userId) {
    return gameMemberRepository.findByGameIdInAndUserId(gameIds, userId).stream()
            .collect(Collectors.toMap(
                    m -> m.getGame().getId(),
                    GameMember::getRole));
}
```

Note: The `findByGameIdInAndUserId` repository method uses `@EntityGraph(attributePaths = "game")` (defined in Task 1 Step 5) to eagerly fetch the `game` association, preventing N+1 lazy loads in `m.getGame().getId()`.

**Step 7: Build and verify**

Run: `./gradlew spotlessApply && ./gradlew test`

**Step 8: Commit**

```
feat: add GameMember service, controller, and editor management mutations
```

---

### Task 7: Tests for GameMember Service

Write tests for the new GameMemberService.

**Files:**
- Create: `src/test/java/com/wilton/playground/core/service/impl/GameMemberServiceImplTest.java`

**Step 1: Write tests**

Follow the existing test patterns (Mockito unit tests). Test:

- `addEditor` — happy path, user already has role, game not found, non-owner calling
- `removeEditor` — happy path, removing owner fails, member not found
- `transferOwnership` — happy path, target becomes owner, previous owner becomes editor
- `getViewerRole` — returns OWNER, EDITOR, null (no role), null (null userId)
- `getMembersByGameIds` — batch lookup returns correct roles

**Step 2: Build and verify**

Run: `./gradlew spotlessApply && ./gradlew test`

**Step 3: Commit**

```
test: add GameMemberServiceImpl unit tests
```

---

### Task 8: Update Authorization Doc + Cleanup

Update the authorization reference document and finalize cleanup.

**Files:**
- Modify: `docs/authorization.md` (if it exists)
- Modify: `.claudedoc/0035-game-editor-roles/design.md` (mark as implemented)

**Step 1: Update authorization doc terminology**

Replace all references to "game organizer" and `createdBy` with the new OWNER/EDITOR model. Update:
- Roles and Identity section (add game_owner, game_editor derived roles)
- Game section (OWNER + EDITOR permissions)
- Game Participants section (OWNER + EDITOR can manage)
- Game Results section (OWNER + EDITOR can always edit)
- Livestreams section (OWNER + EDITOR can end)
- Quick Reference Matrix (add EDITOR column)

**Step 2: Final build and full test**

Run: `./gradlew spotlessApply && ./gradlew test`

**Step 3: Commit**

```
docs: update authorization reference for game OWNER + EDITOR roles
```

---

## Execution Notes

**Critical ordering**: Tasks 2, 3, and 4 are implemented as a **single commit** — changing Cerbos policies without updating enrichers and services breaks compilation (not just tests).

**N+1 query prevention:**
- `AbstractStatisticService`: Pre-resolve ownership per unique game ID before the per-row loop in `convertSaveRequestsToEntities`. Do NOT call `gameOwnershipResolver.resolve()` inside enricher lambdas.
- `GameParticipantServiceImpl`: Pre-resolve ownership before `assertBatchPermitted` calls. Use a `Map<Long, GameOwnership>` for multi-game batches.
- `GameMemberRepository.findByGameIdInAndUserId()`: Uses `@EntityGraph(attributePaths = "game")` to eagerly fetch game association, preventing lazy load N+1 in the `@BatchMapping`.

**Other notes:**
- `LivestreamServiceImpl` has inline enricher lambdas that need manual `game_owner_id`/`game_editor_ids` attribute construction (can't use helper methods because they also need `livestream_creator_id`)
- `AbstractStatisticService` passes `GameOwnershipResolver` through the constructor chain — subclasses need updating too
- `GAME_ATTR_MAP` in `GameServiceImpl` is a temporary approximation; the game READ policy always returns ALWAYS_ALLOWED so the mapping is never exercised
- `@BatchMapping` methods MUST use `@ContextValue(required = false)` for the principal, NOT `@AuthenticationPrincipal` (Spring GraphQL convention)
- `Collectors.toMap` throws NPE on null values — use imperative loops when map values can be null
- `UserNotFoundError` GraphQL type already exists at `common.controller.dto.error.UserNotFoundError`
- Blocking behavior on game members — not needed per the design doc (blocking doesn't affect game visibility)
