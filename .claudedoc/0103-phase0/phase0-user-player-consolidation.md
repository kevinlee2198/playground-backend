# User / Player Model Consolidation RFC

**Date:** 2026-04-17 (v2 — post round-2 review)
**Status:** Draft — Phase-0 prerequisite for leagues work
**Type:** Backend refactor RFC (no new product features)
**Motivation:** Remove the `core.Player` entity; fold its contents into `PlaygroundUser`; rewire game-participant and statistic FKs. Enables the `league.LeaguePlayer` concept (distinct: league-scoped roster entry with placeholder support) to own the "Player" name unambiguously. Independent of leagues feature rollout, but ships before leagues PRs so the rename doesn't churn through weeks of implementation.

## Summary

- Delete `core.Player` entity. It is a 4-field wrapper over `PlaygroundUser` (age/height/weight + 1:1 FK) that fails every entity-justification test: no distinct lifecycle, no invariant, mandatory 1:1, auto-created on user signup, imports User directly.
- Note: **this RFC only deletes `core.Player`**. The new `league.LeaguePlayer` (league-scoped roster entry with placeholder support) is defined in the leagues requirements doc (`../0102-leagues/requirements.md` §3.8) and is introduced by the leagues module work, not by this RFC. After this RFC lands, "Player" in the codebase unambiguously means `league.LeaguePlayer` or `league.GroupPlayer` — the name collision is resolved.
- Fold `birthDate`, `height`, `weight` into `PlaygroundUser`. Store `birthDate: LocalDate?` not `age: Int?` — age derived in resolver.
- Introduce a global athletic-profile visibility model: `User.athleticProfileVisibility` (`PUBLIC | FOLLOWERS_ONLY | PRIVATE`), default `PRIVATE`. Per-league override is out of scope for v1 (leagues requirements cut `LeagueProfileVisibility` — biometric visibility is global-only).
- Rewire all `player_id` FKs to `user_id`:
  - `individual_participant.player_id` becomes `individual_participant.user_id` **plus** a nullable `guest_participant_id` (XOR CHECK constraint)
  - `team_player` table (the actual V1 name) is replaced by `team_instance_members` (users) + new `team_instance_guests` (guests)
  - All 10 `*_stats.player_id` columns become `*_stats.user_id`; constraint and index names renamed accordingly
- Support guest `IndividualParticipant`s at the schema level (Maya brings a friend to a singles racquet match). Column + FK exist; **no core-module mutation creates a guest IndividualParticipant in v1** — guests are populated exclusively by the leagues module's `createGameFromSeriesOccurrence` flow (per leagues requirements §5.5).
- Introduce `core.GuestParticipant` entity (owned by `core`, built here for core-module use; consumed by leagues).
- Delete `PlayerAutoCreationListener` (nothing to auto-create). Audit all `user.getPlayer()` / `findByPlaygroundUserId` call sites and rewire.
- **Relax `team_instance.name` to nullable.** Casual pickup teams are picked at game time and don't need a name — "Red vs Blue" is a template artifact, not universal. When null, frontend renders by color/order. Required only when the game is part of a League or when an admin explicitly provides one.
- **Register `Date` GraphQL scalar** (`LocalDate`) using `ExtendedScalars.localDate()` — currently missing; required for `birthDate` and several leagues-module fields.

Per CLAUDE.md, nothing consumes the database or the GraphQL API yet, so the migration is a **direct edit of `V1__initial_schema.sql`** (not a separate data-migration Flyway file). No cross-version compatibility shims, no `UPDATE ... FROM player p` migration steps — V1 is rewritten to its final shape and applied against a fresh dev database.

---

## Why delete `core.Player`

Apply the entity-justification test:

| Test | `core.Player` |
|---|---|
| Distinct lifecycle from parent? | No — auto-created on User signup via `PlayerAutoCreationListener`, never transferred, never versioned. |
| Invariant the parent cannot enforce? | No — fields are `age`, `height`, `weight`, all nullable on a nullable parent field set. |
| Multiple parents / shared ownership? | No — `@OneToOne @NotNull` to PlaygroundUser. Mandatory 1:1. |
| Behavioral richness? | No — service methods are `findById`, `findByPlaygroundUserId`, `setAge`, `setHeight`, `setWeight`. Pure field updates. |
| Bounded-context separation? | No — `Player` imports `PlaygroundUser` directly; cannot exist without it. |

Additional evidence:
- GraphQL `Player` type is 4 fields: `age`, `height`, `weight`, `user` — the first three are User decorators, the last is a round-trip back to User.
- `PlayerController` has one mutation: `updatePlayer(age?, height?, weight?)` — identical semantics to an `updateUser` with three fields.
- Naming collision with the new `league.LeaguePlayer`. Two "Player" concepts in one codebase is a permanent cognitive-load bug factory.

---

## Changes

### 1. `PlaygroundUser` entity

Add four columns:

```java
@Column(name = "birth_date")
private LocalDate birthDate;

@Column(name = "height_cm")
private Float height;  // centimeters

@Column(name = "weight_kg")
private Float weight;  // kilograms

@Column(name = "athletic_profile_visibility", nullable = false)
@Enumerated(EnumType.STRING)
private AthleticProfileVisibility athleticProfileVisibility = AthleticProfileVisibility.PRIVATE;
```

Enum (lives in `common.shared` for cross-module use):

```java
public enum AthleticProfileVisibility {
    PUBLIC,
    FOLLOWERS_ONLY,
    PRIVATE
}
```

Getters for nullable fields return `Optional<T>` per CLAUDE.md convention.

### 2. GraphQL schema updates

**`schema.graphqls`:**

```graphql
scalar Date   # new — ExtendedScalars.localDate()
```

Remove `player(id: ID!): Player` query and `updatePlayer` mutation.

**`user.graphqls`:**

```graphql
type User implements Node {
  # ... existing fields ...

  """Null when the viewer doesn't have visibility per the profile's privacy settings."""
  birthDate: Date
  """Computed from birthDate. Null when birthDate is null or visibility hides it."""
  age: Int
  """Centimeters. Null when hidden by privacy settings."""
  height: Float
  """Kilograms. Null when hidden by privacy settings."""
  weight: Float
}

type CurrentUser implements Node {
  # ... existing fields ...

  athleticProfileVisibility: AthleticProfileVisibility!
  birthDate: Date
  """Computed from birthDate. Null when birthDate is not set. No visibility gate — owner always sees own data."""
  age: Int
  height: Float
  weight: Float
}

enum AthleticProfileVisibility {
  PUBLIC
  FOLLOWERS_ONLY
  PRIVATE
}

input UpdateAthleticProfileInput {
  birthDate: Date
  height: Float
  weight: Float
  athleticProfileVisibility: AthleticProfileVisibility
}

type UpdateAthleticProfileResponse {
  user: CurrentUser!
}

# Two-member union — GraphQL SDL requires ≥2 members.
union UpdateAthleticProfileResult = UpdateAthleticProfileResponse | UserNotFoundError

extend type Mutation {
  updateAthleticProfile(input: UpdateAthleticProfileInput!): UpdateAthleticProfileResult!
}
```

**Visibility resolver logic** for User biometric fields:

```
visible when:
  - viewer is the user themselves (CurrentUser path — no gate), OR
  - viewer is not blocked AND:
    - subject.athleticProfileVisibility = PUBLIC, OR
    - subject.athleticProfileVisibility = FOLLOWERS_ONLY and viewer follows subject
```

`User.age` is derived: `Period.between(birthDate, LocalDate.now()).getYears()` when birthDate is visible.

**Delete from schema:**
- `Player` type (all usages)
- `UpdatePlayerInput`, `UpdatePlayerResponse`, `UpdatePlayerResult`
- `updatePlayer` mutation
- `User.player`, `CurrentUser.player` fields
- `player(id: ID!): Player` query
- `PlayerNotFoundError` (replace references in unions with existing `UserNotFoundError`)
- `player.graphqls` file

### 3. `IndividualParticipant` rewire

Current entity has `@ManyToOne Player player`. Replace with:

```java
@Column(name = "user_id")
private Long userId;  // nullable

@Column(name = "guest_participant_id")
private Long guestParticipantId;  // nullable; XOR with userId enforced by CHECK
```

Prefer storing IDs as `Long` (not `@ManyToOne` associations) to avoid accidentally eager-loading User/Guest on every read; batch-load via `@BatchMapping` resolvers.

**New entity** — `core.domain.GuestParticipant`:

```java
@Entity
@Table(name = "guest_participant")
public class GuestParticipant extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "guest_participant_seq")
    @SequenceGenerator(name = "guest_participant_seq", sequenceName = "guest_participant_seq", allocationSize = 50)
    private Long id;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "added_by_user_id", nullable = false)
    private Long addedByUserId;
}
```

**Lifecycle** (v1): `GuestParticipant` rows are created only by the leagues module at `createGameFromSeriesOccurrence` time (leagues requirements §5.5), stamped from free-text `OccurrenceRsvp.guestName`. No core-module mutation creates a guest `IndividualParticipant` in v1 — "Maya brings a friend" works by creating a `GameSeries` occurrence with a guest RSVP, then materializing the game. A future `addGuestIndividualParticipant` core mutation is explicitly out of scope for v1.

**GraphQL changes:**

```graphql
type IndividualParticipant implements Node & GameParticipant {
  id: ID!
  game: Game!
  """
  The participant — either a registered user or a named guest.
  Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
  """
  participant: IndividualParticipantWho!
}

union IndividualParticipantWho = User | GuestParticipant

type GuestParticipant implements Node {
  id: ID!
  displayName: String!
  addedBy: User!
}
```

`AddIndividualParticipantInput` / `AddIndividualParticipantsInput`: rename `playerId`/`playerIds` to `userId`/`userIds`. Document on the input type: *"Adds a registered user. Guest individual participants are materialized by the leagues module from `OccurrenceRsvp` — no direct core mutation for v1."*

### 4. `TeamInstance` roster rewire + nullable `name`

**Nullable `name`:** `team_instance.name NOT NULL` is dropped. Casual groups (leagues `Group` aggregate) materialize games from pickup series where teams are ad-hoc and unnamed. For `League`-scoped games, the service layer enforces non-null via `sourceTeamId`'s template snapshot — the column itself stays relaxed at the DB level.

JPA change in `TeamInstance`:
```java
@Column(name = "name")  // drop nullable = false
private String name;

public Optional<String> getName() { return Optional.ofNullable(name); }
```

**Sort-order audit:** grep for `ORDER BY name` / `Sort.by("name")` touching `team_instance`. Any caller relying on deterministic team ordering by name must add `NULLS LAST` (SQL) or a nullable-safe comparator (JPA) — otherwise null-named rows sort unpredictably. Existing `team_instance_game_name_id_idx` still supports the common `WHERE game_id = ?` prefix scan; no index change required.

**Roster rewire:** `team_player(team_id, player_id)` (actual V1 name) is **replaced** by two new join tables. Per CLAUDE.md V1-edit model, this is a text edit to V1 — no ALTER or data-migration SQL.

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

Constraint names follow V1's verbose pattern (`fk_<table>_<ref>`), not abbreviations.

**GraphQL `TeamInstance` changes:**

```graphql
type TeamInstance implements Node & GameParticipant {
  id: ID!
  game: Game!
  name: String           # nullable
  color: String
  sourceTeamId: ID

  # Renamed from `players: [Player!]!`; `members` is avoided because
  # it collides with Game.members and ChatRoom.members.
  roster: [User!]!
  guests: [GuestParticipant!]!
}
```

Java-side: `TeamInstance.getRoster(): Set<PlaygroundUser>` (was `getPlayers(): Set<Player>`).

### 5. Statistics FK rewire

All 10 sport-stat tables drop `player_id` and gain `user_id` (FK → `playground_user`, `ON DELETE CASCADE`). Every associated index, unique constraint, and FK name is renamed to use `_user_` instead of `_player_`. Exact current V1 names:

| Table | Current UNIQUE constraint | New UNIQUE name | Current index | New index |
|---|---|---|---|---|
| `basketball_stats` | `basketball_stats_player_game_uq` | `basketball_stats_user_game_uq` | `basketball_stats_player_id_idx` | `basketball_stats_user_id_idx` |
| `tennis_stats` | `uq_tennis_player_game` | `uq_tennis_user_game` | `tennis_stats_player_id_idx` | `tennis_stats_user_id_idx` |
| `volleyball_stats` | `uq_volleyball_stats_player_game` | `uq_volleyball_stats_user_game` | `volleyball_player_id_idx` | `volleyball_user_id_idx` |
| `football_offensive_stats` | `uq_football_offensive_player_game` | `uq_football_offensive_user_game` | `football_offensive_player_id_idx` | `football_offensive_user_id_idx` |
| `football_defensive_stats` | `uq_football_defensive_player_game` | `uq_football_defensive_user_game` | `football_defensive_player_id_idx` | `football_defensive_user_id_idx` |
| `football_special_teams_stats` | `uq_football_special_teams_player_game` | `uq_football_special_teams_user_game` | `football_special_teams_player_id_idx` | `football_special_teams_user_id_idx` |
| `baseball_batting_stats` | `baseball_batting_stats_player_game_uq` | `baseball_batting_stats_user_game_uq` | `baseball_batting_stats_player_id_idx` | `baseball_batting_stats_user_id_idx` |
| `baseball_pitching_stats` | `baseball_pitching_stats_player_game_uq` | `baseball_pitching_stats_user_game_uq` | `baseball_pitching_stats_player_id_idx` | `baseball_pitching_stats_user_id_idx` |
| `baseball_fielding_stats` | `baseball_fielding_stats_player_game_uq` | `baseball_fielding_stats_user_game_uq` | `baseball_fielding_stats_player_id_idx` | `baseball_fielding_stats_user_id_idx` |
| paddle-sport stats (line 419 of V1) | current `uq_<pad>_player_game` | `uq_<pad>_user_game` | `<pad>_player_id_idx` | `<pad>_user_id_idx` |

FK naming follows the same `_user` substitution. Example: `fk_basketball_stats_player` → `fk_basketball_stats_user` (referencing `playground_user`).

For v1, stats remain **User-only** — guests do not persist stats (leagues requirements §D9a defers this). If a future requirement lands, add a nullable `guest_participant_id` column mirroring `individual_participant`.

**GraphQL stat types:**

```graphql
type BasketballStats implements Node {
  id: ID!
  user: User!   # was: player: Player!
  game: Game!
  # ... existing stat fields ...
}
```

Repeat for every sport. `*StatsFilterInput.playerIds` → `userIds`. `Save*StatsInput.playerId` / `Save*StatsData.playerId` → `userId`.

### 6. `individual_participant` rewire

Drop `player_id`; add `user_id BIGINT NULL`, `guest_participant_id BIGINT NULL`. Replace the single unique constraint with two partial unique indexes and add a CHECK constraint:

```sql
-- Drop old player-based constraint + index (from V1 text, not ALTER).
-- CONSTRAINT player_game_ux UNIQUE (game_id, player_id),
-- CREATE INDEX individual_participant_player_id_idx ON individual_participant (player_id);

-- New:
CREATE UNIQUE INDEX individual_participant_game_user_uq
    ON individual_participant (game_id, user_id)
    WHERE user_id IS NOT NULL;

CREATE UNIQUE INDEX individual_participant_game_guest_uq
    ON individual_participant (game_id, guest_participant_id)
    WHERE guest_participant_id IS NOT NULL;

CREATE INDEX individual_participant_user_id_idx
    ON individual_participant (user_id)
    WHERE user_id IS NOT NULL;

CREATE INDEX individual_participant_guest_id_idx
    ON individual_participant (guest_participant_id)
    WHERE guest_participant_id IS NOT NULL;

ALTER TABLE individual_participant
    ADD CONSTRAINT individual_participant_user_xor_guest
    CHECK ((user_id IS NOT NULL AND guest_participant_id IS NULL)
        OR (user_id IS NULL AND guest_participant_id IS NOT NULL));
```

(In the V1 edit, the `ALTER TABLE` becomes the constraint defined inline in `CREATE TABLE`; the `CREATE INDEX` lines live just after the table definition as the rest of V1 does.)

FKs: `fk_individual_participant_player` → `fk_individual_participant_user` (→ `playground_user`, `ON DELETE CASCADE`) + new `fk_individual_participant_guest_participant` (→ `guest_participant`, `ON DELETE CASCADE`).

### 7. `ViewerFollowingUsers` rename

`game.graphqls` has `ViewerFollowingPlayers` with `nodes: [Player!]!` and `totalCount: Int!`. Rename to `ViewerFollowingUsers` with `nodes: [User!]!`, **drop `totalCount`** per CLAUDE.md ("Do not add `totalCount` to Connection-shape types"). The 10-node server cap stays as a runtime enforcement, documented on `Game.viewerFollowingUsers` via field doc comment. Also rename `Game.viewerFollowingPlayers` → `Game.viewerFollowingUsers`.

Java: `ViewerFollowingPlayersResult` → `ViewerFollowingUsersResult`.

### 8. `PlayerAutoCreationListener` removal + call-site audit

Before deleting the listener, grep for `getPlayer`, `findByPlaygroundUserId`, `PlayerRepository`, `PlayerService` references. Each call site falls into one of:
- **Direct User field access now** — `player.getAge()` becomes `user.getBirthDate()` + resolver (age derived).
- **Deleted entirely** — the `Player` indirection served no purpose. Drop the call.
- **Repoint to `GameParticipantService` or `UserService`** — participant logic that used Player as a lookup key.

Known call sites (from exploration):
- `PlayerController`, `PlayerServiceImpl`/`PlayerService`, `PlayerToPlayerGraphQLDto`, `PlayerAutoCreationListener` — delete entire file.
- `GameParticipantController` — `playerId` args become `userId`.
- `GameParticipantServiceImpl` — ~10 occurrences; each `player.getPlaygroundUser().getId()` becomes `userId` directly.
- `FollowingActivityFeedServiceImpl` — rewire, rename `ViewerFollowingPlayersResult`.
- `GameNotificationListener` — rewire Player references.
- Statistic services + controllers (10 sports each) — rewire.

### 9. Cerbos cleanup

Delete `cerbos/policies/player.yaml`. Everything it covered is now handled by the existing `playground_user` policy or the GraphQL-layer privacy resolver.

### 10. Flyway: V1 edit (not migration)

Per CLAUDE.md, "always add changes to the V1 flyway" — this work is a direct rewrite of `V1__initial_schema.sql`, not a new Vn migration. There is no in-place `UPDATE ... FROM player p` step, no pre-constraint data-validation guard, no temporary nullability toggle — V1 is edited to its final shape and the dev database is recreated from scratch.

Concrete edits to V1:

1. **Sequences:** delete `CREATE SEQUENCE player_seq`; add `CREATE SEQUENCE guest_participant_seq START WITH 1 INCREMENT BY 50 CACHE 50`.
2. **`playground_user`:** add `birth_date DATE`, `height_cm REAL`, `weight_kg REAL`, `athletic_profile_visibility TEXT NOT NULL DEFAULT 'PRIVATE'`. Add CHECK constraint `athletic_profile_visibility IN ('PUBLIC','FOLLOWERS_ONLY','PRIVATE')` (V1 uses TEXT+CHECK for enums, not PG enum types).
3. **`player` table + `player_seq`:** delete entirely.
4. **`guest_participant`:** add table (fields per §3 above), sequence referenced by generator.
5. **`team_player`:** delete entirely. Replace with `team_instance_members` + `team_instance_guests` (DDL in §4).
6. **`individual_participant`:** rewrite column list (drop `player_id`, add `user_id NULL` + `guest_participant_id NULL`), rewrite constraints/indexes per §6, update FKs.
7. **All 10 stat tables:** in each `CREATE TABLE`, rename `player_id` → `user_id`; update UNIQUE constraint names, index names, FK names per §5 table; FKs now reference `playground_user (id)` not `player (id)`.
8. **`team_instance`:** drop `NOT NULL` from `name` column.

No other Flyway files are touched. The leagues module will own V2 (per leagues implementation plan).

---

## Privacy posture

Default `athleticProfileVisibility = PRIVATE` means **biometrics are hidden by default**. Since nothing currently consumes the API, there are no existing users with pre-set visibility — the default applies to everyone from day 1. This is a harder default than what pre-Phase-0 `Player` offered (biometrics visible to any non-blocked viewer), which is a deliberate privacy hardening.

---

## Testing

- Integration test: create a User, set biometrics, verify visibility to blocked / follower / public viewers matches the expected matrix.
- Integration test: leagues-module materialization creates an `IndividualParticipant` with a `guest_participant_id`; verify the `IndividualParticipantWho` union resolves both `User` and `GuestParticipant` arms correctly. (This test lives in the leagues test suite; mentioned here only for traceability.)
- Unit test: `User.age` resolver returns null for null birthDate and for privacy-hidden birthDate.
- Unit test: `CurrentUser.age` resolver returns the derived age even when `athleticProfileVisibility = PRIVATE` (owner always sees own data).
- Unit test: visibility resolver matrix (self / follower / public / blocked × PRIVATE / FOLLOWERS_ONLY / PUBLIC).
- Boot test: Spring Boot starts clean on the local profile with the rewritten V1.

---

## Risks

- **Missed call site to `Player`.** Mitigated by explicit grep-based audit pre-merge and compile-time errors after entity deletion.
- **Private-by-default surprise.** Intentional; documented above. Frontend owns any re-opt-in UI.
- **Sort-order regression on `team_instance.name`.** Mitigated by the §4 audit step.
- **Scalar registration order.** `Date` scalar must be registered before any schema referencing it loads — ensure the scalar config bean is in a package scanned by the GraphQL auto-config.

## Rollout

- Single PR titled `refactor: consolidate user/player model (Phase 0 for leagues)`.
- Dev database recreated from rewritten V1 (no production data exists).
- Frontend (playground-web-client) updated in lockstep for any `User.player` / `Player` references.
- Leagues module work (`../0102-leagues/implementation-plan.md`) starts after this lands.
