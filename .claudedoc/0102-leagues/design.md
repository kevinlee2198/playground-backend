# Leagues Backend — Design Doc

**Date:** 2026-04-16
**Status:** Draft
**References:**
- Requirements: `requirements.md` (v4, this directory)
- Phase 0 prerequisite: `../0103-phase0/phase0-user-player-consolidation.md`
- Project conventions: `../../CLAUDE.md`

**Scope:** concrete design for the `league` Spring Modulith module implementing requirements v4: DDL, JPA entities, repositories, service layer, GraphQL schema, Cerbos policies, event wiring, Quartz jobs, iCal endpoints, test strategy. Assumes Phase 0 has shipped (`core.Player` deleted; `PlaygroundUser` carries biometrics; `GuestParticipant` exists in `core`).

---

## 1. Module Structure

New `com.wilton.playground.league` module. Sub-package layout:

```
league/
├── shared/                  Invitation, InviteLink, SlugGenerationService, principal-attrs
│   ├── domain/
│   ├── repository/
│   ├── service/
│   │   └── impl/
│   ├── controller/
│   │   ├── converter/
│   │   └── dto/
│   └── event/
├── competition/             Organization, League, Season, LeagueTeam, LeaguePlayer,
│   │                        schedule, GameResult, standings
│   ├── domain/
│   ├── repository/
│   ├── service/
│   │   └── impl/
│   ├── controller/
│   │   ├── converter/
│   │   └── dto/
│   └── event/
├── casual/                  Group, GameSeries, OccurrenceRsvp, StandingRsvp
│   ├── domain/
│   ├── repository/
│   ├── service/
│   │   └── impl/
│   ├── controller/
│   │   ├── converter/
│   │   └── dto/
│   ├── rrule/               Narrow-subset RRULE parser + occurrence expander
│   └── event/
├── ical/                    REST controllers + iCalendar serializer
├── job/                     Quartz jobs (cross-subpackage)
├── listener/                NotificationFanoutListener (cross-subpackage)
├── security/                Cerbos resource translators + principal attribute contributor
├── exception/
└── package-info.java        @ApplicationModule(displayName = "League")
```

**Boundary rules:**
- `competition/` and `casual/` do not import from each other.
- `shared/` is imported by both but does not import either.
- `listener/` and `job/` may import from all three sub-packages (they're orchestration).
- `ical/` imports from `competition/` and `casual/` service interfaces only, never domain.
- Spring Modulith enforces that `league` only exports types declared in `api/` or annotated (lean by default; expand as needed).

**Dependencies on other modules:**
- `core` — reads `Game`, `TeamInstance`, sport-specific `*TeamMetadata`; calls `ParticipantMetadataService`, `GameParticipantService`, new `GameOutcomeService`.
- `user` — reads `PlaygroundUser`; new `User.icalToken` column added by Phase 0 or inline.
- `notification` — reads/writes `ChatRoom`, `ChatRoomMember`; publishes `Notification` via its public API. Two new `ChatRoom` subclasses (`LeagueChatRoom`, `CasualGroupChatRoom`) live in `notification.domain`.
- `common` — `AbstractAuditingEntity`, `SecurityUtil`, `Scrollable`, `PlaygroundPrincipal`, exceptions.
- `statistic` — no direct dependency; winner derivation reads `core.sport.*TeamMetadata` via `GameOutcomeService`.

---

## 2. Database Schema

All leagues DDL is appended directly to the existing `V1__initial_schema.sql` (per CLAUDE.md: "always add changes to the V1 flyway" — the app has no consumers, so we edit V1 rather than chain forward-only migrations). Order respects FK dependencies.

### 2.1 Sequences

Standard pattern: `CREATE SEQUENCE <table>_seq START WITH 1 INCREMENT BY 50 CACHE 50`. One per entity table. Matches existing codebase (`allocationSize = 50`).

All tables use surrogate `id BIGINT` keys. `occurrence_rsvp` has a surrogate id plus a unique index on `(series_id, local_occurrence_date, user_id)` to enforce one RSVP per user per occurrence.

### 2.2 `organization`

```sql
CREATE SEQUENCE organization_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE organization (
    id                     BIGINT PRIMARY KEY,
    slug                   TEXT NOT NULL UNIQUE,
    name                   TEXT NOT NULL,
    description            TEXT,
    logo_resource_id       BIGINT,
    created_by_id          BIGINT NOT NULL REFERENCES playground_user(id),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX organization_slug_idx ON organization(slug);
```

### 2.3 `organization_admin`

```sql
CREATE SEQUENCE organization_admin_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE organization_admin (
    id                     BIGINT PRIMARY KEY,
    organization_id        BIGINT NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    invited_by_id          BIGINT REFERENCES playground_user(id),
    accepted_at            TIMESTAMPTZ,
    departed_at            TIMESTAMPTZ,
    departure_reason       VARCHAR(20),  -- LEFT | REMOVED
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX organization_admin_active_uidx
    ON organization_admin(organization_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX organization_admin_user_idx ON organization_admin(user_id);
```

### 2.4 `league`

```sql
CREATE SEQUENCE league_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE league (
    id                     BIGINT PRIMARY KEY,
    organization_id        BIGINT NOT NULL REFERENCES organization(id) ON DELETE RESTRICT,
    slug                   TEXT NOT NULL,
    name                   TEXT NOT NULL,
    sport_type             VARCHAR(40) NOT NULL,
    sport_subtype          VARCHAR(40),
    description            TEXT,
    visibility             VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',  -- PUBLIC | UNLISTED
    status                 VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | ARCHIVED
    timezone               VARCHAR(60) NOT NULL,
    chat_room_id           BIGINT NOT NULL UNIQUE REFERENCES chat_room(id) ON DELETE RESTRICT,
    logo_resource_id       BIGINT,
    created_by_id          BIGINT NOT NULL REFERENCES playground_user(id),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX league_slug_in_org_uidx ON league(organization_id, slug);
CREATE INDEX league_sport_idx ON league(sport_type);
CREATE INDEX league_status_idx ON league(status) WHERE status = 'ACTIVE';
```

### 2.5 `league_membership`

```sql
CREATE SEQUENCE league_membership_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE league_membership (
    id                     BIGINT PRIMARY KEY,
    league_id              BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    role                   VARCHAR(20) NOT NULL,  -- ADMIN | MEMBER
    invited_by_id          BIGINT REFERENCES playground_user(id),
    accepted_at            TIMESTAMPTZ,
    departed_at            TIMESTAMPTZ,
    departure_reason       VARCHAR(20),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX league_membership_active_uidx
    ON league_membership(league_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX league_membership_user_idx ON league_membership(user_id);
```

### 2.6 `season`

```sql
CREATE SEQUENCE season_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE season (
    id                     BIGINT PRIMARY KEY,
    league_id              BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    name                   TEXT NOT NULL,
    status                 VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | COMPLETED
    start_date             DATE,
    end_date               DATE,
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT season_dates_order CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);

CREATE INDEX season_league_idx ON season(league_id);
CREATE INDEX season_end_date_idx ON season(end_date) WHERE status = 'ACTIVE';
```

### 2.7 `league_team` and `league_team_roster`

```sql
CREATE SEQUENCE league_team_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE league_team (
    id                     BIGINT PRIMARY KEY,
    season_id              BIGINT NOT NULL REFERENCES season(id) ON DELETE CASCADE,
    name                   TEXT NOT NULL,
    color                  VARCHAR(9),  -- hex including optional alpha
    captain_user_id        BIGINT REFERENCES playground_user(id),
    archived_at            TIMESTAMPTZ,
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX league_team_season_idx ON league_team(season_id);
CREATE INDEX league_team_captain_idx ON league_team(captain_user_id) WHERE captain_user_id IS NOT NULL;

CREATE SEQUENCE league_team_roster_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE league_team_roster (
    id                     BIGINT PRIMARY KEY,
    team_id                BIGINT NOT NULL REFERENCES league_team(id) ON DELETE CASCADE,
    player_id              BIGINT NOT NULL REFERENCES league_player(id) ON DELETE CASCADE,
    added_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    removed_at             TIMESTAMPTZ,
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX league_team_roster_active_uidx
    ON league_team_roster(team_id, player_id) WHERE removed_at IS NULL;
CREATE INDEX league_team_roster_player_idx ON league_team_roster(player_id);
```

Captain integrity (captain must be rostered on the team) enforced at service layer, verified by integration tests.

### 2.8 `league_player`

```sql
CREATE SEQUENCE league_player_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE league_player (
    id                     BIGINT PRIMARY KEY,
    league_id              BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    user_id                BIGINT REFERENCES playground_user(id),  -- NULL = placeholder
    display_name           TEXT NOT NULL,
    status                 VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | REMOVED
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX league_player_user_active_uidx
    ON league_player(league_id, user_id) WHERE user_id IS NOT NULL AND status != 'REMOVED';
CREATE INDEX league_player_league_idx ON league_player(league_id);
```

### 2.9 `group` and `group_membership`

(`group` is a reserved word in some SQL dialects — use `casual_group` as the physical table name; JPA `@Table(name = "casual_group")`. GraphQL/domain name stays `Group`.)

```sql
CREATE SEQUENCE casual_group_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE casual_group (
    id                     BIGINT PRIMARY KEY,
    slug                   TEXT NOT NULL UNIQUE,
    name                   TEXT NOT NULL,
    sport_type             VARCHAR(40),
    sport_subtype          VARCHAR(40),
    description            TEXT,
    visibility             VARCHAR(20) NOT NULL DEFAULT 'UNLISTED',
    status                 VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    timezone               VARCHAR(60) NOT NULL,
    chat_room_id           BIGINT NOT NULL UNIQUE REFERENCES chat_room(id) ON DELETE RESTRICT,
    logo_resource_id       BIGINT,
    created_by_id          BIGINT NOT NULL REFERENCES playground_user(id),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX casual_group_slug_idx ON casual_group(slug);

CREATE SEQUENCE group_membership_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE group_membership (
    id                     BIGINT PRIMARY KEY,
    group_id               BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    role                   VARCHAR(20) NOT NULL,
    invited_by_id          BIGINT REFERENCES playground_user(id),
    accepted_at            TIMESTAMPTZ,
    departed_at            TIMESTAMPTZ,
    departure_reason       VARCHAR(20),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX group_membership_active_uidx
    ON group_membership(group_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX group_membership_user_idx ON group_membership(user_id);
```

### 2.10 `group_player`

Same shape as `league_player` with `group_id` FK. Used for placeholder tracking only.

### 2.11 `game_series`

```sql
CREATE SEQUENCE game_series_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE game_series (
    id                     BIGINT PRIMARY KEY,
    group_id               BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    name                   VARCHAR(100),
    rrule                  VARCHAR(500) NOT NULL,
    dtstart                TIMESTAMPTZ NOT NULL,
    duration_minutes       INT NOT NULL,
    location_name          TEXT,
    location_geo           geography(Point, 4326),
    sport_type             VARCHAR(40) NOT NULL,
    skip_dates             DATE[] NOT NULL DEFAULT ARRAY[]::DATE[],
    max_participants       INT,
    status                 VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | ENDED
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX game_series_group_idx ON game_series(group_id);
CREATE INDEX game_series_status_idx ON game_series(status) WHERE status = 'ACTIVE';
CREATE INDEX game_series_geo_idx ON game_series USING GIST(location_geo);
```

### 2.12 `occurrence_rsvp`

Surrogate `id BIGSERIAL` PK with a unique index on `(series_id, local_occurrence_date, user_id)`. The unique index doubles as the "one RSVP per user per occurrence" invariant; the surrogate id aligns with the `AbstractAuditingEntity<Long>` convention.

```sql
CREATE SEQUENCE occurrence_rsvp_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE occurrence_rsvp (
    id                     BIGINT PRIMARY KEY,
    series_id              BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    local_occurrence_date  DATE NOT NULL,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    status                 VARCHAR(20) NOT NULL,   -- YES | NO | MAYBE | WAITLIST
    source                 VARCHAR(20) NOT NULL,   -- STANDING_DERIVED | EXPLICIT
    guest_name             TEXT,                   -- free-text "+1 name"; promoted to core.GuestParticipant at materialize
    resolved_to_game_id    BIGINT REFERENCES game(id) ON DELETE SET NULL,
    tombstoned_at          TIMESTAMPTZ,            -- set by addGameSeriesSkipDate
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX occurrence_rsvp_identity_uidx
    ON occurrence_rsvp(series_id, local_occurrence_date, user_id);
CREATE INDEX occurrence_rsvp_waitlist_idx
    ON occurrence_rsvp(series_id, local_occurrence_date, created_at)
    WHERE status = 'WAITLIST';
CREATE INDEX occurrence_rsvp_user_upcoming_idx
    ON occurrence_rsvp(user_id, local_occurrence_date)
    WHERE tombstoned_at IS NULL;
CREATE INDEX occurrence_rsvp_standing_derived_sweep_idx
    ON occurrence_rsvp(series_id, user_id, local_occurrence_date)
    WHERE source = 'STANDING_DERIVED' AND tombstoned_at IS NULL AND resolved_to_game_id IS NULL;
```

**`guest_name` lifecycle note:** one free-text "+1" per user per occurrence is the v1 simplification. The composite uniqueness `(series_id, local_occurrence_date, user_id)` implicitly caps guests at one per user. At materialization (§5.5), non-null `guest_name` values auto-create `core.GuestParticipant` rows on the resulting Game. Phase 0's `GuestParticipant` entity is not referenced from the RSVP row — the promotion is one-way at materialize-time.

### 2.13 `standing_rsvp`

```sql
CREATE SEQUENCE standing_rsvp_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE standing_rsvp (
    id                     BIGINT PRIMARY KEY,
    series_id              BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    default_status         VARCHAR(20) NOT NULL,  -- YES | NO | MAYBE
    starts_from_date       DATE,
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT
);

CREATE UNIQUE INDEX standing_rsvp_uidx ON standing_rsvp(series_id, user_id);
```

### 2.14 `invitation`

```sql
CREATE SEQUENCE invitation_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE invitation (
    id                     BIGINT PRIMARY KEY,
    owner_type             VARCHAR(20) NOT NULL,   -- LEAGUE | GROUP
    owner_id               BIGINT NOT NULL,
    email                  TEXT,
    invitee_user_id        BIGINT REFERENCES playground_user(id),
    invited_by_id          BIGINT NOT NULL REFERENCES playground_user(id),
    role                   VARCHAR(20) NOT NULL,   -- ADMIN | MEMBER
    status                 VARCHAR(20) NOT NULL DEFAULT 'SENT',
    token                  VARCHAR(64) NOT NULL UNIQUE,
    expires_at             TIMESTAMPTZ NOT NULL,
    sent_at                TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_event_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    accepted_by_user_id    BIGINT REFERENCES playground_user(id),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,

    CONSTRAINT invitation_recipient_exactly_one
        CHECK ((email IS NOT NULL AND invitee_user_id IS NULL)
            OR (email IS NULL AND invitee_user_id IS NOT NULL))
);

CREATE UNIQUE INDEX invitation_pending_email_uidx
    ON invitation(owner_type, owner_id, email) WHERE status = 'SENT' AND email IS NOT NULL;
CREATE UNIQUE INDEX invitation_pending_user_uidx
    ON invitation(owner_type, owner_id, invitee_user_id) WHERE status = 'SENT' AND invitee_user_id IS NOT NULL;
CREATE INDEX invitation_owner_idx ON invitation(owner_type, owner_id);
CREATE INDEX invitation_expiry_sweep_idx ON invitation(expires_at) WHERE status = 'SENT';
```

### 2.15 `invite_link`

```sql
CREATE SEQUENCE invite_link_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE invite_link (
    id                     BIGINT PRIMARY KEY,
    owner_type             VARCHAR(20) NOT NULL,
    owner_id               BIGINT NOT NULL,
    created_by_id          BIGINT NOT NULL REFERENCES playground_user(id),
    token                  VARCHAR(64) NOT NULL UNIQUE,
    role                   VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    max_uses               INT,
    uses_remaining         INT,
    expires_at             TIMESTAMPTZ,
    revoked_at             TIMESTAMPTZ,
    revoked_by_id          BIGINT REFERENCES playground_user(id),
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,

    CONSTRAINT invite_link_uses_consistent
        CHECK ((max_uses IS NULL AND uses_remaining IS NULL)
            OR (max_uses IS NOT NULL AND uses_remaining IS NOT NULL AND uses_remaining >= 0))
);

CREATE INDEX invite_link_owner_idx ON invite_link(owner_type, owner_id);

CREATE TABLE invite_link_redemption (
    invite_link_id         BIGINT NOT NULL REFERENCES invite_link(id) ON DELETE CASCADE,
    user_id                BIGINT NOT NULL REFERENCES playground_user(id),
    redeemed_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (invite_link_id, user_id)
);
```

### 2.16 `game_result`

One-to-one with `core.game` via `@MapsId`. League-only (Group games don't have this row).

```sql
CREATE TABLE game_result (
    id                             BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    reported_by_id                 BIGINT NOT NULL REFERENCES playground_user(id),
    reported_at                    TIMESTAMPTZ NOT NULL,
    confirmed_by_id                BIGINT REFERENCES playground_user(id),
    confirmed_at                   TIMESTAMPTZ,
    disputed_by_id                 BIGINT REFERENCES playground_user(id),
    disputed_at                    TIMESTAMPTZ,
    dispute_note                   TEXT,
    forfeit_winner_team_instance_id BIGINT REFERENCES team_instance(id),
    created_date                   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by                     BIGINT,
    last_modified_by               BIGINT,

    CONSTRAINT game_result_not_both_confirmed_and_disputed
        CHECK (NOT (confirmed_at IS NOT NULL AND disputed_at IS NOT NULL))
);

CREATE INDEX game_result_confirmed_idx ON game_result(id) WHERE confirmed_at IS NOT NULL;
```

`id` is the `game_id`; `@MapsId` on the JPA side reuses the primary key of Game. On dispute, the row is hard-deleted (allowing fresh report).

### 2.17 `core.game` column additions

```sql
ALTER TABLE game ADD COLUMN league_id BIGINT REFERENCES league(id) ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN group_id  BIGINT REFERENCES casual_group(id) ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN season_id BIGINT REFERENCES season(id) ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN source_series_id        BIGINT REFERENCES game_series(id) ON DELETE RESTRICT;
ALTER TABLE game ADD COLUMN source_occurrence_date  DATE;

ALTER TABLE game ADD CONSTRAINT game_source_series_atomic
    CHECK ((source_series_id IS NULL AND source_occurrence_date IS NULL)
        OR (source_series_id IS NOT NULL AND source_occurrence_date IS NOT NULL));

ALTER TABLE game ADD CONSTRAINT game_league_or_group_not_both
    CHECK (NOT (league_id IS NOT NULL AND group_id IS NOT NULL));

-- FORFEITED added to GameStatus enum; Java enum is the source of truth (stored as VARCHAR).

CREATE INDEX game_league_season_idx ON game(league_id, season_id) WHERE league_id IS NOT NULL;
CREATE INDEX game_group_idx ON game(group_id) WHERE group_id IS NOT NULL;
CREATE UNIQUE INDEX game_series_occurrence_uidx
    ON game(source_series_id, source_occurrence_date)
    WHERE source_series_id IS NOT NULL;
```

### 2.18 `core.team_instance` column additions

```sql
ALTER TABLE team_instance ADD COLUMN source_team_id BIGINT;  -- loose reference to league_team.id
ALTER TABLE team_instance ADD COLUMN color VARCHAR(9);
```

### 2.19 `core.location.timezone`

Confirm schema has `timezone VARCHAR(60)` on `location` before this migration runs, or add:

```sql
ALTER TABLE location ADD COLUMN IF NOT EXISTS timezone VARCHAR(60);
```

### 2.20 `playground_user.ical_token`

```sql
ALTER TABLE playground_user ADD COLUMN ical_token VARCHAR(64);
CREATE UNIQUE INDEX playground_user_ical_token_uidx
    ON playground_user(ical_token) WHERE ical_token IS NOT NULL;
```

Token generated lazily on first iCal-feed access or via `rotateIcalToken` mutation.

### 2.21 `chat_room` subclass additions

Existing `chat_room` uses SINGLE_TABLE inheritance with a `room_type` discriminator. Add columns:

```sql
ALTER TABLE chat_room ADD COLUMN league_id BIGINT REFERENCES league(id) ON DELETE CASCADE;
ALTER TABLE chat_room ADD COLUMN group_id  BIGINT REFERENCES casual_group(id) ON DELETE CASCADE;

ALTER TABLE chat_room ADD CONSTRAINT chat_room_owner_by_type CHECK (
    (room_type = 'LEAGUE'        AND league_id IS NOT NULL AND group_id IS NULL) OR
    (room_type = 'CASUAL_GROUP'  AND group_id IS NOT NULL AND league_id IS NULL) OR
    (room_type NOT IN ('LEAGUE', 'CASUAL_GROUP') AND league_id IS NULL AND group_id IS NULL)
);

CREATE UNIQUE INDEX chat_room_league_uidx ON chat_room(league_id) WHERE league_id IS NOT NULL;
CREATE UNIQUE INDEX chat_room_group_uidx  ON chat_room(group_id)  WHERE group_id IS NOT NULL;
```

### 2.22 Flyway strategy

All leagues DDL is appended to the existing `V1__initial_schema.sql` per CLAUDE.md convention (pre-revenue app; no forward-only chain needed). Contains every DDL above in dependency order: sequences, tables, indexes, constraints, existing-table alters. No data migration.

**Token column encoding:** `invitation.token`, `invite_link.token`, `playground_user.ical_token` are all `VARCHAR(64)` storing **hex-encoded 256-bit values** (64 hex chars = 32 bytes). Hex is URL-safe without percent-encoding and readable in logs/support-tool contexts. Tokens generated via `SecureRandom.nextBytes(new byte[32])` + `HexFormat.of().formatHex(bytes)`.

---

## 3. Domain Model (JPA Entities)

All entities extend `AbstractAuditingEntity<Long>` per CLAUDE.md. Constructor injection for services. No `*` imports.

### 3.1 Patterns

- **`@GeneratedValue(strategy = SEQUENCE, generator = "<name>_seq_gen")`** with `@SequenceGenerator(allocationSize = 50)`. Matches existing codebase.
- **`@Version`** on exactly the entities named in requirements §7: `Organization`, `League`, `Group`, `Season`, `LeagueTeam`, `GameSeries`, and core's `Game` (via reschedule/cancel). **Deferred v1:** `lastEditedBy`/`lastEditedAt` audit fields (who last changed an entity's core attributes) are out of scope for v1. `AbstractAuditingEntity` already provides `lastModifiedBy`/`lastModifiedDate` for low-level JPA tracking; a richer user-facing "edited by" projection is deferred to a future version.
- **Soft references across module boundaries**: `TeamInstance.sourceTeamId` is `Long`, not a JPA relationship. Same for `Invitation.ownerId`, `InviteLink.ownerId`, `GameResult.gameId`. Avoids circular module dependencies.
- **Hard references within module**: `LeagueTeam.season`, `LeagueTeamRoster.team` / `.player`, etc. use `@ManyToOne` freely.
- **Nullable fields return `Optional<T>`** per CLAUDE.md (getter pattern).
- **`@Autowired`** explicitly on constructors per CLAUDE.md.

### 3.2 GameResult (`@MapsId` one-to-one with Game)

```java
@Entity
@Table(name = "game_result")
public class GameResult extends AbstractAuditingEntity<Long> {
    @Id
    private Long id;  // = gameId

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "id")
    private Game game;

    @Column(name = "reported_by_id", nullable = false)
    private Long reportedById;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt;

    @Column(name = "confirmed_by_id")
    private Long confirmedById;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    // ... disputed fields, forfeitWinnerTeamInstanceId, audit fields
}
```

`@MapsId` shares the PK with `Game`, so `game_result.id = game.id`. Read/write path: `gameResultRepository.findById(gameId)`.

### 3.3 Sealed interface: `InvitationOwner`

Not a JPA entity — a marker interface for type-safe owner-side resolution:

```java
public sealed interface InvitationOwner permits League, Group {
    Long getId();
    OwnerType getOwnerType();
}
```

Used by `InvitationService` when resolving owner at accept-time and when fanning membership creation.

### 3.4 ChatRoom subclasses (notification module)

Implementation lives in `notification.domain`, not `league.domain`:

```java
@Entity
@DiscriminatorValue("LEAGUE")
public class LeagueChatRoom extends ChatRoom {
    @Column(name = "league_id", nullable = false)
    private Long leagueId;
    // ...
}

@Entity
@DiscriminatorValue("CASUAL_GROUP")
public class CasualGroupChatRoom extends ChatRoom {
    @Column(name = "group_id", nullable = false)
    private Long groupId;
}
```

The `league` module references `ChatRoom` (abstract) in `League.chatRoomId` / `Group.chatRoomId` as `Long` only. Creation goes through `notification.service.ChatRoomService.createLeagueChatRoom(leagueId, creatorUserId)` / `createCasualGroupChatRoom(groupId, creatorUserId)` (new methods).

---

## 4. Repository Layer

Spring Data JPA. Prefer derived query methods; use `@Query` only when derivation can't express the logic.

### 4.1 Key repositories

| Repository | Highlights |
|---|---|
| `OrganizationRepository` | `findBySlug(String): Optional<Organization>` |
| `OrganizationAdminRepository` | `findByOrganizationIdAndDepartedAtIsNull(Long, Scrollable)`; `existsByOrganizationIdAndUserIdAndDepartedAtIsNull(Long, Long)` |
| `LeagueRepository` | `findByOrganizationIdAndSlug(Long, String)`; `findBySlugParseFormat(String)` — parses `<orgSlug>/<leagueSlug>` |
| `LeagueMembershipRepository` | `findByLeagueIdAndUserIdAndDepartedAtIsNull(Long, Long)`; `countActiveAdmins(Long)` |
| `SeasonRepository` | `findByLeagueIdAndStatus`; `findActiveByEndDateBefore(LocalDate)` for Quartz |
| `LeagueTeamRepository` | `findBySeasonId`; `findIdsWhereCaptain(Long)` for principal attrs |
| `LeaguePlayerRepository` | `findByLeagueIdAndUserIdAndStatusNot`; `findByLeagueIdAndStatus` |
| `LeagueTeamRosterRepository` | `findByTeamIdAndRemovedAtIsNull` |
| `GroupRepository`, `GroupMembershipRepository`, `GroupPlayerRepository` | Mirror League-side |
| `GameSeriesRepository` | `findByGroupIdAndStatus`; `findActive()` for sweeps |
| `OccurrenceRsvpRepository` | `findBySeriesIdAndLocalOccurrenceDateForUpdate` (locking); `countByStatus...`; `findOldestWaitlist` |
| `StandingRsvpRepository` | `findBySeriesIdAndUserId`; `findBySeriesId` |
| `InvitationRepository` | `findByTokenAndStatus`; `findActiveSentByOwnerAndEmail`; `findExpiringSentBefore` |
| `InviteLinkRepository` | `findByToken`; `decrementUsesRemaining(Long)` via `@Modifying @Query` |
| `GameResultRepository` | `findById(Long gameId)`; `findAllByGameIdIn(Set<Long>)` for standings |

### 4.2 Pagination

Cursor-based Window per CLAUDE.md. `Scrollable` DTO carries `(position, limit, sort)`. `jpa.Window<T>` returned. Connections exposed via Spring GraphQL's `ScrollSubrange`.

### 4.3 Standings aggregation query

Approach: fetch Game rows for the season that count (FORFEITED OR confirmed); for each Game, resolve winner in Java via batched `GameOutcomeService.getGameWinners(gameIds): Map<Long, Optional<Long>>`; aggregate per-team in Java. Keeps sport polymorphism in Java, avoids SQL function hell.

```java
// StandingsService
public List<StandingRow> standingsForSeason(Long seasonId) {
    List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);
    // Each row: gameId, gameStatus, teamInstanceId, sourceTeamId, forfeitWinnerTeamInstanceId

    Set<Long> nonForfeitGameIds = rows.stream()
            .filter(r -> r.gameStatus() != GameStatus.FORFEITED)
            .map(StandingsRawRow::gameId).collect(Collectors.toSet());

    Map<Long, Optional<Long>> winners = gameOutcomeService.getGameWinners(nonForfeitGameIds);
    // key: gameId, value: winning teamInstanceId or empty (draw)

    Map<Long, StandingAccumulator> byTeam = new HashMap<>();
    for (StandingsRawRow r : rows) {
        if (r.sourceTeamId() == null) continue;

        StandingAccumulator acc = byTeam.computeIfAbsent(r.sourceTeamId(),
                k -> new StandingAccumulator());
        acc.gamesPlayed++;

        Long winnerTeamInstanceId = r.gameStatus() == GameStatus.FORFEITED
                ? r.forfeitWinnerTeamInstanceId()
                : winners.get(r.gameId()).orElse(null);

        if (winnerTeamInstanceId == null) {
            acc.draws++;
        } else if (winnerTeamInstanceId.equals(r.teamInstanceId())) {
            acc.wins++;
        } else {
            acc.losses++;
        }
    }

    return byTeam.entrySet().stream()
            .map(e -> toStandingRow(e.getKey(), e.getValue()))
            .sorted(Comparator
                    .comparing(StandingRow::winPct).reversed()
                    .thenComparing(r -> r.team().getName()))
            .toList();
}
```

---

## 5. Service Layer

### 5.1 Service catalog

| Service | Sub-package | Responsibilities |
|---|---|---|
| `OrganizationService` | competition | CRUD for Org + OrganizationAdmin; `LastAdminError` enforcement |
| `LeagueService` | competition | CRUD for League; creates ChatRoom on create |
| `LeagueMembershipService` | competition | Membership CRUD; emits `LeagueMembershipChangedEvent` |
| `SeasonService` | competition | CRUD + `setSeasonStatus` |
| `LeagueTeamService` | competition | Team CRUD; captain set/validate; `copyTeamsFromPreviousSeason` with `dryRun` |
| `LeaguePlayerService` | competition | Player CRUD; swap; auto-create on invitation accept |
| `LeagueScheduleService` | competition | Create/reschedule/cancel/forfeit; calls `core.GameParticipantService` |
| `GameResultService` | competition | report / confirm / dispute; forfeit writes directly |
| `StandingsService` | competition | Season.standings aggregation |
| `GroupService` | casual | CRUD; creates ChatRoom on create; archive cascades to GameSeries |
| `GroupMembershipService` | casual | Membership CRUD; emits event |
| `GroupPlayerService` | casual | Placeholder CRUD only |
| `GameSeriesService` | casual | CRUD; skip-date tombstoning; materialization |
| `OccurrenceRsvpService` | casual | upsertOccurrenceRsvp, removeOccurrenceRsvp; waitlist promotion |
| `StandingRsvpService` | casual | upsertStandingRsvp; sweep-on-change; nightly sweep |
| `GameFromSeriesService` | casual | Atomic occurrence → Game materialization (§5.5); backs `createGameFromSeriesOccurrence` mutation |
| `InvitationService` | shared | send / resend / revoke / accept / decline |
| `InviteLinkService` | shared | create / revoke / redeem (atomic decrement) |
| `SlugGenerationService` | shared | Slug generation + collision suffix; reserved-word check |
| `GameIssueReportService` | shared | `reportGameIssue` rate-limited |
| `LeaguePrincipalAttributeContributor` | security | Loads principal attrs per request |

### 5.2 Transaction boundaries

All public service methods `@Transactional`. Notable composite transactions:

- **`InvitationService.acceptInvitation`** — creates membership row + (LEAGUE) `LeaguePlayer` row + emits `*MembershipChangedEvent`. Chat sync happens after commit via `ChatRoomSyncListener` — narrow window where user is league member but not yet chat member is acceptable; a reconciliation sweep (low-freq Quartz) catches failed sync writes.
- **`OccurrenceRsvpService.setRsvp` with waitlist promotion** — upsert row AND on YES→NO transition that opens a slot, atomically promote oldest WAITLIST to YES. **Lock order: `game_series` row first (`findByIdForUpdate(seriesId)`), then RSVP rows (`SELECT ... FOR UPDATE` on `(seriesId, localOccurrenceDate)`).** The consistent ordering prevents deadlock between concurrent callers on different occurrences of the same series.
- **`GameFromSeriesService.createGameFromSeriesOccurrence`** — idempotent via lock on `(source_series_id, source_occurrence_date)`; Game insert + GameParticipant batch + GuestParticipant batch + RSVP `resolvedToGameId` batch. Single txn.
- **`GameResultService.forfeitGame`** — updates `Game.status = FORFEITED` AND inserts `GameResult` atomically.
- **`GameResultService.disputeGameResult`** — hard-deletes the `GameResult` row.

### 5.3 Invitation accept orchestration

```java
// InvitationService.acceptInvitation(token or invitationId)
@Transactional
public AcceptInvitationResult acceptInvitation(AcceptInvitationRequest req, PlaygroundPrincipal p) {
    Invitation inv = resolveInvitation(req);  // by token or id; verify SENT, not expired
    InvitationOwner owner = switch (inv.getOwnerType()) {
        case LEAGUE -> leagueService.requireById(inv.getOwnerId());
        case GROUP  -> groupService.requireById(inv.getOwnerId());
    };

    // Create or reactivate membership
    Object membership = switch (owner) {
        case League l -> leagueMembershipService.createOrReactivate(l.getId(), p.getUserId(), inv.getRole());
        case Group g  -> groupMembershipService.createOrReactivate(g.getId(), p.getUserId(), inv.getRole());
    };

    // LEAGUE only: auto-create/reactivate LeaguePlayer
    if (owner instanceof League l) {
        leaguePlayerService.createOrReactivatePlayer(l.getId(), p.getUserId(),
                p.getDisplayName());
    }

    // Mark invitation ACCEPTED
    inv.setStatus(InvitationStatus.ACCEPTED);
    inv.setAcceptedByUserId(p.getUserId());
    inv.setLastEventAt(Instant.now());
    invitationRepository.save(inv);

    // Soft-dedupe any sibling pending invitations
    invitationRepository.revokeSiblingPending(inv.getOwnerType(), inv.getOwnerId(),
            inv.getEmail(), inv.getInviteeUserId());

    eventPublisher.publishAfterCommit(new InvitationAcceptedEvent(inv.getId(),
            inv.getOwnerType(), inv.getOwnerId(), p.getUserId()));

    return new AcceptInvitationResult(inv, membership);
}
```

`LeagueMembershipService.createOrReactivate` emits `LeagueMembershipChangedEvent` which drives chat-member sync via `ChatRoomSyncListener` in the notification module.

**Email invite rendering:** `InvitationService.sendInvitation` is responsible for sending the invitation email. The backend owns the email template entirely — Spring's `JavaMailSender` with a Thymeleaf (or equivalent) server-side template renders the HTML body. Recipient locale is sourced from `PlaygroundUser.settings.locale` (the invitee's stored preference); frontend passes nothing locale-related in the mutation input. The template includes the invite accept URL (`/invite/accept?token={token}`) and the inviting user's display name. Language fallback is `en` when locale is null.

### 5.4 StandingRsvp materialization sweep

```java
// StandingRsvpService.sweepForSeries(seriesId)
@Transactional
public void sweepForSeries(Long seriesId) {
    GameSeries series = gameSeriesRepository.findById(seriesId).orElseThrow();
    if (series.getStatus() != GameSeriesStatus.ACTIVE) return;

    LocalDate today = LocalDate.now(ZoneId.of(series.getGroup().getTimezone()));
    LocalDate windowEnd = today.plusDays(14);

    List<LocalDate> occurrences = rruleExpander.expand(series.getRrule(), series.getDtstart(),
            today, windowEnd, 100).stream()
            .filter(d -> !series.getSkipDates().contains(d))
            .toList();

    List<StandingRsvp> standings = standingRsvpRepository.findBySeriesId(seriesId);

    for (StandingRsvp s : standings) {
        if (s.getStartsFromDate() != null && s.getStartsFromDate().isAfter(today)) continue;

        for (LocalDate occDate : occurrences) {
            if (s.getStartsFromDate() != null && occDate.isBefore(s.getStartsFromDate())) continue;

            OccurrenceRsvp existing = occurrenceRsvpRepository
                    .findBySeriesIdAndLocalOccurrenceDateAndUserId(seriesId, occDate, s.getUserId())
                    .orElse(null);

            if (existing == null) {
                RsvpStatus effective = resolveWithWaitlist(series, occDate, s.getDefaultStatus());
                createStandingDerivedRsvp(seriesId, occDate, s.getUserId(), effective);
            }
            // existing EXPLICIT stays untouched; STANDING_DERIVED with a prior sweep stays.
        }
    }
}

// Standing-change sweep (on upsertStandingRsvp update):
@Transactional
public void updateStandingDerivedAfterChange(Long seriesId, Long userId,
                                              RsvpStatus newDefault, LocalDate startsFrom) {
    occurrenceRsvpRepository.updateStandingDerivedFuture(seriesId, userId, newDefault, startsFrom);
    // @Modifying @Query:
    // UPDATE occurrence_rsvp SET status = :newDefault, updated_at = NOW()
    //   WHERE series_id = :seriesId AND user_id = :userId
    //     AND source = 'STANDING_DERIVED'
    //     AND local_occurrence_date >= :startsFrom
    //     AND resolved_to_game_id IS NULL
    //     AND tombstoned_at IS NULL
}
```

Nightly Quartz job calls `sweepForSeries` for every ACTIVE series. Also called immediately on `upsertStandingRsvp` and on `addGameSeriesSkipDate` / `removeGameSeriesSkipDate`.

### 5.5 Materialization algorithm

```java
@Transactional
public CreateGameFromSeriesResult createGameFromSeriesOccurrence(Long seriesId, LocalDate date, PlaygroundPrincipal p) {
    GameSeries series = gameSeriesRepository.findByIdForUpdate(seriesId).orElseThrow();
    if (series.getSkipDates().contains(date)) throw new OccurrenceSkippedException(...);

    Optional<Game> existing = gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date);
    if (existing.isPresent()) {
        return new CreateGameFromSeriesResult(existing.get(), false);
    }

    Game game = gameLifecycleService.createGameFromSeries(
            CreateGameFromSeriesRequest.builder()
                .groupId(series.getGroup().getId())
                .sportType(series.getSportType())
                .startDate(computeStartInstant(series, date))
                .endDate(computeEndInstant(series, date))
                .locationName(series.getLocationName())
                .locationGeo(series.getLocationGeo())
                .sourceSeriesId(seriesId)
                .sourceOccurrenceDate(date)
                .build(),
            p);

    List<OccurrenceRsvp> yesRsvps = occurrenceRsvpRepository
            .findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                    seriesId, date, RsvpStatus.YES);

    Set<Long> userIds = yesRsvps.stream().map(OccurrenceRsvp::getUserId).collect(Collectors.toSet());
    gameParticipantService.addIndividualParticipants(game.getId(), userIds, p);

    List<AddGuestRequest> guests = yesRsvps.stream()
            .filter(r -> r.getGuestName() != null)
            .map(r -> new AddGuestRequest(game.getId(), r.getGuestName()))
            .toList();
    if (!guests.isEmpty()) gameParticipantService.addGuests(guests, p);

    occurrenceRsvpRepository.markResolvedToGame(seriesId, date, game.getId());

    preGameReminderScheduler.schedule(game.getId(), game.getStartDate().minus(Duration.ofHours(2)));

    return new CreateGameFromSeriesResult(game, true);
}
```

Idempotency enforced by the unique index on `game(source_series_id, source_occurrence_date)` — concurrent callers: second catches constraint violation and returns existing game.

---

## 6. GraphQL Schema

### 6.1 File organization

```
src/main/resources/graphql/
├── league/
│   ├── organization.graphqls
│   ├── league.graphqls
│   ├── season.graphqls
│   ├── league-team.graphqls
│   ├── league-player.graphqls
│   ├── schedule.graphqls
│   └── game-result.graphqls
├── group/
│   ├── group.graphqls
│   ├── game-series.graphqls
│   └── rsvp.graphqls
├── invite/
│   └── invitation.graphqls
└── league-common.graphqls
```

Spring GraphQL loads all `.graphqls` files and merges.

**New custom scalar: `Date`.** Required by `Membership.joinedDate`, `GameSeries.skipDates`, `GameSeriesOccurrence.localOccurrenceDate`, and `GameSeries.upcomingOccurrences(from, to)`. Register in `GraphQLConfig` via `graphql-java-extended-scalars`' `ExtendedScalars.Date` (ISO-8601 `java.time.LocalDate`). Distinct from existing `DateTime` (instant / `Instant`).

### 6.2 Key type definitions

```graphql
# league-common.graphqls
scalar Date        # ISO-8601 LocalDate (graphql-java-extended-scalars)

interface Membership {
  user: User!
  role: MembershipRole!
  joinedDate: Date!
  departedDate: Date
  departureReason: DepartureReason
}

enum MembershipRole { ADMIN MEMBER }
enum DepartureReason { LEFT REMOVED }
enum OwnerType { LEAGUE GROUP }

# GameRole enum — viewer-scoped role on a specific game.
# Precedence (highest to lowest): ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR
# viewerGameRole returns the single highest-precedence role the viewer holds.
enum GameRole { ADMIN CAPTAIN PARTICIPANT SCOREKEEPER SPECTATOR }

# Game.outcome — discriminated result state, computed via @BatchMapping.
# Computed from: GameResult row existence + confirmedAt + sportAllowsDraws + Game.status.
enum GameOutcome {
  NOT_REPORTED              # no GameResult row, score may or may not be entered
  SCORE_ENTERED             # score present in *TeamMetadata but GameResult not yet reported
  REPORTED_AWAITING_CONFIRM # GameResult row exists, confirmedAt IS NULL
  CONFIRMED_WIN             # confirmed, one team won
  CONFIRMED_DRAW            # confirmed, sportAllowsDraws=true, no winner
  FORFEITED                 # Game.status = FORFEITED
}

# RateLimitError — returned in mutation unions when a Bucket4j limit is hit.
type RateLimitError {
  message: String!
  retryAfterSeconds: Int!   # from Bucket4j getNanosToWaitForRefill() / 1_000_000_000
}

enum GameSort {
  SCHEDULED_AT_ASC        # default for forward-looking views (upcoming games)
  SCHEDULED_AT_DESC       # for history views
  CREATED_AT_DESC         # admin activity feed
}

input LeagueFilterInput {
  searchText: String                # matches name + description
  organizationId: ID
  sportType: SportType
  visibility: LeagueVisibility
}

input OrganizationFilterInput {
  searchText: String
}

# organization.graphqls
type Organization implements Node {
  id: ID!
  slug: String!
  name: String!
  description: String
  logoResource: Resource
  admins(first: Int, after: String): OrganizationAdminConnection!
  leagues(first: Int, after: String): LeagueConnection!
  viewerIsAdmin: Boolean!
}

# league.graphqls
type League implements Node {
  id: ID!
  organization: Organization!
  slug: String!
  name: String!
  sportType: SportType!
  sportSubtype: SportSubtype
  description: String
  visibility: LeagueVisibility!
  status: LeagueStatus!
  timezone: String!
  logoResource: Resource
  currentSeason: Season
  seasons(status: SeasonStatus, first: Int, after: String): SeasonConnection!
  members(role: MembershipRole, status: MembershipStatus, first: Int, after: String): LeagueMembershipConnection!
  players(status: PlayerStatus, first: Int, after: String): LeaguePlayerConnection!
  # teams are accessed via Season.teams (season-scoped); no League.teams query in v1.
  games(
    seasonId: ID,
    status: GameStatus,
    sort: GameSort = SCHEDULED_AT_ASC,
    last: Int, before: String          # ASC-default uses last/before per CLAUDE.md
  ): GameConnection!
  invitations(status: InvitationStatus, first: Int, after: String): InvitationConnection!
  inviteLinks(activeOnly: Boolean = true, first: Int, after: String): InviteLinkConnection!
  chatRoom: ChatRoom!
  viewerIsAdmin: Boolean!
  viewerMembership: LeagueMembership
}

type LeagueMembership implements Membership & Node {
  id: ID!
  league: League!
  user: User!
  role: MembershipRole!
  joinedDate: Date!
  departedDate: Date
  departureReason: DepartureReason
}

# League-contributed fields on the core Game type (all added via @BatchMapping contributions in league module):
extend type Game {
  # Static per sport — no DB column. Soccer=true; basketball/wiffleball/football/baseball/pickleball/tennis=false.
  sportAllowsDraws: Boolean!
  # Computed result state — @BatchMapping over GameResult + GameOutcomeService + sportAllowsDraws.
  outcome: GameOutcome!
  # Viewer highest-precedence role. Precedence: ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR.
  viewerGameRole: GameRole!
  # Object refs replacing scalar leagueId/seasonId/groupId/sourceSeriesId. All @BatchMapping, nullable.
  # sourceSeries is returned even when GameSeries.status = ENDED (no status filter in resolver).
  league: League
  season: Season
  group: Group
  sourceSeries: GameSeries
}

# Batch scheduled-game creation. Cap 50 games per call. Per-row transactions (partial success).
# errors[].index = zero-based position in input games[] array.
# Mutation lives in schedule.graphqls: createScheduledGames(input: CreateScheduledGamesInput!): CreateScheduledGamesResult!
input CreateScheduledGamesInput {
  games: [CreateScheduledGameInput!]!
}
type CreateScheduledGamesResult {
  games: [Game!]!
  errors: [CreateScheduledGameBatchError!]!
}
type CreateScheduledGameBatchError {
  index: Int!
  message: String!
  code: String!
}

# Atomic score-entry + report mutation. Uses @oneOf sport-specific input (NOT polymorphic JSON).
# Single DB transaction: sport metadata writes + GameResult insert.
input ReportGameResultWithScoreInput {
  gameId: ID!
  scores: ReportGameScoresInput!
}
input ReportGameScoresInput @oneOf {
  basketball: BasketballScoreInput
  football:   FootballScoreInput
  baseball:   BaseballScoreInput
  soccer:     SoccerScoreInput
  # one field per supported sport
}
union ReportGameResultWithScoreResult =
    ReportGameResultWithScoreResponse
  | ScoreValidationError
  | GameAlreadyConfirmedError
  | InsufficientRoleError
  | RateLimitError
type ReportGameResultWithScoreResponse { game: Game! }
type ScoreValidationError { teamErrors: [TeamScoreError!]! }
type TeamScoreError {
  teamInstanceId: ID!
  field: String!
  code: ScoreErrorCode!
  message: String!
}
enum ScoreErrorCode { REQUIRED OUT_OF_RANGE INVALID_FORMAT }

# GameSeriesOccurrence viewer RSVP — batched resolver keyed on (seriesId, localOccurrenceDate, viewerUserId).
extend type GameSeriesOccurrence {
  myRsvp: OccurrenceRsvp
}
```

### 6.3 Input type pattern — `@oneOf`

```graphql
input InvitationRecipientInput @oneOf {
  userId: ID
  email: String
}

input OwnerRefInput @oneOf {
  leagueId: ID
  groupId: ID
}

input SendInvitationsInput {
  owner: OwnerRefInput!
  recipients: [InvitationRecipientInput!]!
  role: MembershipRole = MEMBER
}
```

### 6.4 Union result types (error handling)

Per existing codebase pattern (controllers return `Object` narrowed to a union):

```graphql
union SendInvitationsResult = SendInvitationsResponse | LeagueNotFoundError | GroupNotFoundError | RateLimitError | InsufficientLeagueRoleError

type SendInvitationsResponse {
  invitations: [Invitation!]!
  skippedDuplicates: [String!]!
}
```

`RateLimitError` is defined in §6.2 and carries `retryAfterSeconds: Int!` sourced from `Bucket4j.getNanosToWaitForRefill() / 1_000_000_000`. All rate-limited mutations include `RateLimitError` in their result union.

Controllers catch domain exceptions and return the appropriate error type. No GraphQL-level `errors[]` for business failures.

### 6.5 Viewer-scoped resolvers

`League.viewerIsAdmin`, `League.viewerMembership`, `Game.viewerCanReportResult`, `Game.viewerCanConfirmResult`, `Game.viewerCanRaiseFlag`, `Game.viewerGameRole`, `Organization.viewerIsAdmin`, `Group.viewerIsAdmin`, `Group.viewerMembership` — all **must** be implemented as `@BatchMapping`, not `@SchemaMapping`. Per-row `@SchemaMapping` on a 30-game list triggers 120+ Cerbos roundtrips (4 boolean fields × 30 games). Use a batched Cerbos `CheckResources` call with all resource IDs for the viewer's principal, returning a Map in one shot.

**`Game.viewerGameRole` precedence rule:** returns the single highest-precedence `GameRole` the viewer holds for the game. Precedence order (highest first): `ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR`. A viewer who is both a League Admin and a captain of one of the game's teams receives `ADMIN`. `CAPTAIN` is returned when the viewer is the captain of one of the participating `LeagueTeam`s (looked up via `LeaguePrincipalAttributeContributor.captainOfLeagueTeamIds`) but is not a League Admin. `SCOREKEEPER` is a legacy value from the core `GameRole` enum; it sorts between `PARTICIPANT` and `SPECTATOR` but is not assigned by league-module logic.

State reads from `PlaygroundPrincipal` and the principal-attributes cache populated by `LeaguePrincipalAttributeContributor` via `computeIfAbsent` on the principal (NOT `@RequestScope` per CLAUDE.md — `RequestContextHolder` ThreadLocal doesn't propagate to Spring GraphQL data-fetcher threads under virtual threads).

### 6.6 Cross-module resolver contribution

`Game.result` is a new field on the core-owned `Game` GraphQL type. League module contributes:

```java
@Controller
public class GameResultSchemaContributor {
    private final GameResultRepository gameResultRepository;
    private final ConversionService conversionService;

    @Autowired
    public GameResultSchemaContributor(GameResultRepository gameResultRepository,
                                        ConversionService conversionService) {
        this.gameResultRepository = gameResultRepository;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "result")
    public Map<GameGraphQLDto, GameResultGraphQLDto> resultForGames(List<GameGraphQLDto> games) {
        Set<Long> gameIds = games.stream()
                .map(GameGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, GameResult> byGameId = gameResultRepository.findAllByGameIdIn(gameIds).stream()
                .collect(Collectors.toMap(GameResult::getId, Function.identity()));

        Map<GameGraphQLDto, GameResultGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto g : games) {
            GameResult gr = byGameId.get(g.getId());
            result.put(g, gr == null ? null : conversionService.convert(gr, GameResultGraphQLDto.class));
        }
        return result;
    }
}
```

Spring GraphQL picks up `@SchemaMapping` / `@BatchMapping` from any `@Controller`, so cross-module contribution works naturally.

---

## 7. Controllers

### 7.1 Pattern

Standard Spring GraphQL controllers. Converter pattern per CLAUDE.md: `*InputGraphQLDtoTo*Request` (input → service DTO) and `*To*GraphQLDto` (domain → GraphQL DTO).

```java
@RestController
public class LeagueController {
    private final LeagueService leagueService;
    private final ConversionService conversionService;

    @Autowired
    public LeagueController(LeagueService leagueService, ConversionService conversionService) {
        this.leagueService = leagueService;
        this.conversionService = conversionService;
    }

    // Public-league read: permitAll so anonymous viewers can reach public Leagues.
    // Resolver returns null for UNLISTED leagues to anonymous callers.
    // Cerbos policy enforces visibility: anonymous role permitted on league/organization/season
    // resources when R.attr.visibility == "PUBLIC". Groups remain auth-required.
    @PreAuthorize("permitAll()")
    @QueryMapping
    public LeagueGraphQLDto league(@Argument String idOrSlug, @AuthenticationPrincipal PlaygroundPrincipal p) {
        return leagueService.resolveByIdOrSlug(idOrSlug, p)
                .map(l -> conversionService.convert(l, LeagueGraphQLDto.class))
                .orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeague(@Argument CreateLeagueInputGraphQLDto input,
                                @AuthenticationPrincipal PlaygroundPrincipal p) {
        try {
            League created = leagueService.createLeague(
                    conversionService.convert(input, CreateLeagueRequest.class), p);
            return new CreateLeagueResponseGraphQLDto(
                    conversionService.convert(created, LeagueGraphQLDto.class));
        } catch (OrganizationNotFoundException e) {
            return new OrganizationNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (SlugUnavailableException e) {
            return new SlugUnavailableError(e.getMessage(), e.getSuggested());
        }
    }
}
```

### 7.2 Connection resolvers

League → members, players, teams, games return Connections. Via Spring GraphQL's `ScrollSubrange` and `Window<T>`:

```java
@SchemaMapping(typeName = "League", field = "members")
public Window<LeagueMembershipGraphQLDto> members(
        LeagueGraphQLDto league,
        @Argument MembershipRole role,
        @Argument MembershipStatus status,
        ScrollSubrange subrange,
        @AuthenticationPrincipal PlaygroundPrincipal p) {
    Scrollable scrollable = new Scrollable(
            GraphQLScrollUtil.defaultKeysetPosition(subrange),
            GraphQLScrollUtil.defaultLimit(subrange),
            Sort.by("createdDate").descending().and(Sort.by("id").descending()));
    return leagueMembershipService.findByLeague(league.getId(), role, status, scrollable, p)
            .map(m -> conversionService.convert(m, LeagueMembershipGraphQLDto.class));
}
```

---

## 8. Cerbos Authorization

### 8.1 Derived roles

```yaml
# cerbos/derived_roles/league_roles.yaml
apiVersion: api.cerbos.dev/v1
derivedRoles:
  name: league_roles
  definitions:
    - name: org_admin
      parentRoles: ["user"]
      condition:
        match:
          expr: R.attr.organizationId in P.attr.orgAdminIds
    - name: league_admin
      parentRoles: ["user"]
      condition:
        match:
          expr: |
            (R.attr.leagueId in P.attr.leagueRoles.keys() &&
             P.attr.leagueRoles[R.attr.leagueId] == "ADMIN")
            ||
            (R.attr.organizationId in P.attr.orgAdminIds)
    - name: league_member
      parentRoles: ["user"]
      condition:
        match:
          expr: |
            (R.attr.leagueId in P.attr.leagueRoles.keys())
            ||
            (R.attr.organizationId in P.attr.orgAdminIds)
    - name: team_captain_for_game
      parentRoles: ["user"]
      condition:
        match:
          expr: R.attr.opposingTeamId in P.attr.captainOfLeagueTeamIds
```

Group side mirrors with `group_admin`, `group_member`.

### 8.2 Resource policy example — `game_result`

```yaml
# cerbos/policies/game_result.yaml
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  resource: game_result
  version: default
  importDerivedRoles:
    - league_roles
  rules:
    - actions: ["report"]
      effect: EFFECT_ALLOW
      derivedRoles: ["league_member"]
      condition:
        match:
          expr: R.attr.viewerIsGameParticipant == true || R.id in P.attr.captainOfLeagueTeamIds
    - actions: ["confirm", "dispute"]
      effect: EFFECT_ALLOW
      derivedRoles: ["team_captain_for_game", "league_admin"]
    - actions: ["read"]
      effect: EFFECT_ALLOW
      derivedRoles: ["league_member"]
```

Resource attributes supplied per-request by `LeagueCerbosResourceTranslator`: `leagueId`, `organizationId`, `opposingTeamId`, `viewerIsGameParticipant`.

### 8.3 Principal attribute contributor

```java
@Component
public class LeaguePrincipalAttributeContributor implements PrincipalAttributeContributor {
    @Override
    public void contribute(PlaygroundPrincipal principal, Map<String, Object> attrs) {
        Long userId = principal.getUserId();
        attrs.put("orgAdminIds", orgAdminRepository.findOrgIdsWhereUserIsAdmin(userId));
        attrs.put("leagueRoles", leagueMembershipRepository.findRolesByUserId(userId));
        attrs.put("groupRoles", groupMembershipRepository.findRolesByUserId(userId));
        attrs.put("captainOfLeagueTeamIds", leagueTeamRepository.findIdsWhereCaptain(userId));
    }
}
```

Fetcher runs once per request, cached on the principal via `computeIfAbsent`.

### 8.4 Resource kinds inventory

16 Cerbos kinds total (15 league-owned + `game_result` league-contributed):

1. `organization`
2. `organization_admin`
3. `league`
4. `league_membership`
5. `season`
6. `league_team`
7. `league_player`
8. `group`
9. `group_membership`
10. `group_player`
11. `game_series`
12. `occurrence_rsvp`
13. `standing_rsvp`
14. `invitation`
15. `invite_link`
16. `game_result`

Policy file per kind in `cerbos/policies/`.

---

## 9. Event Wiring

### 9.1 Publisher pattern

Existing project pattern: `publishAfterCommit` ensures events only fire on successful commit. Services call `eventPublisher.publishAfterCommit(new LeagueCreatedEvent(...))`.

### 9.2 Event catalog

POJO records in `league.competition.event` / `league.casual.event` / `league.shared.event`. Full list in requirements §6 (not repeated here).

### 9.3 `LeagueChatRoomSyncListener` (lives in `notification` module)

Module boundary: listener manipulates `ChatRoomMember` rows which are notification-owned. Living in notification keeps the module boundary clean.

```java
@Component
public class LeagueChatRoomSyncListener {
    private final ChatRoomMemberService chatRoomMemberService;
    private final LeagueChatRoomLookup leagueLookup;  // exported by league module
    private final GroupChatRoomLookup groupLookup;

    @ApplicationModuleListener
    public void on(LeagueMembershipChangedEvent event) {
        Long chatRoomId = leagueLookup.getChatRoomId(event.leagueId());

        for (MembershipAdded added : event.added()) {
            ChatRoomRole chatRole = toChatRole(added.role());  // ADMIN→ADMIN, MEMBER→MEMBER
            chatRoomMemberService.addMember(chatRoomId, added.userId(), chatRole);
        }
        for (Long removedUserId : event.removed()) {
            chatRoomMemberService.removeMember(chatRoomId, removedUserId);
        }
        for (RoleChange rc : event.roleChanges()) {
            chatRoomMemberService.updateRole(chatRoomId, rc.userId(), toChatRole(rc.newRole()));
        }
    }

    @ApplicationModuleListener
    public void on(GroupMembershipChangedEvent event) {
        // mirror for CasualGroupChatRoom
    }
}
```

**Cross-module read dependency:** `notification` reads `League.chatRoomId` via the exported `LeagueChatRoomLookup` interface (and `GroupChatRoomLookup` for groups) — not `LeagueRepository` directly.

### 9.4 `NotificationFanoutListener` (lives in `league.listener`)

Consumes all league events and publishes `Notification` entities via `NotificationService`:

```java
@Component
public class NotificationFanoutListener {
    @ApplicationModuleListener
    public void on(GameResultReportedEvent event) {
        Long opposingCaptainUserId = resolveOpposingCaptain(event.gameId(), event.reportedById());
        if (opposingCaptainUserId != null) {
            notificationService.send(NotificationType.GAME_RESULT_REPORTED, opposingCaptainUserId, ...);
        }
    }

    @ApplicationModuleListener
    public void on(GameResultConfirmedEvent event) { ... }

    // ... one handler per notification type
}
```

---

## 10. Quartz Jobs

5 jobs registered via `@Bean Trigger` / `@Bean JobDetail`.

### 10.1 `SeasonAutoTransitionJob`

- **Schedule:** daily at 01:00 UTC.
- **Scope:** per-league timezone evaluation — `SELECT * FROM season WHERE status = 'ACTIVE' AND end_date IS NOT NULL AND <end-of-day in league tz> < now()`.
- **Action:** set `status = COMPLETED`, publish `SeasonStatusChangedEvent`.
- **Idempotency:** natural.

### 10.2 `InvitationExpirySweepJob`

- **Schedule:** hourly.
- **Scope:** `WHERE status = 'SENT' AND expires_at < NOW()`.
- **Action:** bulk `UPDATE status = 'EXPIRED'`.
- **Idempotency:** natural.

### 10.3 `PreGameReminderJob`

- **Schedule:** every 30 minutes.
- **Scope:** games with `start_date BETWEEN NOW() + 1h 45m AND NOW() + 2h 15m` AND no `game_reminder_sent` row.
- **Action:** dispatch #13 to YES + non-responders, insert `game_reminder_sent` row.
- **Supporting table:** `game_reminder_sent(game_id, reminder_type, offset_hours, sent_at)` unique on `(game_id, reminder_type, offset_hours)`.

### 10.4 `GameSeriesUpcomingNotificationJob`

- **Schedule:** daily at 08:00 local-per-series (job iterates ACTIVE series and dispatches within their group's timezone).
- **Scope:** per ACTIVE series, find next non-skipped occurrence in next 24h.
- **Action:** if exists AND not notified, dispatch #12 to group members.
- **Supporting table:** `game_series_upcoming_sent(series_id, local_occurrence_date)` unique.

### 10.5 `StandingRsvpMaterializationJob`

- **Schedule:** daily at 02:00 UTC.
- **Scope:** every ACTIVE GameSeries.
- **Action:** call `StandingRsvpService.sweepForSeries(id)` (§5.4).
- **Idempotency:** sweep only creates missing STANDING_DERIVED rows; safe to re-run.

---

## 11. Cross-Module Integration

### 11.1 `core.GameOutcomeService` (new)

```java
public interface GameOutcomeService {
    /**
     * Returns the winning TeamInstance id for a game, or empty on draw or score-not-entered.
     * Polymorphic on Game.sportType.
     */
    Optional<Long> getGameWinner(Long gameId);

    /**
     * Batched variant for standings aggregation.
     */
    Map<Long, Optional<Long>> getGameWinners(Set<Long> gameIds);
}
```

Implementation dispatches on `Game.sportType` (switch over the `SportType` enum), reading from the corresponding sport-specific `*TeamMetadata` table:
- Point-total sports (basketball, football, baseball): highest `score` / `runs` wins; tie → empty.
- Games-won sports (tracked in `*TeamMetadata.gamesWon`): highest `gamesWon` wins.
- Set-based sports (tennis, volleyball): most sets won across `*SetScore` rows.

Returns empty Optional when:
- Tie across the sport's primary outcome signal (draw).
- All `*TeamMetadata` records for the game have zero score and no score has been entered yet.

**Cross-module handoff:** core-module owner implements this. League module depends on the interface. Coordination point in requirements handoff checklist.

### 11.2 `core` Game column additions

Done via Flyway (§2.17). JPA `Game` gains:

```java
@Column(name = "league_id")
private Long leagueId;

@Column(name = "group_id")
private Long groupId;

@Column(name = "season_id")
private Long seasonId;

@Column(name = "source_series_id")
private Long sourceSeriesId;

@Column(name = "source_occurrence_date")
private LocalDate sourceOccurrenceDate;

// FORFEITED added to GameStatus enum
```

All soft Long references — no `@ManyToOne` to league-module entities.

### 11.3 `user.icalToken`

```java
// PlaygroundUser:
@Column(name = "ical_token", unique = true)
private String icalToken;
```

**GraphQL field:** `User.icalToken: String!` — a resolver field (not stored inline in the User DTO) with lazy-create semantics. On first access, if `playground_user.ical_token` is null, the resolver generates a fresh 256-bit token, persists it, and returns it in the same request. This means the client can call `query { me { icalToken } }` as the bootstrapping step; no separate mutation is required to obtain an initial token.

`rotateIcalToken: RotateIcalTokenResult!` mutation remains for explicit invalidate-and-reissue (user wants to revoke the prior token). Rotation generates a new token and overwrites the existing one atomically.

### 11.4 `notification` module additions

- Two new ChatRoom subclasses (§3.4) in `notification.domain`.
- `LeagueChatRoomSyncListener` (§9.3).
- New `ChatRoomService.createLeagueChatRoom(leagueId, creatorUserId)` / `createCasualGroupChatRoom(...)` factory methods.
- Exported minimal API: `LeagueChatRoomLookup`, `GroupChatRoomLookup`.

---

## 12. iCal REST Endpoints

### 12.1 Routing

```
GET /ical/league/{orgSlug}/{leagueSlug}.ics?token={ical_token}
GET /ical/group/{groupSlug}.ics?token={ical_token}
```

League feeds use a nested two-level path (`{orgSlug}/{leagueSlug}`) matching the web URL shape `/org/{orgSlug}/league/{leagueSlug}`. This avoids `%2F` encoding issues in calendar clients. Group feeds remain single-level (Groups have globally unique slugs).

REST endpoints in `league.ical.IcalFeedController`. Not GraphQL; direct Spring MVC.

### 12.2 Authentication & access control

```java
@RestController
@RequestMapping("/ical")
public class IcalFeedController {
    private final PlaygroundUserRepository userRepository;
    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final IcalSerializer icalSerializer;
    private final ScheduleQueryService scheduleQueryService;
    private final GameSeriesService gameSeriesService;

    @GetMapping(value = "/league/{orgSlug}/{leagueSlug}.ics", produces = "text/calendar")
    public ResponseEntity<String> leagueFeed(@PathVariable String orgSlug,
                                              @PathVariable String leagueSlug,
                                              @RequestParam String token) {
        PlaygroundUser user = userRepository.findByIcalToken(token)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        League league = leagueRepository.findByOrganizationSlugAndSlug(orgSlug, leagueSlug)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!viewerCanRead(league, user)) {
            return ResponseEntity.ok(icalSerializer.emptyCalendar(league.getName()));
        }

        List<Game> games = scheduleQueryService.findGamesInWindow(
                league.getId(), null,
                LocalDate.now().minusDays(45),
                LocalDate.now().plusDays(45));

        return ResponseEntity.ok(icalSerializer.serializeLeague(league, games));
    }

    @GetMapping(value = "/group/{slug}.ics", produces = "text/calendar")
    public ResponseEntity<String> groupFeed(@PathVariable String slug,
                                             @RequestParam String token) {
        PlaygroundUser user = userRepository.findByIcalToken(token)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        Group group = groupRepository.findBySlug(slug)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!viewerCanRead(group, user)) {
            return ResponseEntity.ok(icalSerializer.emptyCalendar(group.getName()));
        }

        List<Game> materialized = scheduleQueryService.findGroupGames(group.getId(),
                LocalDate.now().minusDays(45), LocalDate.now().plusDays(45));
        List<GameSeriesOccurrence> virtual = gameSeriesService.expandAllSeriesInWindow(
                group.getId(), LocalDate.now(), LocalDate.now().plusDays(45));

        return ResponseEntity.ok(icalSerializer.serializeGroup(group, materialized, virtual));
    }
}
```

### 12.3 iCalendar content

Hand-rolled `VCALENDAR` / `VEVENT` writer (avoids external dependency):

```
BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//Playground//Leagues v4//EN
CALSCALE:GREGORIAN
METHOD:PUBLISH
X-WR-CALNAME:{league.name}
X-WR-TIMEZONE:{league.timezone}

BEGIN:VEVENT
UID:game-{id}@playground
DTSTAMP:{nowUtc}
DTSTART:{game.startDate in UTC}
DTEND:{game.endDate in UTC}
SUMMARY:{homeTeam.name} vs {awayTeam.name} — {league.sportType}
LOCATION:{teamInstance.locationName or league.name}
URL:https://playground.app/game/{id}
END:VEVENT
...
END:VCALENDAR
```

Virtual GameSeriesOccurrences: each becomes a separate VEVENT with `UID:series-{seriesId}-{localOccurrenceDate}@playground`.

### 12.4 Access control summary

- Invalid token → 401.
- Aggregate not found → 404.
- User lost access (removed from League/Group) → 200 with empty VCALENDAR.
- PUBLIC Leagues: any authenticated user can subscribe (non-blocked).
- UNLISTED Leagues and all Groups: only members.

### 12.5 Token lifecycle

`User.icalToken: String!` (GraphQL field, §11.3) provides lazy-create bootstrapping — querying `me { icalToken }` auto-generates a token on first access, no separate mutation needed.

`rotateIcalToken: RotateIcalTokenResult!` mutation on user controller generates a fresh 256-bit token, invalidates the prior. User-initiated explicit invalidation.

---

## 13. Rate Limiting

Bucket4j per existing pattern. Buckets:

- `sendInvitations`: 10 calls per hour per user per owner.
- `resendInvitation`: 3 calls per hour per invitationId.
- `reportGameIssue`: 3 calls per 24h per userId.
- `disputeGameResult`: 1 call per 24h per `(gameId, userId)` pair.

Implementation: `@Component LeagueRateLimiter` with `Bucket4j` buckets (caffeine-backed). Enforced at controller layer — throws `RateLimitException` converted to `RateLimitError` union member.

---

## 14. Key Algorithms

### 14.1 Standings aggregation

See §4.3. Batched `GameOutcomeService.getGameWinners(gameIds)` resolves winners. Aggregation in Java. Sort by `winPct DESC, team.name ASC`.

### 14.2 Waitlist promotion (atomic)

```java
@Transactional
public SetOccurrenceRsvpResult setRsvp(SetRsvpRequest req, PlaygroundPrincipal p) {
    // Lock order: series first, then RSVPs — prevents cross-occurrence deadlock on same series.
    GameSeries series = gameSeriesRepository.findByIdForUpdate(req.seriesId()).orElseThrow();

    List<OccurrenceRsvp> existing = occurrenceRsvpRepository
            .findBySeriesIdAndLocalOccurrenceDateForUpdate(req.seriesId(), req.date());

    int currentYesCount = (int) existing.stream()
            .filter(r -> r.getStatus() == RsvpStatus.YES).count();

    OccurrenceRsvp viewerRow = existing.stream()
            .filter(r -> r.getUserId().equals(p.getUserId()))
            .findFirst().orElse(null);

    RsvpStatus requestedStatus = req.status();
    RsvpStatus actualStatus = requestedStatus;
    boolean wasWaitlisted = false;

    if (requestedStatus == RsvpStatus.YES && series.getMaxParticipants() != null) {
        int newYesCount = currentYesCount
                + (viewerRow != null && viewerRow.getStatus() == RsvpStatus.YES ? 0 : 1);
        if (newYesCount > series.getMaxParticipants()) {
            actualStatus = RsvpStatus.WAITLIST;
            wasWaitlisted = true;
        }
    }

    upsertRsvp(viewerRow, p.getUserId(), req, actualStatus);

    // If viewer dropped from YES, promote oldest WAITLIST
    if (viewerRow != null && viewerRow.getStatus() == RsvpStatus.YES
            && actualStatus != RsvpStatus.YES) {
        Optional<OccurrenceRsvp> oldestWaitlist = existing.stream()
                .filter(r -> r.getStatus() == RsvpStatus.WAITLIST)
                .filter(r -> !r.getUserId().equals(p.getUserId()))
                .min(Comparator.comparing(OccurrenceRsvp::getCreatedAt));
        oldestWaitlist.ifPresent(r -> {
            r.setStatus(RsvpStatus.YES);
            occurrenceRsvpRepository.save(r);
            eventPublisher.publishAfterCommit(new WaitlistPromotedEvent(...));
        });
    }

    return new SetOccurrenceRsvpResult(actualStatus, wasWaitlisted, ...);
}
```

### 14.3 RRULE expansion (narrow subset)

Custom parser for `FREQ=WEEKLY;INTERVAL=1|2;BYDAY=...;UNTIL=... or COUNT=...`. Inputs: RRULE string, DTSTART (in series timezone), window `(from, to)`, cap. Output: `List<LocalDate>` occurrence dates.

```java
public class WeeklyRruleExpander {
    public List<LocalDate> expand(String rrule, ZonedDateTime dtstart,
                                   LocalDate windowStart, LocalDate windowEnd,
                                   int cap) {
        RruleSubset parsed = parse(rrule);  // FREQ=WEEKLY, INTERVAL=1|2, BYDAY, UNTIL xor COUNT
        List<LocalDate> occurrences = new ArrayList<>();

        LocalDate cursor = dtstart.toLocalDate();
        int generated = 0;
        while (cursor.compareTo(windowEnd) <= 0
                && generated < cap
                && !exceedsBound(cursor, generated, parsed)) {
            if (matchesByDay(cursor, parsed.byDays)
                    && cursor.compareTo(windowStart) >= 0) {
                occurrences.add(cursor);
            }
            cursor = cursor.plusDays(1);
            if (cursor.getDayOfWeek() == dtstart.getDayOfWeek()
                    && parsed.interval == 2) {
                cursor = cursor.plusDays(7);  // skip a week
            }
        }
        return occurrences;
    }
}
```

Cap: 100 per requirements. Service enforces.

### 14.4 Slug generation

```java
public String generateSlug(String name, Predicate<String> availabilityCheck) {
    String base = Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replaceAll("[^a-zA-Z0-9\\s-]", "")
            .toLowerCase(Locale.ROOT)
            .trim()
            .replaceAll("\\s+", "-");
    base = base.substring(0, Math.min(60, base.length()));

    if (RESERVED_SLUGS.contains(base)) base = base + "-1";

    if (availabilityCheck.test(base)) return base;

    for (int i = 2; i <= 99; i++) {
        String candidate = base + "-" + i;
        if (availabilityCheck.test(candidate)) return candidate;
    }

    throw new SlugUnavailableException(base);
}
```

---

## 15. Test Strategy

Four test layers per CLAUDE.md.

### 15.1 Unit tests

- JUnit 5 + Mockito. `MockitoAnnotations.openMocks(this)` + manual constructor injection per CLAUDE.md.
- `@Nested` classes for grouping. AssertJ assertions.
- Targets: service business logic, Cerbos resource translators, RRULE expander, slug generator, iCal serializer, waitlist promotion, StandingRsvp sweep.

### 15.2 GraphQL controller tests

- `@GraphQlTest` extending `AbstractGraphQlTest`.
- `WebGraphQlTester`, `setAuthentication()`, `stubNoBlockedUsers()`.
- One test class per controller.
- Assert shape of union result types (response vs error variants), viewer-scoped resolver truthiness per role.

### 15.3 Integration tests

- `@SpringBootTest` extending `AbstractIntegrationTest`.
- Testcontainers PostGIS + real Cerbos policies.
- End-to-end flows:
  - Org → League → invite → accept → roster → schedule → forfeit → report → confirm → standings reflect → archive.
  - Casual: Group → series → RSVP → waitlist → promotion → materialize → verify participants + guests.
  - Chat sync: create League → invite + accept → verify ChatRoomMember exists → remove → verify gone.

### 15.4 Repository tests

- `@DataJpaTest` extending `AbstractDataJpaTest`.
- Targets: standings query, STANDING_DERIVED sweep query, waitlist FIFO, unique-index enforcement.

### 15.5 High-value test cases

| Case | Layer | Why |
|---|---|---|
| Accept invitation auto-creates LeaguePlayer | integration | Blocker fix — must verify atomicity |
| Accept with existing REMOVED player reactivates | integration | Avoid duplicate rows |
| Materialize occurrence promotes YES RSVPs + guests | integration | Blocker fix — explicit rule |
| STANDING_DERIVED sweep respects EXPLICIT rows | integration + repo | Blocker fix — source discriminator |
| Waitlist FIFO promotion on YES drop | integration + repo | Multi-row transactional correctness |
| `copyTeamsFromPreviousSeason(dryRun=true)` doesn't persist | integration | User-visible safety |
| Forfeit bypasses GameOutcomeService | unit + integration | Forfeit path distinct from confirm path |
| Dispute hard-deletes GameResult | integration | Re-report path |
| Self-confirm blocked for non-admin | graphql | Auth invariant |
| Admin override self-confirms | integration | Edge case |
| iCal feed returns empty for removed user | integration | Graceful-degradation invariant |
| Chat member syncs on invitation accept | integration | Cross-module eventing |
| Chat role syncs on promote/demote | integration | `updateChatRoomMemberRole` called |
| `LastAdminError` prevents sole-admin leave across all 3 aggregates | integration | Org + League + Group coverage |
| Slug collision falls through `-2..-99` then errors | unit + integration | Deterministic |
| RRULE WEEKLY INTERVAL=2 with BYDAY across DST | unit | Calendar correctness |

---

## 16. Open Design Questions

1. **`LeagueChatRoomSyncListener` placement.** Decision: `notification` module, matching existing `CoreEventNotificationListener` / `UserEventNotificationListener` pattern. League exports `LeagueChatRoomLookup` / `GroupChatRoomLookup` interfaces.

2. **`GameOutcomeService` location.** Decision: `core.service`. Reads core's own `*TeamMetadata` tables. Factoring into its own module is overkill.

3. **Existing deprecated `BasketballGameListener` migration.** The deprecated path aggregates winner from stats; new path reads from `core.sport.*TeamMetadata`. Leagues depends on the post-migration state. Coordinate: core owner confirms migration completes before leagues PRs merge.

4. **Standings SQL vs Java.** Chose Java aggregation with batched `GameOutcomeService.getGameWinners(gameIds)`. Keeps sport polymorphism out of SQL.

5. **iCal serializer library.** Chose hand-rolled. VCALENDAR is simple and stable, avoids runtime dependency.

6. **Chat-owner read interface.** Decision: two interfaces — `LeagueChatRoomLookup`, `GroupChatRoomLookup`.

7. **`GameResult @MapsId`.** Decision: share Game's PK. Enforces the invariant that GameResult cannot exist without Game.

8. **`core.game` hard-deletion safety.** Rows with `league_id` or `group_id` set should not be hard-deleted by core's existing operations. `ON DELETE CASCADE` on `game_result` and `ON DELETE SET NULL` on `occurrence_rsvp.resolved_to_game_id` handle the case if deletion does happen.

9. **Event payload minimalism.** Events carry IDs, not entities. Consumers refetch as needed. Matches existing module pattern.

---

## 17. Implementation Phase Outline

High-level PR sequence (detailed breakdown belongs in `implementation-plan.md`):

1. **Phase 0 completion** — `core.Player` deletion, biometrics migration.
2. **Core dependencies** — `GameOutcomeService` in core; `GuestParticipant` in core; `core.Game` column additions; deprecated-listener removal. **Core-team work.**
3. **Schema + Domain** — Flyway V1 additions; JPA entities; repositories.
4. **Shared — Invitation + InviteLink** — service, controller, Cerbos policies.
5. **Competition — League + OrganizationAdmin + Season** — pattern-establishing.
6. **Competition — LeagueTeam + LeaguePlayer + Schedule + Forfeit + GameResult + Standings**.
7. **Casual — Group + GameSeries + Occurrence + RSVP + StandingRsvp + Materialization**.
8. **Notification integration** — ChatRoom subclasses, `LeagueChatRoomSyncListener`, `NotificationFanoutListener`, 17 notification types.
9. **iCal endpoints** — `User.icalToken`, rotate mutation, REST controllers, serializer.
10. **Quartz jobs** — all 5 jobs + supporting tables.
11. **Integration tests** — cross-flow end-to-end.

Target: 10–12 PRs after Phase 0 and core dependencies. Full sequencing in `implementation-plan.md`.
