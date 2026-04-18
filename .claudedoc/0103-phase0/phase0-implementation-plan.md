# Phase 0: User/Player Model Consolidation — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL — use `superpowers:subagent-driven-development` (recommended) or `superpowers:executing-plans` to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Delete `core.Player` entity; fold biometrics into `PlaygroundUser`; rewire all game-participant and statistic FKs from `player_id` to `user_id`; introduce `core.GuestParticipant` for leagues-module consumption.

**Architecture:** Single-PR refactor. Direct edit of `V1__initial_schema.sql` (per CLAUDE.md: "always add changes to the V1 flyway"), ~30 Java files across `core`, `user`, and `statistic` modules, every GraphQL schema file except `subscription.graphqls`, and Cerbos policies. No new features — pure model consolidation that unblocks the leagues module.

**Tech Stack:** Spring Boot 4.0.3, Java 25, Spring Data JPA, Spring GraphQL, PostgreSQL 18, Cerbos 0.50.

**Spec:** `.claudedoc/0103-phase0/phase0-user-player-consolidation.md`
**Branch:** `0103-user-player-consolidation`

---

## Execution model

This is a **V1 edit**, not a data migration. Per CLAUDE.md the dev database is recreated from the rewritten V1 — there is no live data to migrate, no `UPDATE ... FROM player p` step, no pre-constraint validation guard. Every DDL change is a direct text edit to `V1__initial_schema.sql`. The only "before/after" lives in git diff, not in SQL.

---

## 16 Tasks (execute in order)

### Task 0: Register `Date` GraphQL scalar
- Confirm project has no existing `Date` (LocalDate) scalar (`DateTime`, `JSON`, `Long` exist; no `Date`).
- Add `scalar Date` to `schema.graphqls`.
- Create `DateScalar.java` config bean returning `ExtendedScalars.localDate()` from `graphql-java-extended-scalars` (per CLAUDE.md: "new scalars should follow graphql-java-extended-scalars").
- Pattern reference: existing `DateTimeScalar.java` / `JsonScalar.java` / `LongScalar.java`.
- Smoke test: Spring Boot starts with the new scalar registered.

### Task 1: Rewrite `V1__initial_schema.sql`

One file, many edits. Groups below map to RFC §10.

**Sequences:**
- Delete `CREATE SEQUENCE player_seq ...` (line 12).
- Add `CREATE SEQUENCE guest_participant_seq START WITH 1 INCREMENT BY 50 CACHE 50;` near the other module sequences.

**`playground_user` table:**
- Add columns (matching existing column style in the table):
  - `birth_date DATE`
  - `height_cm REAL`
  - `weight_kg REAL`
  - `athletic_profile_visibility TEXT NOT NULL DEFAULT 'PRIVATE'`
- Add CHECK: `CONSTRAINT playground_user_athletic_visibility_ck CHECK (athletic_profile_visibility IN ('PUBLIC','FOLLOWERS_ONLY','PRIVATE'))` (V1 uses TEXT + CHECK for enums, not PG enum types).

**Delete the `player` table entirely.**

**Create `guest_participant`:**
```sql
CREATE TABLE guest_participant (
    id                 BIGINT      PRIMARY KEY DEFAULT nextval('guest_participant_seq'),
    display_name       TEXT        NOT NULL,
    added_by_user_id   BIGINT      NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_guest_participant_added_by FOREIGN KEY (added_by_user_id)
        REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX guest_participant_added_by_idx ON guest_participant (added_by_user_id);
```

**Delete the `team_player` table entirely.** Replace with:
```sql
CREATE TABLE team_instance_members (
    team_instance_id BIGINT      NOT NULL,
    user_id          BIGINT      NOT NULL,
    added_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT team_instance_members_pkey PRIMARY KEY (team_instance_id, user_id),
    CONSTRAINT fk_team_instance_members_team_instance
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_instance_members_user
        FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX team_instance_members_user_id_idx ON team_instance_members (user_id);

CREATE TABLE team_instance_guests (
    team_instance_id     BIGINT      NOT NULL,
    guest_participant_id BIGINT      NOT NULL,
    added_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT team_instance_guests_pkey PRIMARY KEY (team_instance_id, guest_participant_id),
    CONSTRAINT fk_team_instance_guests_team_instance
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_instance_guests_guest_participant
        FOREIGN KEY (guest_participant_id) REFERENCES guest_participant (id) ON DELETE CASCADE
);
CREATE INDEX team_instance_guests_guest_id_idx ON team_instance_guests (guest_participant_id);
```
Note: FK constraint names use V1's verbose convention (`fk_<table>_<ref>`), not abbreviations.

**`individual_participant`:** rewrite column list.
- Drop `player_id`.
- Add `user_id BIGINT` (nullable) + `guest_participant_id BIGINT` (nullable).
- Replace `CONSTRAINT player_game_ux UNIQUE (game_id, player_id)` with two partial unique indexes:
  ```sql
  CREATE UNIQUE INDEX individual_participant_game_user_uq
      ON individual_participant (game_id, user_id)
      WHERE user_id IS NOT NULL;
  CREATE UNIQUE INDEX individual_participant_game_guest_uq
      ON individual_participant (game_id, guest_participant_id)
      WHERE guest_participant_id IS NOT NULL;
  ```
- Replace `CREATE INDEX individual_participant_player_id_idx` with:
  ```sql
  CREATE INDEX individual_participant_user_id_idx
      ON individual_participant (user_id) WHERE user_id IS NOT NULL;
  CREATE INDEX individual_participant_guest_id_idx
      ON individual_participant (guest_participant_id) WHERE guest_participant_id IS NOT NULL;
  ```
- Replace `fk_individual_participant_player` with:
  - `fk_individual_participant_user` → `playground_user (id) ON DELETE CASCADE`
  - `fk_individual_participant_guest_participant` → `guest_participant (id) ON DELETE CASCADE`
- Add XOR CHECK constraint:
  ```sql
  CONSTRAINT individual_participant_user_xor_guest CHECK (
      (user_id IS NOT NULL AND guest_participant_id IS NULL)
   OR (user_id IS NULL     AND guest_participant_id IS NOT NULL)
  )
  ```

**All 10 stat tables:** in each `CREATE TABLE` replace `player_id` with `user_id`, rename the UNIQUE constraint, index, and FK names. Exact renames (source: actual V1 names, verified):

| Table | UNIQUE: old → new | Index: old → new | FK: old → new |
|---|---|---|---|
| `basketball_stats` | `basketball_stats_player_game_uq` → `basketball_stats_user_game_uq` | `basketball_stats_player_id_idx` → `basketball_stats_user_id_idx` | `fk_basketball_stats_player` → `fk_basketball_stats_user` |
| `tennis_stats` | `uq_tennis_player_game` → `uq_tennis_user_game` | `tennis_stats_player_id_idx` → `tennis_stats_user_id_idx` | `fk_tennis_stats_player` → `fk_tennis_stats_user` |
| `volleyball_stats` | `uq_volleyball_stats_player_game` → `uq_volleyball_stats_user_game` | `volleyball_player_id_idx` → `volleyball_user_id_idx` | `fk_volleyball_stats_player` → `fk_volleyball_stats_user` |
| `football_offensive_stats` | `uq_football_offensive_player_game` → `uq_football_offensive_user_game` | `football_offensive_player_id_idx` → `football_offensive_user_id_idx` | `fk_football_offensive_player` → `fk_football_offensive_user` |
| `football_defensive_stats` | `uq_football_defensive_player_game` → `uq_football_defensive_user_game` | `football_defensive_player_id_idx` → `football_defensive_user_id_idx` | `fk_football_defensive_player` → `fk_football_defensive_user` |
| `football_special_teams_stats` | `uq_football_special_teams_player_game` → `uq_football_special_teams_user_game` | `football_special_teams_player_id_idx` → `football_special_teams_user_id_idx` | `fk_football_special_teams_player` → `fk_football_special_teams_user` |
| `baseball_batting_stats` | `baseball_batting_stats_player_game_uq` → `baseball_batting_stats_user_game_uq` | `baseball_batting_stats_player_id_idx` → `baseball_batting_stats_user_id_idx` | `fk_baseball_batting_stats_player` → `fk_baseball_batting_stats_user` |
| `baseball_pitching_stats` | `baseball_pitching_stats_player_game_uq` → `baseball_pitching_stats_user_game_uq` | `baseball_pitching_stats_player_id_idx` → `baseball_pitching_stats_user_id_idx` | `fk_baseball_pitching_stats_player` → `fk_baseball_pitching_stats_user` |
| `baseball_fielding_stats` | `baseball_fielding_stats_player_game_uq` → `baseball_fielding_stats_user_game_uq` | `baseball_fielding_stats_player_id_idx` → `baseball_fielding_stats_user_id_idx` | `fk_baseball_fielding_stats_player` → `fk_baseball_fielding_stats_user` |
| paddle-sport stats (V1 line 419) | `uq_<pad>_player_game` → `uq_<pad>_user_game` | `<pad>_player_id_idx` → `<pad>_user_id_idx` | `fk_<pad>_player` → `fk_<pad>_user` |

All stat-table FKs reference `playground_user (id) ON DELETE CASCADE` (swap from `player (id)`).

**`team_instance`:**
- Drop `NOT NULL` from the `name` column declaration. Existing `team_instance_game_name_id_idx (game_id, name, id)` is preserved as-is — it still serves `WHERE game_id = ?` prefix scans.

**Verification after Task 1:**
- `grep -n "player" src/main/resources/db/migration/V1__initial_schema.sql` returns only strings inside comments or unrelated identifiers (should be zero structural hits).
- `./gradlew bootRun --args='--spring.profiles.active=local'` boots clean against a recreated dev DB.

### Task 2: `AthleticProfileVisibility` enum + `PlaygroundUser` entity
- Create `common/shared/AthleticProfileVisibility.java` (`PUBLIC`, `FOLLOWERS_ONLY`, `PRIVATE`).
- Add fields to `PlaygroundUser`: `birthDate: LocalDate`, `height: Float`, `weight: Float`, `athleticProfileVisibility: AthleticProfileVisibility` (non-null, default `PRIVATE`).
- Nullable-field getters return `Optional<T>` per CLAUDE.md.

### Task 3: Create `GuestParticipant` entity (core module)
- New entity: `core/domain/GuestParticipant.java`.
  - Fields: `id: Long`, `displayName: String` (not null), `addedByUserId: Long` (not null).
  - Extends `AbstractAuditingEntity<Long>`.
  - Sequence generator targets `guest_participant_seq` with `allocationSize = 50`.
- New repository: `core/repository/GuestParticipantRepository.java` (`JpaRepository<GuestParticipant, Long>`).
- No service/controller in this task — leagues module will own mutation surfaces.

### Task 4: Rewire `IndividualParticipant` (player → user + guest support)
- Replace `@ManyToOne Player player` with two `Long` ID columns: `userId`, `guestParticipantId`.
  - Prefer `Long` over `@ManyToOne` associations to avoid accidental eager loads; resolve via `@BatchMapping`.
- No `@NotNull` on either field; CHECK constraint at DB level enforces XOR.
- Update any equality/hashCode code that referenced `.player`.

### Task 5: Rewire `TeamInstance` (players → roster) + nullable `name`
- Replace `@ManyToMany(Player)` with `@ManyToMany(PlaygroundUser)` using `team_instance_members` join table. Getter/setter: `getRoster() / setRoster(): Set<PlaygroundUser>` (NOT `members` — collides with `Game.members` and `ChatRoom.members`).
- Add `@ManyToMany(GuestParticipant)` using `team_instance_guests` join table. Getter/setter: `getGuests() / setGuests(): Set<GuestParticipant>`.
- Drop `nullable = false` on `@Column(name = "name")`. Getter returns `Optional<String>` per CLAUDE.md.
- **Sort-order audit:** grep for `ORDER BY name` / `Sort.by("name")` touching `team_instance`. Any caller relying on deterministic team ordering must add `NULLS LAST` or a nullable-safe comparator.
- **Call-site audit:** grep for `teamInstance.getName()` (~6 call sites in GameParticipantService + 2 controllers + statistic listeners). Update each to handle `Optional<String>` — default to `"Team " + color` or Home/Away ordering when empty.

### Task 6: Rewire `AbstractStatistic` (player → user)
- Replace `@ManyToOne Player player` with `@ManyToOne PlaygroundUser user` (or `Long userId` if the superclass doesn't need the association — check existing code).
- Propagates to all 10 sport-specific stat entities automatically.

### Task 7: Delete Player entity + all related files (9 files)
- `src/main/java/com/wilton/playground/core/domain/Player.java`
- `src/main/java/com/wilton/playground/core/repository/PlayerRepository.java`
- `src/main/java/com/wilton/playground/core/service/PlayerService.java`
- `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`
- `src/main/java/com/wilton/playground/core/controller/PlayerController.java`
- `src/main/java/com/wilton/playground/core/controller/converter/PlayerToPlayerGraphQLDto.java`
- `src/main/java/com/wilton/playground/core/listener/PlayerAutoCreationListener.java`
- `src/main/resources/graphql/player.graphqls`
- `cerbos/policies/player.yaml`

Compile after deletion will flag every remaining call site; work through them in Tasks 9–12.

### Task 8: Update GraphQL schemas (all `.graphqls` files)
- **`schema.graphqls`:** add `scalar Date`; remove `player(id: ID!): Player` query; remove `updatePlayer` mutation.
- **`user.graphqls`:**
  - Remove `User.player: Player!` and `CurrentUser.player: Player!`.
  - Add biometric fields to `User`: `birthDate: Date`, `age: Int`, `height: Float`, `weight: Float` (all nullable; doc-comment visibility semantics).
  - Add biometric fields to `CurrentUser`: `birthDate: Date`, `age: Int`, `height: Float`, `weight: Float`, `athleticProfileVisibility: AthleticProfileVisibility!` (no visibility gate — owner always sees own data).
  - Add `enum AthleticProfileVisibility { PUBLIC FOLLOWERS_ONLY PRIVATE }`.
  - Add `input UpdateAthleticProfileInput { birthDate: Date, height: Float, weight: Float, athleticProfileVisibility: AthleticProfileVisibility }`.
  - Add `type UpdateAthleticProfileResponse { user: CurrentUser! }`.
  - Add `union UpdateAthleticProfileResult = UpdateAthleticProfileResponse | UserNotFoundError` — **must be two members** (SDL requires ≥2; do not replicate the single-member pattern from `UpdateUserResult`/`UpdatePlayerResult`).
  - Add `updateAthleticProfile(input: UpdateAthleticProfileInput!): UpdateAthleticProfileResult!` mutation.
- **`game.graphqls`:**
  - `TeamInstance.players: [Player!]!` → `TeamInstance.roster: [User!]!`.
  - Add `TeamInstance.guests: [GuestParticipant!]!`.
  - `TeamInstance.name` → `String` (nullable).
  - `IndividualParticipant.player: Player!` → `IndividualParticipant.participant: IndividualParticipantWho!`.
  - Add `union IndividualParticipantWho = User | GuestParticipant`.
  - Add doc comment on `IndividualParticipant.participant`: *"The participant — either a registered user or a named guest. Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant."*
  - Add `type GuestParticipant implements Node { id: ID! displayName: String! addedBy: User! }`.
  - Rename `ViewerFollowingPlayers` → `ViewerFollowingUsers`; `nodes: [User!]!`; **drop `totalCount`** (CLAUDE.md prohibits on Connection-shape types). Document the 10-node server cap on `Game.viewerFollowingUsers`.
  - Rename `Game.viewerFollowingPlayers` → `Game.viewerFollowingUsers`.
  - Rename all `AddPlayerToTeamInstance` / `RemovePlayerFromTeamInstance` mutations, input types, and response types to use `User`.
  - Rename all `playerId`/`playerIds` arguments → `userId`/`userIds` (including `AddIndividualParticipantInput`, `AddIndividualParticipantsInput`, and **`GameFilterInput.playerId` → `userId`** — easy to miss).
  - Doc-comment on `AddIndividualParticipantInput`: *"Adds a registered user. Guest individual participants are materialized by the leagues module from `OccurrenceRsvp` — no direct core mutation for v1."*
- **`statistics.graphqls`:**
  - All 10 stat types: `player: Player!` → `user: User!`.
  - All `*StatsFilterInput.playerIds` → `userIds`.
  - All `Save*StatsInput.playerId` / `Save*StatsData.playerId` → `userId`.
- **`errors.graphqls`:**
  - Delete `PlayerNotFoundError`.
  - Replace `PlayerNotFoundError` references in all 6+ result unions with existing `UserNotFoundError`.
  - Accept v1 limitation: `UserNotFoundError.userId` is singular (no `userIds`). Bulk mutations that fail on multiple unknown users report only the first. If a consumer later needs the full list, introduce a separate `UsersNotFoundError`. Add a one-line schema comment next to bulk-mutation result unions noting this.
- **Verification:** `grep -rn 'player\|Player' src/main/resources/graphql/` returns zero structural hits (excluding the word "placeholder" which is a separate leagues concept).

### Task 9: Rewire `GameParticipantService` + `GameParticipantController`
- Replace `PlayerRepository` with `PlaygroundUserRepository` injection.
- Replace every `player.getPlaygroundUser().getId()` with `userId` directly (removes the double hop that the `Player` indirection required).
- Update controller arguments: `playerId` → `userId`, `playerIds` → `userIds`.
- Update `GameVisibilityAttributeMaps` — replace player references with user references.

### Task 10: Rewire `FollowingActivityFeed` + `GameNotificationListener`
- Replace `Player` references with `PlaygroundUser`.
- Rename `ViewerFollowingPlayersResult` → `ViewerFollowingUsersResult` (DTO).
- Update `Game.viewerFollowingPlayers` resolver → `Game.viewerFollowingUsers` in its controller.

### Task 11: Rewire Statistic Services (AbstractStatisticService + 10 impls)
- Replace `PlayerRepository` with `PlaygroundUserRepository`.
- Rename `player` local variables, method params, and DTO fields to `user` throughout.

### Task 12: Rewire Statistic Controllers (AbstractStatisticController + 10 controllers)
- Replace `Player` references in `@SchemaMapping` / `@BatchMapping` return types.
- Rename `playerIds` arguments → `userIds`.

### Task 13: Add `updateAthleticProfile` mutation + biometric visibility resolvers
- `UserController` (or equivalent) gains `updateAthleticProfile(UpdateAthleticProfileInput): UpdateAthleticProfileResult`.
- Return the two-member union — success path → `UpdateAthleticProfileResponse`, unknown user → `UserNotFoundError`.
- `User.birthDate/age/height/weight` resolvers: null when viewer is blocked, when `athleticProfileVisibility = PRIVATE`, or when `FOLLOWERS_ONLY` and viewer is not a follower.
- `CurrentUser.birthDate/age/height/weight` resolvers: no visibility gate; owner always sees own data.
- `User.age` / `CurrentUser.age` computed: `Period.between(birthDate, LocalDate.now()).getYears()`. Null when `birthDate` null (both paths) or when visibility hides `birthDate` (User path only).

### Task 14: Fix tests
- Remove `Player` factory methods and `PLAYER_*_ID` constants from `TestConstants`.
- Delete Player-specific test files (unit + integration).
- Update `GameParticipant`, statistic, and integration tests to use `userId` paths.
- Remove `getPlayerIdForUser(tester)` from `AbstractIntegrationTest`; callers switch to `getCurrentUserId(tester)`.
- Add new integration coverage:
  - `updateAthleticProfile` mutation — happy path + `UserNotFoundError` arm.
  - Biometric visibility matrix (self, follower, non-follower, blocked × PRIVATE, FOLLOWERS_ONLY, PUBLIC).
  - `User.age` null cases (null birthDate, privacy-hidden).
- Run full test suite.

### Task 15: Format + final verification
- `./gradlew spotlessApply`
- `./gradlew test` — green.
- `grep -rn "core\.domain\.Player" src/main/java/` → 0 hits.
- `grep -rn "player\|Player" src/main/resources/graphql/` → 0 hits (excluding "placeholder").
- `grep -rn "PlayerRepository\|PlayerService" src/main/java/` → 0 hits.
- App starts clean on `local` profile against a recreated dev DB.
- Cerbos policy bundle loads (no `player.yaml`).

---

## Files to DELETE (9)
- `src/main/java/com/wilton/playground/core/domain/Player.java`
- `src/main/java/com/wilton/playground/core/repository/PlayerRepository.java`
- `src/main/java/com/wilton/playground/core/service/PlayerService.java`
- `src/main/java/com/wilton/playground/core/service/impl/PlayerServiceImpl.java`
- `src/main/java/com/wilton/playground/core/controller/PlayerController.java`
- `src/main/java/com/wilton/playground/core/controller/converter/PlayerToPlayerGraphQLDto.java`
- `src/main/java/com/wilton/playground/core/listener/PlayerAutoCreationListener.java`
- `src/main/resources/graphql/player.graphqls`
- `cerbos/policies/player.yaml`

## Files to CREATE (4)
- `src/main/java/com/wilton/playground/common/shared/AthleticProfileVisibility.java`
- `src/main/java/com/wilton/playground/core/domain/GuestParticipant.java`
- `src/main/java/com/wilton/playground/core/repository/GuestParticipantRepository.java`
- `src/main/java/com/wilton/playground/configuration/DateScalar.java` (or the project's conventional scalar config path)

## Files to MODIFY (~35)
- `src/main/resources/db/migration/V1__initial_schema.sql`
- `src/main/resources/graphql/schema.graphqls`
- `src/main/resources/graphql/user.graphqls`
- `src/main/resources/graphql/game.graphqls`
- `src/main/resources/graphql/statistics.graphqls`
- `src/main/resources/graphql/errors.graphqls`
- `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`
- `src/main/java/com/wilton/playground/core/domain/IndividualParticipant.java`
- `src/main/java/com/wilton/playground/core/domain/TeamInstance.java`
- `src/main/java/com/wilton/playground/statistic/domain/AbstractStatistic.java`
- `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`
- `src/main/java/com/wilton/playground/core/service/GameParticipantService.java`
- `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`
- `src/main/java/com/wilton/playground/core/security/GameVisibilityAttributeMaps.java`
- `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`
- `src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java`
- `src/main/java/com/wilton/playground/core/service/dto/ViewerFollowingPlayersResult.java` (rename → `ViewerFollowingUsersResult`)
- `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`
- `src/main/java/com/wilton/playground/statistic/controller/AbstractStatisticController.java`
- 10× sport-specific stat service impls
- 10× sport-specific stat controllers
- Test files: `TestConstants`, unit tests, integration tests, `AbstractIntegrationTest`
