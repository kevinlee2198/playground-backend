# Leagues — Backend Requirements

**Date:** 2026-04-16 (v4 — post-architecture-review)
**Status:** Draft — existing codebase patterns (sealed-interface sport metadata, score-vs-stats separation, notification-module chat) verified and spec aligned.
**Prerequisite:** `../0103-phase0/phase0-user-player-consolidation.md` — `core.Player` deleted, biometrics folded into `PlaygroundUser`. Ships before this work.
**Motivation:** v3 wired chat and score reporting based on assumed architecture. v4 verifies those assumptions against the existing codebase and corrects misalignments: game score lives in `core.sport.*TeamMetadata` (not on `Game`, not in `statistic`); `league.GameResult` is a pure workflow overlay with no score fields; `core.GameOutcomeService` (new, small) becomes the polymorphic winner resolver reading from team metadata. Chat uses the existing notification module's `ChatRoom` hierarchy and delegated moderation.

**v3 → v4 changelog:**
- **Score architecture aligned (§3.18, §3.22, §4.6b, §4.13, §5, §6, §11)** — removed proposed score columns from `core.Game`. `league.GameResult` is workflow-only (`reportedById`, `confirmedById`, `disputedById`, `forfeitWinnerTeamInstanceId`). Score data already exists in `core.domain.sport.*TeamMetadata` (entered via existing `core.ParticipantMetadataService.updateTeamMetadata`). New small core dependency: `GameOutcomeService.getGameWinner(gameId): Optional<Long>` polymorphs per sport (basketball = highest `score`; pickleball = most `gamesWon`; tennis/volleyball = most sets won; baseball/football = highest runs/points).
- **GameResult scoped to League games only** — `reportGameResult` / `confirmGameResult` / `disputeGameResult` apply to games with `Game.leagueId IS NOT NULL`. Group games don't need the confirmation overlay; Maya's score goes in via `updateTeamMetadata` and the game transitions to `FINALIZED` via existing core lifecycle. One less cross-aggregate concept.
- **New Cerbos kind `game_result`** (league-owned, 16 total) — cleaner boundary than contributing `report/confirm/dispute` actions to core's `game` kind.
- **Chat role mapping explicit (§3.3, §3.9, §11, Q11 resolved)** — League/Group ADMIN → `ChatRoomRole.ADMIN`; MEMBER → `ChatRoomRole.MEMBER`. **No `OWNER`** for League/Group-owned chats (avoids the "creator left aggregate, chat has stuck OWNER" edge case). Moderation (delete message, remove member, promote/demote) inherited from existing notification-module mutations. No mute concept — remove-and-re-add.
- **iCal calendar sync promoted to v1 (§4.17, §11, §14)** — REST endpoints `GET /ical/league/{orgSlug}/{leagueSlug}.ics[?token=...]` and `/ical/group/{slug}.ics?token=...`. GraphQL surface: self-only `CurrentUser.icalToken` + `rotateIcalToken` mutation; token stored in `user_ical_token` (amended in PR 13). ~2 REST endpoints.
- **Q9 / Q11 resolved** inline. Q9 ChatRoom naming: `LeagueChatRoom` + `CasualGroupChatRoom` (avoids collision with existing generic `GroupChatRoom`). Q11 chat moderation: inherited from existing notification mutations.

---

## 1. Overview

Two top-level aggregates with genuinely different product shapes and genuinely different users:

- **`League`** — organized competition. `Organization → League → Season → Team → Game`. Has standings, playoffs (informal), forfeits, captain-confirmed score reporting, season lifecycle, chat. Persona: **Rick** — intramural commissioner running a 6-team basketball league under a rec-dept Organization with scheduled weekly games.
- **`Group`** — casual recurring play. `Group → GameSeries → GameSeriesOccurrence → Game`. Has RSVPs (including standing RSVPs), guest players, chat, no seasons, no standings, no persistent team templates, no required parent Org. Persona: **Maya** — Friday pickup regular in a 10-person group.

Note on persona boundary: a solo commissioner running unstructured weekly play (no standings, no seasons) belongs in `Group`, not `League`. `League` is the right aggregate only when the work genuinely requires Org → Season → standings hierarchy.

The two aggregates share: membership roles, invitation/link flow, placeholder players, chat conversation, iCal export. These are duplicated per-aggregate or shared via a polymorphic `owner_type` discriminator, depending on shape divergence (see §2 Module Boundary).

Score entry is sport-specific and lives entirely in existing `core.sport.*TeamMetadata` tables, entered via existing `core.ParticipantMetadataService.updateTeamMetadata` mutation. The leagues module never has score columns — it only adds a confirmation workflow (`GameResult`) for League games and reads winners via `core.GameOutcomeService`.

This document is requirements-only. No DDL, no code, no GraphQL schema. Targets Spring Modulith, GraphQL, Cerbos ABAC, Relay cursor pagination, per-type IDs (BIGINT PKs).

---

## 2. Module Boundary

A single `league` Spring Modulith feature module owns both aggregates. Sub-package layout:

```
com.wilton.playground.league
├── shared/       — Invitation, InviteLink, SlugGenerationService, principal-attrs
├── competition/  — Organization, OrganizationAdmin, League, LeagueMembership,
│                    Season, LeagueTeam, LeagueTeamRoster, LeaguePlayer,
│                    schedule, forfeits, GameResult (workflow), standings
├── casual/       — Group, GroupMembership, GroupPlayer, GameSeries,
│                    GameSeriesOccurrence, OccurrenceRsvp, StandingRsvp
├── ical/         — iCal REST endpoints + token verification
├── event/
├── listener/     — NotificationFanoutListener, ChatRoomSyncListener
├── job/          — Quartz jobs
└── security/     — Cerbos principal attrs
```

**Why one module, not two:** shared primitives (Invitation, InviteLink, SlugGen, principal attribute fetcher) comprise ~40% of the surface. Sub-package conventions give 90% of the isolation benefit with 10% of the coordination cost.

**Cross-module seams:**
- `core` continues to own `Game`, `TeamInstance`, and all sport-specific `*GameMetadata` / `*TeamMetadata` / `*IndividualMetadata`. `league` materializes Games via `core`'s service, passing `leagueId`, `seasonId?`, `groupId?`, `sourceSeriesId?`, `sourceTeamId?`.
- `core` gains **`GameOutcomeService.getGameWinner(gameId): Optional<Long>`** (new, small) — sport-polymorphic resolver reading from `*TeamMetadata`. Returns the winning `TeamInstance.id`, or empty for draws, or empty when score not yet entered. League's standings query depends on this.
- `core` owns `GuestParticipant` (§11). Materialization auto-creates `GuestParticipant` rows from `OccurrenceRsvp.guestName` free-text.
- `user` owns `PlaygroundUser` (post-Phase-0 — `core.Player` is gone). Calendar-sync token in its own `user_ical_token` table, exposed as `CurrentUser.icalToken` (§4.17). `league` holds `userId` references only.
- `statistic` unchanged. Per-player stats are **not** used for winner derivation (deprecated `BasketballGameListener` pattern is being removed). Stats remain an opt-in sophistication layer, not a core-loop dependency.
- `notification` owns chat (`ChatRoom` + `ChatMessage` + `ChatRoomMember` + existing SINGLE_TABLE polymorphism with `OWNER | ADMIN | MEMBER` roles). `league` creates a dedicated `ChatRoom` subclass instance per League and per Group at aggregate-create time and syncs membership via events. `league` does NOT implement messaging primitives — it wires into the existing module.
- `notification` gains 17 league-scoped notification types (§8).

---

## 3. Entities

Each entity extends `AbstractAuditingEntity<Long>`. All IDs BIGINT. `@Version` only where real concurrency races exist (§7).

### 3.1 Organization (competition/)

- `id: Long`
- `slug: String` — globally unique (§10)
- `name: String`
- `description: String?`
- `logoResourceId: Long?`
- `createdById: Long`

**Invariants:** slug immutable post-create.

### 3.2 OrganizationAdmin (competition/)

Organization membership does **not** exist as a separate entity. Only admins are tracked. Non-admin Org participation is purely through League membership.

- `id: Long`
- `organizationId: Long`
- `userId: Long`
- `invitedById: Long?`
- `acceptedAt: DateTime?`
- `departedAt: DateTime?`
- `departureReason: DepartureReason?` — `LEFT | REMOVED`

**Invariants:**
- `(organizationId, userId)` unique among non-departed rows.
- Sole admin must add another before leaving (`LastAdminError`).
- Org Admins implicitly hold League Admin on every League under the Org (Cerbos derived role).

### 3.3 League (competition/)

- `id: Long`
- `organizationId: Long` — **NOT NULL**. Every League belongs to an Org. Solo commissioners use `Group`.
- `slug: String` — unique within `organizationId` (§10)
- `name: String`
- `sportType: SportType` — immutable post-create
- `sportSubtype: SportSubtype?` — immutable
- `description: String?`
- `visibility: LeagueVisibility` — `PUBLIC | UNLISTED`. Defaults PUBLIC.
- `status: LeagueStatus` — `ACTIVE | ARCHIVED`. Terminal write-freeze.
- `timezone: String` — IANA zone id, **NOT NULL**. Admin supplies on creation.
- `chatRoomId: Long` — FK to `notification.ChatRoom` (new subclass `LeagueChatRoom`). Created atomically on League creation.
- `logoResourceId: Long?`
- `createdById: Long`

**Invariants:**
- `sportType`/`sportSubtype` immutable.
- `ARCHIVED` freezes writes except owner-initiated untag of historical Games. ChatRoom remains readable but accepts no new messages.
- `chatRoomId` immutable.
- **Chat role sync:** `LeagueMembershipChangedEvent` drives ChatRoomMember row add/remove. Role mapping:
  - League `ADMIN` → `ChatRoomRole.ADMIN`
  - League `MEMBER` → `ChatRoomRole.MEMBER`
  - **No `OWNER`** role assigned for League-owned chats (the OWNER concept belongs to `DirectMessageChatRoom` / `GroupChatRoom` hierarchies; League chat ownership is implicit via aggregate admin rights).
- Chat moderation (delete message, remove member, promote/demote ChatRoomMember) uses existing notification-module mutations. No new leagues-module moderation surface.

### 3.4 LeagueMembership (competition/)

- `id: Long`
- `leagueId: Long`
- `userId: Long`
- `role: LeagueRole` — `ADMIN | MEMBER`
- `invitedById: Long?`
- `acceptedAt: DateTime?`
- `departedAt: DateTime?`
- `departureReason: DepartureReason?`

**Invariants:**
- `(leagueId, userId)` unique among non-departed rows.
- Sole-admin-must-promote (`LastAdminError`).
- Emits `LeagueMembershipChangedEvent { leagueId, addedUserIds, removedUserIds, roleChanges }` for chat sync.

### 3.5 Season (competition/)

- `id: Long`
- `leagueId: Long`
- `name: String`
- `status: SeasonStatus` — `ACTIVE | COMPLETED`
- `startDate: LocalDate?` — optional; informational.
- `endDate: LocalDate?`

**Invariants:**
- `endDate >= startDate` when both set.
- Starts `ACTIVE` on creation.
- Quartz `SeasonAutoTransitionJob` flips `ACTIVE → COMPLETED` at end-of-day on `endDate` in league timezone. Skipped if null. *(Amended by PR 12 spec: runs hourly, so completion lands within an hour of local midnight.)*
- Admin `setSeasonStatus(seasonId, status)` overrides directly. *(Amended by PR 12 spec: reopening —
  `COMPLETED → ACTIVE` — is rejected with `SeasonEndDatePassedError` once `endDate` has passed in the
  league timezone; extend `endDate` first. `COMPLETED` is a label, not a lock: games still schedule,
  play and confirm in a completed season.)*
- Multiple Seasons per League allowed; date overlap allowed.

### 3.6 LeagueTeam (competition/)

Teams are **Season-scoped**. Cross-season continuity via `copyTeamsFromPreviousSeason` (§4.7).

- `id: Long`
- `seasonId: Long` — NOT NULL
- `name: String` — not unique within season
- `color: String?`
- `captainUserId: Long?` — display field only; no special role in Cerbos.
- `archivedAt: DateTime?`

**v1 cuts:** no `shortName`, `logoResourceId`, `colorSecondary`, roster caps, `divisionId`.

**Invariants:**
- `captainUserId` must correspond to a non-removed `LeagueTeamRoster` row with a real-user Player.
- Hard delete only if no Game referenced via `TeamInstance.sourceTeamId`; else soft-archive.

### 3.7 LeagueTeamRoster (competition/)

Join table.

- `id: Long`
- `teamId: Long`
- `playerId: Long`
- `addedAt: DateTime`
- `removedAt: DateTime?`

**Invariants:**
- `(teamId, playerId)` unique among non-removed rows.
- Soft removal preserves game-snapshot validity.
- `team.season.leagueId == player.leagueId` — `CrossLeaguePlayerError` on mismatch.

### 3.8 LeaguePlayer (competition/)

League-scoped roster entry. Real user OR placeholder.

- `id: Long`
- `leagueId: Long`
- `userId: Long?` — null when placeholder
- `displayName: String`
- `status: PlayerStatus` — `ACTIVE | REMOVED`

**Invariants:**
- `(leagueId, userId)` unique among non-`REMOVED` rows when `userId IS NOT NULL`.
- **Auto-creation on accept (§3.16, §3.17):** accepting an `Invitation` or redeeming an `InviteLink` whose `ownerType = LEAGUE` atomically creates a `LeaguePlayer` row with `userId` set, `displayName` from `PlaygroundUser.displayName`, status `ACTIVE`.
- Existing row (previously removed) re-activates to `ACTIVE` instead of duplicating.
- Placeholders are permanent — no merge/claim/auto-link.

### 3.9 Group (casual/)

- `id: Long`
- `slug: String` — globally unique (§10)
- `name: String`
- `sportType: SportType?` — optional; default for `GameSeries.sportType`.
- `sportSubtype: SportSubtype?`
- `description: String?`
- `visibility: GroupVisibility` — `UNLISTED` only in v1. Field stored explicitly.
- `status: GroupStatus` — `ACTIVE | ARCHIVED`
- `timezone: String` — IANA zone id, **NOT NULL**.
- `chatRoomId: Long` — FK to `notification.ChatRoom` (new subclass `CasualGroupChatRoom` to avoid collision with existing generic `GroupChatRoom`). Created atomically.
- `logoResourceId: Long?`
- `createdById: Long`

**Invariants:**
- Slug immutable. `chatRoomId` immutable.
- **Archive cascade:** `archiveGroup` transitions all `ACTIVE` `GameSeries` in the group to `ENDED` in the same transaction. Pending future `OccurrenceRsvp`s remain read-only. `StandingRsvp` rows remain but stop materializing.
- **Chat role sync:** `GroupMembershipChangedEvent` drives `ChatRoomMember` add/remove. Same role mapping as League: `ADMIN → ADMIN`, `MEMBER → MEMBER`, no `OWNER`.

### 3.10 GroupMembership (casual/)

- `id: Long`
- `groupId: Long`
- `userId: Long`
- `role: GroupRole` — `ADMIN | MEMBER`
- `invitedById: Long?`
- `acceptedAt: DateTime?`
- `departedAt: DateTime?`
- `departureReason: DepartureReason?`

**Invariants:** `(groupId, userId)` unique among non-departed rows. `LastAdminError`. Emits `GroupMembershipChangedEvent` for chat sync. *(PR 10)* Departure drops the member's standing RSVPs and all unresolved occurrence RSVPs in the group's ACTIVE series (with waitlist promotion) and withdraws them from future SCHEDULED materialized games, in the same transaction.

### 3.11 GroupPlayer (casual/)

Placeholder-primary. Real-user Group participation uses `userId` directly via `GroupMembership` and `OccurrenceRsvp`.

- `id: Long`
- `groupId: Long`
- `userId: Long?`
- `displayName: String`
- `status: PlayerStatus` — `ACTIVE | REMOVED`

**Invariants:**
- `(groupId, userId)` unique among non-`REMOVED` rows when `userId IS NOT NULL`.
- No auto-creation on invitation accept.

### 3.12 GameSeries (casual/)

- `id: Long`
- `groupId: Long`
- `name: String?` — optional; default render `"{Day} {HH:mm}"` in group timezone.
- `rrule: String` — constrained subset:
  - `FREQ = WEEKLY` only
  - `INTERVAL ∈ {1, 2}`
  - `BYDAY`
  - `UNTIL` xor `COUNT` xor neither (UNTIL ≤ 5 years, COUNT ≤ 260)
- `dtstart: DateTime`
- `durationMinutes: Int`
- `locationName: String?`
- `locationGeo: Point?`
- `sportType: SportType`
- `skipDates: Set<LocalDate>`
- `maxParticipants: Int?`
- `status: GameSeriesStatus` — `ACTIVE | ENDED`

DST: wall-clock anchor in `Group.timezone`.

### 3.13 GameSeriesOccurrence (casual/, virtual)

- `series: GameSeries`
- `localOccurrenceDate: LocalDate`
- `startInstant: DateTime`
- `materializedGame: Game?`
- `isSkipped: Boolean`

### 3.14 OccurrenceRsvp (casual/)

Composite key: `(seriesId, localOccurrenceDate, userId)`.

- `seriesId: Long`
- `localOccurrenceDate: LocalDate`
- `userId: Long`
- `status: RsvpStatus` — `YES | NO | MAYBE | WAITLIST`
- `source: RsvpSource` — `STANDING_DERIVED | EXPLICIT`
- `guestName: String?` — auto-promotes to `core.GuestParticipant` on materialize.
- `resolvedToGameId: Long?`
- `createdAt`, `updatedAt`

**Invariants** *(amended by PR 10 spec):*
- A party = the member + their guest (`guestName`); **a guest counts as a slot** toward
  `maxParticipants` and the party is all-or-nothing. YES when the party doesn't fit → `WAITLIST`
  instead. Result surfaces the row (its `status` is the actual status) + `wasWaitlisted`.
- Waitlist is FIFO by `waitlistedAt` (time the row entered WAITLIST; re-entry goes to the back; a
  repeated YES keeps the position). Any slot opening (YES→other, remove, withdraw, standing change,
  departure, cap raise, un-skip) promotes oldest-first **while under the current cap**, skipping
  parties that don't fit (notification #14 per promotion). No demotion when the cap is lowered —
  it applies by attrition.
- `source` defaults `EXPLICIT`; `STANDING_DERIVED` rows are created by the sweep (nightly job,
  `upsertStandingRsvp`'s immediate apply, un-skip).
- User write on `STANDING_DERIVED` row flips to `EXPLICIT`, frozen from sweep. Promotions keep `source`.
- Removing an RSVP covered by a standing RSVP reverts it to the standing default; otherwise the
  member becomes a non-responder.
- Skip-date tombstones existing RSVPs for that `(seriesId, date)` (no promotion); un-skip restores
  them with prior status and queue position, then drains the waitlist up to the cap. Skip-dating a
  materialized occurrence → `OccurrenceAlreadyMaterializedError` (cancel the game instead).
- RSVP writes (upsert/remove/withdraw) are rejected once the occurrence's start instant has passed.
- Post-materialization: read-only, `resolvedToGameId` set — except `withdrawFromOccurrence`
  (own YES/WAITLIST row → NO, promotion, participant/party removal; game SCHEDULED and not started).
  Late-join after materialization is not in v1.

### 3.15 StandingRsvp (casual/)

- `id: Long`
- `seriesId: Long`
- `userId: Long`
- `defaultStatus: RsvpStatus` — `YES | NO | MAYBE`
- `startsFromDate: LocalDate?`

**Invariants** *(amended by PR 10 spec):*
- `(seriesId, userId)` unique.
- `StandingRsvpMaterializationJob` (Quartz, nightly) sweeps upcoming 14-day window; `upsertStandingRsvp` applies the caller's standing immediately.
- Standing change reconciles the user's future `STANDING_DERIVED` rows in place (only rows whose derived answer changes move; a `startsFromDate`-only edit keeps a held YES); leaves `EXPLICIT` alone. `removeStandingRsvp` on an ENDED series deletes only the standing row.
- Waitlist-on-auto-apply: standing YES at cap materializes `WAITLIST`.

### 3.16 Invitation (shared/)

Merged entity for in-app direct-add and email outreach.

- `id: Long`
- `ownerType: OwnerType` — `LEAGUE | GROUP`
- `ownerId: Long`
- `email: String?`
- `inviteeUserId: Long?`
- `invitedById: Long`
- `role: MembershipRole`
- `status: InvitationStatus` — `SENT | ACCEPTED | REVOKED | EXPIRED`
- `token: String`
- `expiresAt: DateTime`
- `sentAt: DateTime`
- `lastEventAt: DateTime`
- `acceptedByUserId: Long?`

**Invariants:**
- `email IS NOT NULL XOR inviteeUserId IS NOT NULL` (CHECK).
- At most one `SENT` per `(ownerType, ownerId, email)` or `(ownerType, ownerId, inviteeUserId)`. New send auto-revokes prior.
- Soft-dedupe at accept: user X accepts email invite, existing direct-add invite for X on same owner auto-revokes.
- Quartz expires `SENT` past `expiresAt`. *(Amended by PR 12 spec: an invitation past `expiresAt`
  reads as `EXPIRED` immediately; the hourly sweep persists it.)*
- **On accept:** atomic transaction:
  1. `status = ACCEPTED`, `acceptedByUserId` set
  2. Membership row created in owning aggregate with `role`
  3. **If `ownerType = LEAGUE`:** `LeaguePlayer` created/re-activated
  4. `notification` listener adds user to `ChatRoom` with role mapped from `role`
  5. Notification #2 fires
- Batch cap: 200 emails per call.

No `BOUNCED` status in v1.

### 3.17 InviteLink (shared/)

- `id: Long`
- `ownerType: OwnerType`
- `ownerId: Long`
- `createdById: Long`
- `token: String`
- `role: MembershipRole` — MEMBER only in v1
- `maxUses: Int?`
- `usesRemaining: Int?`
- `expiresAt: DateTime?`
- `revokedAt: DateTime?`
- `revokedById: Long?`
- `tokenPreview: String` — `"…" + last6chars`

**Invariants:**
- Atomic `usesRemaining` decrement; fails if `<= 0` / expired / revoked.
- One redeem per `(linkId, redeemerUserId)`; re-visit = no-op.
- Existing-member redeem = no-op.
- **On redeem:** same side-effects as Invitation accept (membership + LEAGUE→LeaguePlayer + chat sync).

### 3.18 Cross-module additions to `core`

`Game` gains (all columns in `core`):
- `leagueId: Long?`
- `groupId: Long?`
- `seasonId: Long?` — only set when `leagueId` set
- `sourceSeriesId: Long?` + `sourceOccurrenceDate: LocalDate?` — atomic CHECK
- `status` extension: add `FORFEITED`

**No score columns on Game.** Score data continues to live in existing `core.domain.sport.*TeamMetadata` (e.g., `BasketballTeamMetadata.score`, `PickleballTeamMetadata.gamesWon`) and is entered via existing `core.ParticipantMetadataService.updateTeamMetadata`. Both Rick and Maya use this existing path.

**New core service:** `GameOutcomeService.getGameWinner(gameId): Optional<Long>` — sport-polymorphic resolver reading from `*TeamMetadata`. Returns the winning `TeamInstance.id`; empty for genuine draws or when score not yet entered. Required by `Season.standings` aggregation (§4.13). Small addition, lives in `core` since it reads core's own tables.

`TeamInstance` gains:
- `sourceTeamId: Long?` — loose reference
- `color: String?` — snapshot of `LeagueTeam.color` at game-create time

`Location` gains:
- `timezone: String?` — IANA zone id, validated against `ZoneId.getAvailableZoneIds()`. Kept for future `GameSeries.locationId` promotion (§12).

`User` gains:
- iCal token — opaque 256-bit, rotatable, stored in `user_ical_token` (not a `playground_user` column, so saving the user row can't resurrect a rotated-away token). Exposed only as `CurrentUser.icalToken`. Used by iCal feed endpoints (§4.17).

`GuestParticipant` (owned by `core`):
- `displayName: String` — populated by `addGuestToGame` directly OR by materialization from `OccurrenceRsvp.guestName`.

### 3.19 LeagueChatRoom (notification module, league contributes)

New subclass of existing `notification.ChatRoom` SINGLE_TABLE hierarchy.

- Discriminator value: `LEAGUE`
- Adds: `leagueId: Long` (FK to `league.League`)

### 3.20 CasualGroupChatRoom (notification module, league contributes)

New subclass, named to avoid collision with existing generic `notification.GroupChatRoom` (which handles N-user ad-hoc chat).

- Discriminator value: `CASUAL_GROUP`
- Adds: `groupId: Long` (FK to `league.Group`)

Both subclasses live in the `notification` module alongside existing chat domain. `league` module only holds FK references and triggers creation/sync via events.

### 3.21 GameResult (competition/)

**League-only workflow entity.** Scoped to Games with `Game.leagueId IS NOT NULL`. Group games do not use this entity — their score flow is: enter score via `updateTeamMetadata`, transition game to `FINALIZED` via existing core lifecycle. No confirmation overlay needed.

- `id: Long` (same as `gameId` via `@MapsId` — one-to-one with `core.Game`)
- `gameId: Long` — loose reference (not a JPA relationship; avoids circular module dep)
- `reportedById: Long` — user who reported the result
- `reportedAt: DateTime`
- `confirmedById: Long?` — opposing-team captain, or League Admin override
- `confirmedAt: DateTime?`
- `disputedById: Long?` — opposing-team captain who rejected the report
- `disputedAt: DateTime?`
- `disputeNote: String?` — optional reason (200 char cap)
- `forfeitWinnerTeamInstanceId: Long?` — only populated when the game is `FORFEITED` (score was never entered; winner bypasses `GameOutcomeService`).

**No score fields.** The actual scores live on `core.sport.*TeamMetadata`; `GameResult` only overlays the report/confirm workflow on top.

**Invariants:**
- `gameId` unique (one GameResult per Game).
- `confirmedById != reportedById` (self-confirm blocked except League Admin override, which is recorded as-is for audit).
- `disputedById` and `confirmedById` mutually exclusive — once disputed, the row is deleted (so dispute is terminal for this result, but reporter can re-report).
- For `FORFEITED` games: `forfeitGame` mutation creates `GameResult` with `reportedById = confirmedById = admin`, `forfeitWinnerTeamInstanceId` set. Bypasses two-step flow.
- For non-forfeit League games: result counts in `Season.standings` only when `confirmedAt IS NOT NULL`.

---

## 4. GraphQL API Surface

### 4.1 Queries

```
# Organizations
organization(idOrSlug: ID!): Organization
organizations(filter, first, after): OrganizationConnection!
myOrganizations(first, after): OrganizationConnection!

# Leagues (organized)
league(idOrSlug: ID!): League
leagues(filter, first, after): LeagueConnection!
myLeagues(role: LeagueRole, first, after): LeagueConnection!

Organization.leagues(first, after): LeagueConnection!
Organization.admins(first, after): OrganizationAdminConnection!
Organization.viewerIsAdmin: Boolean!

League.seasons(status, first, after): SeasonConnection!
League.currentSeason: Season
League.members(role, status, first, after): LeagueMembershipConnection!
League.players(status, first, after): LeaguePlayerConnection!
League.teams(seasonId: ID!, first, after): LeagueTeamConnection!
League.games(seasonId: ID, status, first, after, sort): GameConnection!
League.invitations(status, first, after): InvitationConnection!    # admin only
League.inviteLinks(activeOnly, first, after): InviteLinkConnection!   # admin only
League.chatRoom: ChatRoom!                     # resolves to notification.ChatRoom (LeagueChatRoom subclass)
League.viewerIsAdmin: Boolean!
League.viewerMembership: Membership

Season.standings: [StandingRow!]!
Season.games(first, after, sort): GameConnection!
Season.teams(first, after): LeagueTeamConnection!

# Groups (casual)
group(idOrSlug: ID!): Group
myGroups(role: GroupRole, first, after): GroupConnection!

Group.members(role, status, first, after): GroupMembershipConnection!
Group.players(status, first, after): GroupPlayerConnection!
Group.gameSeries(status, first, after): GameSeriesConnection!
Group.games(status, first, after, sort): GameConnection!
Group.invitations(status, first, after): InvitationConnection!
Group.inviteLinks(activeOnly, first, after): InviteLinkConnection!
Group.chatRoom: ChatRoom!                      # resolves to notification.ChatRoom (CasualGroupChatRoom subclass)
Group.viewerIsAdmin: Boolean!
Group.viewerMembership: Membership

GameSeries.upcomingOccurrences(from: Date!, to: Date!): [GameSeriesOccurrence!]!    # cap 100
GameSeries.myStandingRsvp: StandingRsvp

GameSeriesOccurrence.rsvps(status): [OccurrenceRsvp!]!

# Game (cross-aggregate)
Game.result: GameResult                        # league-only; null for Group games or unreported League games
Game.viewerCanRaiseFlag: Boolean!
Game.viewerCanReportResult: Boolean!          # true for game participants or owning-League admins (League games only)
Game.viewerCanConfirmResult: Boolean!         # true for opposing-team captain or League admin (League games only)
Game.viewerGameRole: GameRole
# GameRole: PARTICIPANT | SCOREKEEPER | ADMIN | SPECTATOR

# Invite preview (token-gated)
resolveInvite(token: String!): InvitePreview!
```

`Game.result`, `Game.viewerCanReportResult`, `Game.viewerCanConfirmResult` are resolvers contributed by `league` via `@SchemaMapping` on the core-owned `Game` type. Returns null for Group games (no confirmation workflow exists on that side).

### 4.2 Mutations — Organization

- `createOrganization(input): CreateOrganizationResult!`
- `updateOrganization(input): UpdateOrganizationResult!` — `@Version`
- `archiveOrganization(organizationId): ArchiveOrganizationResult!`
- `addOrganizationAdmin(input): AddOrganizationAdminResult!` — `@oneOf` `{userId | email}`
- `removeOrganizationAdmin(input): RemoveOrganizationAdminResult!`
- `leaveOrganization(organizationId): LeaveOrganizationResult!` — `LastAdminError` if sole

### 4.3 Mutations — League

- `createLeague(input): CreateLeagueResult!` — requires `organizationId`. Creates League + `LeagueChatRoom` + creator's `LeagueMembership(ADMIN)` + `ChatRoomMember(ADMIN)` atomically.
- `updateLeague(input): UpdateLeagueResult!` — `@Version`
- `archiveLeague(leagueId): ArchiveLeagueResult!`
- `addLeagueMember(input: { leagueId, recipient: InvitationRecipientInput! @oneOf { userId | email }, role: LeagueRole = MEMBER }): AddLeagueMemberResult!`
- `promoteToLeagueAdmin(input): PromoteToLeagueAdminResult!` — also updates `ChatRoomMember.role` via existing `updateChatRoomMemberRole`
- `demoteFromLeagueAdmin(input): DemoteFromLeagueAdminResult!` — `LastAdminError` if sole
- `removeLeagueMember(input): RemoveLeagueMemberResult!`
- `leaveLeague(leagueId): LeaveLeagueResult!`

### 4.4 Mutations — Season

- `createSeason(input): CreateSeasonResult!`
- `updateSeason(input): UpdateSeasonResult!` — `@Version`
- `setSeasonStatus(input: { seasonId, status }): SetSeasonStatusResult!`
- `deleteSeason(seasonId): DeleteSeasonResult!`

### 4.5 Mutations — Group

- `createGroup(input): CreateGroupResult!` — requires `timezone`. Creates Group + `CasualGroupChatRoom` + creator's `GroupMembership(ADMIN)` + `ChatRoomMember(ADMIN)` atomically.
- `updateGroup(input): UpdateGroupResult!` — `@Version`
- `archiveGroup(groupId): ArchiveGroupResult!` — cascades to `GameSeries`.
- `addGroupMember(input): AddGroupMemberResult!`
- `promoteToGroupAdmin(input): PromoteToGroupAdminResult!`
- `demoteFromGroupAdmin(input): DemoteFromGroupAdminResult!`
- `removeGroupMember(input): RemoveGroupMemberResult!`
- `leaveGroup(groupId): LeaveGroupResult!`

### 4.6 Mutations — Schedule (League + Group)

- `createScheduledGame(input): CreateScheduledGameResult!` — `@oneOf` `{leagueScope | groupScope}`
- `rescheduleGame(input): RescheduleGameResult!` — `@Version`
- `cancelGame(input): CancelGameResult!` — `@Version`
- `forfeitGame(input: { gameId, winnerTeamInstanceId }): ForfeitGameResult!` — Admin only. Sets `Game.status = FORFEITED` AND creates `league.GameResult` with `reportedById = confirmedById = admin`, `forfeitWinnerTeamInstanceId` set. Bypasses two-step confirm.
- `refreshTeamInstanceFromTeam(input: { teamInstanceId }): RefreshTeamInstanceFromTeamResult!`

### 4.6b Mutations — Game Result Reporting (League games only)

**Scope:** Games where `Game.leagueId IS NOT NULL` AND `Game.status != FORFEITED`. Group games do not use these mutations.

**Score data is NOT passed to these mutations.** Captain enters sport-specific scores first via existing `core.ParticipantMetadataService.updateTeamMetadata(...)` mutation. Result reporting is pure workflow on top.

- `reportGameResult(gameId: ID!): ReportGameResultResult!`
  - Authorized: game participant OR owning-League Admin (Cerbos `game_result.report`).
  - Creates `league.GameResult` with `reportedById = viewer`, `reportedAt = now`. The *implied* result is derived at query time via `core.GameOutcomeService.getGameWinner(gameId)`.
  - Returns `CurrentResultError` if scores haven't been entered yet (i.e., `getGameWinner` returns empty and game is not a draw-capable sport).
  - Fires notification #16 `GAME_RESULT_REPORTED` to the opposing team's captain (from `LeagueTeam.captainUserId`).
  - Re-reporting: allowed if `confirmedAt IS NULL`; overwrites `reportedById`/`reportedAt`. Returns `GameResultAlreadyConfirmedError` if already confirmed.

- `confirmGameResult(gameId: ID!): ConfirmGameResultResult!`
  - Authorized: opposing team's captain OR owning-League Admin (Cerbos `game_result.confirm`).
  - Requires `GameResult` exists and `confirmedAt IS NULL`.
  - Sets `confirmedById = viewer`, `confirmedAt = now`.
  - Self-confirm blocked: `reportedById == viewer` → `SelfConfirmBlockedError` (League Admin override bypasses this; admin's userId recorded as `confirmedById` for audit).
  - Fires notification #17 `GAME_RESULT_CONFIRMED` to both teams' members.
  - Winner then counts in `Season.standings` (derived via `GameOutcomeService`).

- `disputeGameResult(input: { gameId, note: String? }): DisputeGameResultResult!`
  - Authorized: opposing team's captain (Cerbos `game_result.dispute`).
  - Requires `GameResult` exists and `confirmedAt IS NULL`.
  - Deletes the `GameResult` row (dispute is terminal). Reporter must enter corrected scores + re-report.
  - Fires notification to `reportedById` + League Admins.
  - Rate-limited: 1 dispute per `(gameId, viewer)` per 24h.

**v1 cuts (explicit):** no "home and away both enter scores before confirm" flow; no appeals beyond single dispute; no result re-open once confirmed (admin must delete the result row directly if correction needed — rare operation via Cerbos admin override).

### 4.7 Mutations — LeagueTeam & LeaguePlayer

Teams:
- `createLeagueTeam(input): CreateLeagueTeamResult!`
- `updateLeagueTeam(input): UpdateLeagueTeamResult!` — `@Version`
- `deleteLeagueTeam(teamId): DeleteLeagueTeamResult!`
- `setLeagueTeamCaptain(input: { teamId, captainUserId: ID }): SetLeagueTeamCaptainResult!`
- `copyTeamsFromPreviousSeason(input: { sourceSeasonId, targetSeasonId, teamIds: [ID!]?, carryCaptains: Boolean = true, dryRun: Boolean = false }): CopyTeamsFromPreviousSeasonResult!`

Players:
- `createLeaguePlaceholderPlayer(input): CreateLeaguePlaceholderPlayerResult!`
- `updateLeaguePlaceholderPlayer(input): UpdateLeaguePlaceholderPlayerResult!`
- `deleteLeaguePlaceholderPlayer(playerId): DeleteLeaguePlaceholderPlayerResult!`
- `addLeaguePlayerToTeam(input: { teamId, playerId }): AddLeaguePlayerToTeamResult!`
- `removeLeaguePlayerFromTeam(input: { teamId, playerId }): RemoveLeaguePlayerFromTeamResult!`
- `removeLeaguePlayer(input): RemoveLeaguePlayerResult!`
- `swapLeagueTeamPlayer(input: { teamId, fromPlayerId, toPlayerId }): SwapLeagueTeamPlayerResult!`

### 4.8 Mutations — GroupPlayer (placeholders only)

- `createGroupPlaceholderPlayer(input): CreateGroupPlaceholderPlayerResult!`
- `updateGroupPlaceholderPlayer(input): UpdateGroupPlaceholderPlayerResult!`
- `deleteGroupPlaceholderPlayer(playerId): DeleteGroupPlaceholderPlayerResult!`
- `removeGroupPlayer(input): RemoveGroupPlayerResult!`

### 4.9 Mutations — GameSeries

- `createGameSeries(input): CreateGameSeriesResult!`
- `updateGameSeries(input): UpdateGameSeriesResult!` — `@Version`
- `endGameSeries(seriesId): EndGameSeriesResult!`
- `addGameSeriesSkipDate(input): AddGameSeriesSkipDateResult!`
- `removeGameSeriesSkipDate(input): RemoveGameSeriesSkipDateResult!`
- `createGameFromSeriesOccurrence(input): CreateGameFromSeriesOccurrenceResult!` — idempotent on `(seriesId, localOccurrenceDate)`

**Materialization rule:** atomic creation of:
1. `Game` with `groupId`, `sourceSeriesId`, `sourceOccurrenceDate`, `status = SCHEDULED`
2. All YES `OccurrenceRsvp`s converted to `GameParticipant` rows
3. Non-null `guestName` fields auto-create `core.GuestParticipant` rows
4. All `OccurrenceRsvp`s get `resolvedToGameId` set
5. Notification #13 `PRE_GAME_REMINDER` scheduled 2h before `startInstant`

### 4.10 Mutations — RSVP

- `upsertOccurrenceRsvp(input): UpsertOccurrenceRsvpResult!` — upsert of the caller's own row (`answer: YES|NO|MAYBE`, optional `guestName` with YES). Result: `rsvp` (its `status` is the actual status), `wasWaitlisted`. Flips STANDING_DERIVED → EXPLICIT on user-initiated writes.
- `removeOccurrenceRsvp(input): RemoveOccurrenceRsvpResult!` — result `rsvp` is null (non-responder) or the row re-derived from the caller's standing RSVP.
- `withdrawFromOccurrence(input): WithdrawFromOccurrenceResult!` *(PR 10)* — post-materialization dropout of the caller's YES/WAITLIST row; promotes the waitlist; swaps participants on singles games.
- `upsertStandingRsvp(input): UpsertStandingRsvpResult!` — applies immediately.
- `removeStandingRsvp(seriesId): RemoveStandingRsvpResult!`

### 4.11 Mutations — Invitations & Links

- `sendInvitations(input): SendInvitationsResult!` — batch cap 200.
- `resendInvitation(invitationId): ResendInvitationResult!`
- `revokeInvitation(invitationId): RevokeInvitationResult!`
- `acceptInvitation(input: { invitationId } | { token } @oneOf): AcceptInvitationResult!`
- `declineInvitation(invitationId): DeclineInvitationResult!`
- `createInviteLink(input): CreateInviteLinkResult!`
- `revokeInviteLink(linkId): RevokeInviteLinkResult!`
- `redeemInviteLink(input: { token }): RedeemInviteLinkResult!`

### 4.12 Mutations — Game Issue Reports

`reportGameIssue(input: { gameId, concernType: GameIssueConcernType!, note: String? }): ReportGameIssueResult!` — fires notification #15. Rate-limited.

*(Amended by PR 11 spec.)* `GameIssueConcernType { INCORRECT_SCORE, INCORRECT_SCHEDULE, INCORRECT_ROSTER,
CONDUCT, OTHER }`; `note` ≤ 1000 characters; `ReportGameIssueResult = ReportGameIssueResponse |
GameNotFoundError | RateLimitError` (a game the caller cannot read is reported as `GameNotFoundError`).
Rate limit is 3 per reporter per 24 h. Any user who can read the game may report.

### 4.13 Standings

`Season.standings: [StandingRow!]!` — query-time aggregation from Games where `seasonId = :id` AND (`Game.status = FORFEITED` OR `GameResult.confirmedAt IS NOT NULL`).

```
type StandingRow {
  rank: Int!                  # 1-based; shared rank on Win% ties
  team: LeagueTeam!
  gamesPlayed: Int!
  wins: Int!
  losses: Int!
  draws: Int!
  winPct: Float!
}
```

**Winner resolution per-game:**
- FORFEITED: `GameResult.forfeitWinnerTeamInstanceId` (direct)
- Confirmed non-forfeit: call `core.GameOutcomeService.getGameWinner(gameId)`:
  - Returns winning `TeamInstance.id` → wins for that team's `sourceTeamId`, loss for the other
  - Returns empty (draw) → `draws` increments for both
- Unconfirmed: game not counted in standings.

Sort: `winPct DESC, team.name ASC`. No tie-breakers beyond name.

Draw math: `winPct = wins / gamesPlayed` (draws in denominator only).

**Groups have no standings** — no Seasons, no standings query.

### 4.14 Error Types

- `OrganizationNotFoundError` / `LeagueNotFoundError` / `GroupNotFoundError` / `SeasonNotFoundError` / `LeagueTeamNotFoundError` / `LeaguePlayerNotFoundError` / `GroupPlayerNotFoundError`
- `InvitationNotFoundError` / `InvitationExpiredError` / `InvitationAlreadyResolvedError`
- `InviteLinkNotFoundError` / `InviteLinkExhaustedError` / `InviteLinkExpiredError` / `InviteLinkRevokedError`
- `GameSeriesNotFoundError` / `OccurrenceAlreadyMaterializedError` / `OccurrenceSkippedError` / `RRuleInvalidError`
- `DuplicatePlayerError` / `DuplicateSeasonNameError`
- `SlugUnavailableError` / `SportTypeImmutableError`
- `LeagueArchivedError` / `GroupArchivedError` / `SeasonNotMutableError` / `SeasonHasReferencedGamesError`
- `InsufficientLeagueRoleError` / `InsufficientGroupRoleError` / `InsufficientOrganizationRoleError`
- `LastAdminError` / `StaleWriteError`
- `PlaceholderHasReferencesError` / `CrossLeaguePlayerError` / `InvalidTimezoneError`
- `RateLimitError` — `sendInvitations`, `resendInvitation`, `reportGameIssue`, `disputeGameResult`
- `GameResultAlreadyConfirmedError` — re-report a confirmed result
- `GameResultNotReportedError` — confirm/dispute before report
- `SelfConfirmBlockedError` — same user reports and confirms (League, non-admin)
- `ScoreNotEnteredError` — `reportGameResult` when sport-specific team metadata hasn't been updated yet

### 4.15 Subscriptions

None for v1 beyond existing `notificationEvents(userId)`. Chat messaging subscriptions live in `notification` module, unchanged.

### 4.16 InvitePreview

```
type InvitePreview {
  ownerName: String!
  ownerType: OwnerType!
  sport: SportType
  memberCount: Int!            # exact for PUBLIC Leagues; coarsened (round down to nearest 5, min 5) for UNLISTED
  invitedByUser: PublicUserSummary
  displayAdmins: [PublicUserSummary!]!
  status: InviteStatus!
  expiresAt: DateTime
  usesRemaining: Int
}
```

### 4.17 iCal Calendar Sync (REST, not GraphQL)

Two REST endpoints in a new `league/ical/` package (amended in PR 13):

- `GET /ical/league/{orgSlug}/{leagueSlug}.ics[?token=]` — RFC 5545 `VEVENT`s for every Game in the League (all seasons, all statuses) starting within ±90 days of now. League slugs are unique per org only, hence the nested path.
- `GET /ical/group/{groupSlug}.ics?token=` — `VEVENT`s for the Group's Games starting within ±90 days, plus future (not yet ended, starting within 90 days) virtual `GameSeriesOccurrence`s of its ACTIVE series.

**Token:** one per user, 256-bit, stored in `user_ical_token` (not on `playground_user`). Exposed only on the self-only `CurrentUser.icalToken` (created on first read); rotated by the `rotateIcalToken` mutation, which invalidates the old token on the next request. Read-only access from any calendar client (Google Calendar, Outlook, Apple Calendar).

**Access control (Cerbos `read`, evaluated live per request):**
- PUBLIC league → anyone, **no token needed**. A shared "subscribe" link must not carry the sharer's token, which unlocks every private feed they can read; the frontend always builds the token-less URL for PUBLIC leagues, even for logged-in users. No block rule.
- UNLISTED league → active members + admins of the owning org. Group → active members.
- A missing or unrecognised token reads as anonymous (so a rotated-away token on a PUBLIC league keeps showing public data).

**Non-success responses.** An unknown organization / league / group slug, a missing, blank or unrecognised token, and a token whose user may not read the aggregate all return HTTP 200 with a valid, empty calendar named "Playground". These cases are indistinguishable — same status, headers and body. Rationale: calendar clients keep the last fetched events on any error, so a rotated-away or revoked subscription must clear itself rather than freeze stale (possibly cancelled) games, and responses must not reveal whether a private slug exists. No placeholder or informational events are emitted. A removed member's next refresh is therefore empty.

**League feed scope.** The league feed contains every game in the league, identical for every reader who may read it — intended for league admins and public followers. Per-player filtering is out of scope for v1; a personal "My games" feed is the top-priority follow-up (§12).

**Content:**
- `SUMMARY`: league game with exactly two teams → "Red vs Blue — Basketball" (home first); other league games → "{league} — {Sport}"; series occurrences (virtual or materialized) → "{series name, else group name} — {Sport}"; other group games → "{group} — {Sport}". Cancelled / forfeited games and skipped occurrences stay in the feed with `STATUS:CANCELLED` and a "Cancelled: " / "Forfeited: " prefix.
- `DTSTART` / `DTEND`: UTC. A game with no end (league games) or an end not after its start → start + 2h.
- `LOCATION`: the game's `Location` (name + address), else `GameSeries.locationName`, else omitted.
- `DESCRIPTION`: league · season (or group) name, then "Open in Playground: {url}" — Google / Outlook don't show `URL`.
- `UID`: `game-{id}@sports-playground.fyi`; series occurrences use `series-{seriesId}-{date}@sports-playground.fyi` whether virtual or materialized, so materializing updates the event in place.
- `URL`: the game page; the group page for virtual occurrences.
- Archived leagues / groups are still served. Ending a series (incl. via group archive) stops its virtual dates; its materialized games remain.
- The calendar is a convenience copy: clients refresh on their own schedule (Apple / Outlook honour a 1h hint; Google every ~8–24h). Push notifications are the source of truth for last-minute changes.

**v1 cuts:** no writeback (calendar client edits don't propagate). No attendee RSVP sync (calendar clients would need CalDAV). Single per-user token (no per-device).

---

## 5. Authorization (Cerbos)

**Scope model:** Organization → League → Season (organized); Group standalone. Org Admin ⇒ implicit Admin on all Leagues in the Org ⇒ implicit Admin on all Seasons. Derived role `org_derived_admin`.

**Principal attributes:**
- `orgAdminIds: Set<Long>`
- `leagueRoles: Map<Long, LeagueRole>`
- `groupRoles: Map<Long, GroupRole>`
- `captainOfLeagueTeamIds: Set<Long>` — for `game_result.confirm` / `dispute` checks (the only Cerbos principal attr derived from `LeagueTeam.captainUserId`)

**Resource kinds (16):**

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
11. `game_series` — *(PR 10)* also carries the member-level RSVP verbs `rsvp` / `withdraw_rsvp` / `standing_rsvp`
12. ~~`occurrence_rsvp`~~ — *(PR 10)* not a separate kind; see 11
13. ~~`standing_rsvp`~~ — *(PR 10)* not a separate kind; see 11
14. `invitation`
15. `invite_link`
16. **`game_result`** — report / confirm / dispute / read. League-owned. Derived from game's `leagueId` (and thence season, org). `confirm` / `dispute` require principal to be captain of the opposing team OR League admin.

Chat Cerbos policies live in `notification` module (existing).

**Token-gated:** `acceptInvitation(token)`, `redeemInviteLink(token)`. iCal feed: the token identifies the user, then Cerbos `read` on the league / group decides (§4.17).

---

## 6. Cross-Module Events

Published via `publishAfterCommit`:

- Organization: `OrganizationCreatedEvent` / `OrganizationArchivedEvent` / `OrganizationAdminAddedEvent` / `OrganizationAdminRemovedEvent`
- League: `LeagueCreatedEvent { leagueId, chatRoomId, createdById }` / `LeagueArchivedEvent` / `LeagueMembershipChangedEvent { leagueId, addedUserIds, removedUserIds, roleChanges }` — consumed by `notification.ChatRoomSyncListener`
- Season: `SeasonCreatedEvent` / `SeasonStatusChangedEvent`
- LeagueTeam: `LeagueTeamCreatedEvent` / `LeagueTeamDeletedEvent` / `LeagueTeamRosterChangedEvent` / `LeagueTeamCaptainChangedEvent`
- LeaguePlayer: `LeaguePlayerAddedEvent` / `LeaguePlayerRemovedEvent` / `LeaguePlayerSwappedEvent`
- Group: `GroupCreatedEvent { groupId, chatRoomId, createdById }` / `GroupArchivedEvent { cascadedSeriesIds: [Long!] }` / `GroupMembershipChangedEvent`
- GroupPlayer: `GroupPlayerAddedEvent` / `GroupPlayerRemovedEvent`
- GameSeries: `GameSeriesCreatedEvent` / `GameSeriesUpdatedEvent` / `GameSeriesEndedEvent` / `OccurrenceMaterializedEvent`
- RSVP: `OccurrenceRsvpChangedEvent` / `WaitlistPromotedEvent` / `StandingRsvpChangedEvent`
- Schedule: `GameScheduledEvent` / `GameRescheduledEvent` / `GameCancelledEvent` / `GameForfeitedEvent` / `TeamInstanceRefreshedFromTemplateEvent`
- Game result (league-owned): `GameResultReportedEvent { gameId, reportedById }` / `GameResultConfirmedEvent { gameId, reportedById, confirmedById }` / `GameResultDisputedEvent { gameId, reportedById, disputedById, note? }`
- Invitation: `InvitationSentEvent` / `InvitationAcceptedEvent` / `InvitationRevokedEvent`
- InviteLink: `InviteLinkCreatedEvent` / `InviteLinkRedeemedEvent` / `InviteLinkRevokedEvent`
- Game issue: `GameIssueReportedEvent`

*(Amended by PR 11 spec.)* `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` carry
`{ aggregateId, added: [(userId, role)], removedUserIds, roleChanges, actorUserId? }`; both are consumed
by `league.listener.LeagueChatRoomSyncListener` (not a `notification`-module listener — that would be a
module cycle) and by the notification fan-out. The invitation events are `InvitationSentEvent`,
`InvitationAcceptedEvent`, `InvitationDeclinedEvent`, `InviteLinkRedeemedEvent`;
`InvitationRevokedEvent` / `InviteLinkCreatedEvent` / `InviteLinkRevokedEvent` are not created (no
consumer). `GameIssueReportedEvent` is `{ gameId, leagueId?, groupId?, reporterUserId, concernType, note? }`.

---

## 7. Optimistic Concurrency

`@Version` on: `updateLeague`, `updateOrganization`, `updateSeason`, `updateGroup`, `updateLeagueTeam`, `updateGameSeries`, `rescheduleGame`, `cancelGame`.

Not applied to: invitations, link redemption, RSVP upserts, membership adds, player-move, `setSeasonStatus`, `reportGameResult` / `confirmGameResult` / `disputeGameResult` (small race windows; overwrites have defined semantics).

---

## 8. Notifications (v1)

| # | Type | Channel | Recipient |
|---|---|---|---|
| 1 | `INVITATION_RECEIVED` | in-app + email | invitee |
| 2 | `INVITATION_ACCEPTED` | in-app | inviter |
| 3 | `INVITATION_DECLINED` | in-app | inviter (direct-add only) |
| 4 | `INVITE_LINK_REDEEMED` | in-app | link issuer |
| 5 | `LEAGUE_MEMBER_ADDED` / `GROUP_MEMBER_ADDED` | in-app | new member |
| 6 | `LEAGUE_MEMBER_REMOVED` / `GROUP_MEMBER_REMOVED` | in-app | removed member |
| 7 | `SEASON_STATUS_CHANGED` | in-app | League members |
| 8 | `GAME_SCHEDULED` | in-app | game participants |
| 9 | `GAME_RESCHEDULED` | in-app | game participants |
| 10 | `GAME_CANCELLED` | in-app | game participants |
| 11 | `GAME_FORFEITED` | in-app | game participants + Team captains (deduped) |
| 12 | `GAME_SERIES_OCCURRENCE_UPCOMING` | in-app | Group members |
| 13 | `PRE_GAME_REMINDER` | in-app | RSVP'd YES + non-responders; 2h before `startInstant` |
| 14 | `RSVP_WAITLIST_PROMOTED` | in-app | promoted user |
| 15 | `GAME_ISSUE_REPORTED` | in-app | owning-aggregate admins + Game scorekeeper |
| 16 | `GAME_RESULT_REPORTED` | in-app | opposing team's captain (League games) |
| 17 | `GAME_RESULT_CONFIRMED` | in-app | all game participants + League admins |

**17 types total.** Per-event fan-out (no daily rollup in v1).

*(Amended by PR 11 spec.)*
- **Actor rule:** the user who caused an event never receives the notification it caused (e.g. a
  member who leaves gets no #6; a league creator gets no #5).
- #1: email channel deferred — v1 is in-app only, so an email-only invitee gets no notification.
- #5 / #6 are two templates each (league + group), so the catalog is 19 templates; #12 / #13 land in
  PR 12.
- #15: "Game scorekeeper" = the game's `OWNER` + `EDITOR` members; "owning-aggregate admins" = league
  ADMINs for a league game, group ADMINs for a group game, none for a standalone game.
- #16: "opposing team's captain" = every captain of the game's teams minus the reporter (the opposing
  captain when a captain reports, both captains otherwise).
- Role changes (promote / demote) send no notification; they only drive chat sync.

*(Amended by PR 12 spec.)*
- #12: sent ~24 h before each occurrence of an ACTIVE series (rolling, hourly) — not for occurrences
  already within 2 h, which get only #13. Audience before materialization: active members minus those
  whose live RSVP is NO; after: the attendees (YES responders ∪ the game's roster).
- #13: ~2 h before every SCHEDULED occurrence or game (every 15 min). Group audience before
  materialization: YES + MAYBE + members with no RSVP; after: the attendees. WAITLIST never gets #13.
  **League games are included** (both rosters) as a separate template, so #13 is two templates and
  the catalog is 20 templates. A materialized game is reminded from its own row, whatever the series
  status and however far it moved from its source date.
- #12 / #13 link the **live** occurrence (current start, skip state, materialized game, RSVPs); a
  date skipped after #12 sends no separate notice — the link shows it as skipped. Neither is re-sent
  when a start time changes after it went out.

Chat messaging notifications (new DM, @mention) live in `notification` module (existing) and are not listed here.

---

## 9. Migration Strategy

Single V1 Flyway. New tables for all entities above plus `game_result`. Column additions on existing `game` (`leagueId`, `groupId`, `seasonId`, `sourceSeriesId`, `sourceOccurrenceDate`, new `FORFEITED` status enum value) and `team_instance` (`sourceTeamId`, `color`).

New ChatRoom subclass discriminators (`LEAGUE`, `CASUAL_GROUP`) added to existing `chat_room` table. New columns on `chat_room` for `league_id` (nullable) and `group_id` (nullable); CHECK constraint that at most one is set (and only for the new discriminator values).

New table `user_ical_token(user_id PK → playground_user ON DELETE CASCADE, token UNIQUE, created_at)`.

CHECK constraints:
- `game(source_series_id, source_occurrence_date)` atomic-or-null
- `invitation(email, invitee_user_id)` exactly-one-non-null
- `occurrence_rsvp(source)` NOT NULL
- `game_result`: self-confirm blocked at application layer (not DB, due to forfeit bypass)

Polymorphic `(owner_type, owner_id)` on `invitation` and `invite_link` — app-layer referential integrity.

No data migration — pre-revenue.

---

## 10. Slug Strategy

- `Organization.slug`: globally unique.
- `League.slug`: unique within `organizationId`.
- `Group.slug`: globally unique.
- Slugs immutable post-create.
- Reserved: `admin`, `api`, `new`, `org`, `league`, `group`, `settings`, `health`, `graphql`, `.well-known`, `ical`.

URL shapes:
- Organized: `/org/{orgSlug}/league/{leagueSlug}`
- Casual: `/group/{groupSlug}`
- iCal: `/ical/league/{orgSlug}/{leagueSlug}.ics` and `/ical/group/{groupSlug}.ics` (token in query string; optional for PUBLIC leagues)

---

## 11. Impact on Existing Features

- **`core` module:**
  - `Game`: gains `leagueId`, `groupId`, `seasonId`, `sourceSeriesId`, `sourceOccurrenceDate` columns; `status` enum gains `FORFEITED`; gains resolvers `viewerCanRaiseFlag`, `viewerCanReportResult`, `viewerCanConfirmResult`, `viewerGameRole`, and `result: GameResult` (league contributes).
  - **`GameOutcomeService`** (new, small): sport-polymorphic `getGameWinner(gameId): Optional<Long>` reading from `*TeamMetadata`. Dispatches on `Game.sportType`. Owned by `core` (reads core's own tables). Consumed by league's standings. Small work item with ~6 sport branches.
  - **Migration dependency:** the deprecated `BasketballGameListener` + score-from-stats aggregation path is being removed in favor of direct `core.sport.*TeamMetadata` reads. Leagues should depend on the post-migration state; coordinate with core module owner on timing.
  - `TeamInstance`: gains `sourceTeamId` (loose ref) + `color` snapshot.
  - `Location`: gains `timezone: String?` validated against `ZoneId.getAvailableZoneIds()`.
  - **`GuestParticipant`**: new `GameParticipant` implementor. `addGuestToGame` / `removeGuestFromGame` mutations. Auto-created at materialization from `OccurrenceRsvp.guestName`.
  - **Score entry path unchanged:** `ParticipantMetadataService.updateTeamMetadata(...)` remains the single mutation for sport-specific scores. Leagues doesn't add a wrapper.

- **`user` module:**
  - Adds `PublicUserSummary`, `myOrganizations` / `myLeagues` / `myGroups` queries.
  - **iCal token** in `user_ical_token`; `CurrentUser.icalToken` (lazily created) + `rotateIcalToken` mutation.

- **`notification` module:**
  - 17 new `NotificationType` values (§8). Per-event fan-out.
  - Two new `ChatRoom` subclasses: `LeagueChatRoom` (discriminator `LEAGUE`, column `league_id`), `CasualGroupChatRoom` (discriminator `CASUAL_GROUP`, column `group_id`).
  - New listener `ChatRoomSyncListener` consumes `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` to add/remove/role-update `ChatRoomMember` rows. Maps aggregate ADMIN → `ChatRoomRole.ADMIN`; MEMBER → `ChatRoomRole.MEMBER`; no `OWNER` for aggregate-owned chats.
  - Moderation (delete message, remove member, promote/demote) inherits existing notification mutations.
  - No new messaging primitives added by leagues.

- **Cerbos:** 16 new policy files. Principal attribute fetcher provides `orgAdminIds`, `leagueRoles`, `groupRoles`, `captainOfLeagueTeamIds`.

- **Quartz:** 5 new jobs — `SeasonAutoTransitionJob`, `InvitationExpirySweepJob`, `PreGameReminderJob`, `GameSeriesUpcomingNotificationJob`, `StandingRsvpMaterializationJob`.

- **iCal feed:** new `league/ical/` package with 2 REST endpoints. Identifies the user via the `?token=` query param (optional for PUBLIC leagues), authorizes through Cerbos. ±90-day window per feed.

---

## 12. Not in v1

**Roadmap items (named to avoid "surprise gaps"):**
- Free-agent pool (`LeaguePlayer.isFreeAgent`).
- `GameSeries.locationId` FK promotion from free-text.
- Invite-link approval flow (`InviteLink.requiresApproval`).
- Attendance resolvers (`LeagueMembership.gamesPlayed/Absent`, `GroupMembership.attendanceRate`).
- Per-game chat (beyond aggregate-level).
- Chat mute primitive (currently: remove-and-re-add).

**Cuts from prior rounds:**
- Divisions / skill tiers (run as multiple Seasons).
- Playoff brackets, `Season.playoffTeamCount`, `isAbovePlayoffCut`.
- Season Recap / archival snapshots.
- `GameCorrectionFlag` entity + lifecycle (replaced by `reportGameIssue`).
- `LeagueTagProposal` (Rick edits `Game.leagueId` directly).
- `GroupTeam` + `GroupTeamRoster` + `GameSeries.boundTeamIds` (teams picked at game time).
- Daily-rollup notification batching.
- `Season.DRAFT` status + `statusSource` + `revertSeasonStatusToAuto`.
- `organizationsNearby` query + `Organization.locationId` FK.
- `Invitation.batchId` column.
- `League.viewerCanTag`.
- Unavailability declarations.
- Captain-as-Cerbos-role (captain is display-only; the only exception is `captainOfLeagueTeamIds` derivation for `game_result.confirm`).
- Roster caps.
- Per-league notification preferences / per-league profile visibility (both global).
- Bulk schedule mutations.
- Audit-trail resolvers.
- SMTP bounce handling.
- Guest RSVP as separate entity (free-text `guestName`).
- Per-occurrence chat auto-creation.
- RSVP-nudge as separate notification.
- GameSeries `teamAssignmentPolicy`.
- Admin message on schedule-change notifications.
- Pre-game reminder per-series timing config (fixed 2h).
- Standings tie-breakers beyond name.
- Cross-league Player sharing.
- Auto-link placeholder → real user on signup.
- CSV roster import.
- Weekly digest notifications.
- `GameSeries.nextOccurrence` convenience resolver.
- Appeals workflow beyond single `disputeGameResult`.
- Per-player stats surfacing in standings.
- Score reporting for Group games (not needed; `updateTeamMetadata` suffices).
- iCal writeback / CalDAV / per-device tokens.
- **Personal "My games" iCal feed — top-priority follow-up.** One per-user, token-gated subscription covering league games where the user is on a participating team plus their groups' games and occurrences. Does not replace the per-aggregate feeds (admins / public followers need them). Open: include every group's occurrences, or only RSVP YES / standing RSVP? Keep games of teams the user has left?

---

## 13. Open Questions

- **Q0 (non-blocking):** SMTP deliverability verification before invitation flow ships.
- **Q1 (resolved):** Series sport overrides Group sport.
- **Q2 (resolved):** Admin-who-is-game-participant raising `reportGameIssue` follows normal flow.
- **Q3 (resolved):** GameSeries upcoming cap 100 per query.
- **Q4 (resolved):** Redeem-by-existing-member is no-op.
- **Q5 (resolved):** Route mapping — `/group/{slug}` casual; `/org/{orgSlug}/league/{slug}` organized.
- **Q6 (resolved):** Player removal doesn't cascade to Membership.
- **Q7 (resolved):** Schedule notifications participants-only. `GAME_SERIES_OCCURRENCE_UPCOMING` all-Group-members.
- **Q8 (non-blocking):** `Group.visibility = PUBLIC`? No. Enum field kept for future.
- **Q9 (resolved, v4):** ChatRoom naming — new subclasses `LeagueChatRoom` and `CasualGroupChatRoom` (avoids collision with existing generic `GroupChatRoom`).
- **Q10 (non-blocking):** Draw math — `winPct = wins / gamesPlayed` (draws in denominator). Confirm with sport owners when per-sport standings rules land.
- **Q11 (resolved, v4):** Chat moderation inherits from `notification` module (`deleteChatMessage`, `removeChatRoomMember`, `updateChatRoomMemberRole`). No mute concept — use remove-and-re-add. No leagues-module surface for moderation.
- **Q12 (new, non-blocking):** `core.GameOutcomeService` implementation per sport. Basketball: highest `score`. Pickleball: highest `gamesWon`. Tennis/volleyball: most sets won. Football/baseball: highest runs/points. Confirm with core module owner before leagues module depends on this service.
- **Q13 (new, non-blocking):** `BasketballGameListener` migration timing. Leagues module's standings depend on the post-migration state (score from `*TeamMetadata`, not `SUM(BasketballStats.points)`). Confirm migration completes before leagues PRs merge.

---

## 14. Handoff Checklist

- Frontend absorbs two top-level types (`League`, `Group`), distinct URL shapes, distinct search/nav surfaces.
- Frontend wires merged `Invitation` entity.
- Frontend wires League and Group chat UI into existing `notification` module chat components (one new `ownerType` enum value).
- Frontend drops: Division picker, captain-as-role UI, unavailability screens, forfeit details, per-league notification prefs, per-league profile visibility, standings cut-line, correction-flag inbox, bulk-reschedule UX, tag-proposal UI, GroupTeam rostering UI, organizationsNearby discovery, batchId references.
- Frontend keeps: standing RSVPs, pre-game reminder (adaptive copy), placeholder players + swap, email + link invites (Sent/Accepted), viewer-scoped fields, Group creation with mandatory timezone.
- Frontend adds v3–v4: score-report flow (`reportGameResult` → `confirmGameResult` | `disputeGameResult`) — score entry uses existing `updateTeamMetadata` first, then the new workflow mutations.
- Frontend adds v4: iCal subscribe UI — copy-link + rotate-token UX in user settings. PUBLIC league "Subscribe" always builds the token-less URL; the league button reads "Subscribe to all league games"; rotate confirmation: "Your existing calendar subscriptions will go blank on their next refresh (Google: up to 24h). Remove them from your calendar app and re-add using the new links."
- Frontend constrains GameSeries RRULE picker to WEEKLY, INTERVAL ∈ {1, 2}.
- Backend implementer verifies SMTP before invitation ships.
- **Backend coordinates with `core` module owner on:** `GameOutcomeService` (new, polymorphic winner resolver), completion of the `BasketballGameListener` → `*TeamMetadata` migration, `GuestParticipant`, `TeamInstance.color` / `sourceTeamId`, `Location.timezone`, Game column additions. Leagues depends on this.
- **Backend coordinates with `notification` module owner on:** `LeagueChatRoom` and `CasualGroupChatRoom` subclass registration in the SINGLE_TABLE hierarchy, `ChatRoomSyncListener` placement (notification module or leagues?), chat-room provisioning on League/Group creation.
- **Backend coordinates with `user` module owner on:** `user_ical_token` table, `CurrentUser.icalToken` + `rotateIcalToken` (landed in PR 13).
- Phase-0 RFC (`../0103-phase0/phase0-user-player-consolidation.md`) lands first. `LeagueProfileVisibility` reference already amended out.
- Backend owns: schema (single V1 Flyway incl. `game_result`), Cerbos policies (16 kinds), events, notification fan-out, Season auto-transition, RRULE expansion + materialization, standings query (confirmed-result filter, `GameOutcomeService` winner derivation), Invitation lifecycle with auto-`LeaguePlayer` creation, InviteLink lifecycle, RSVP + StandingRsvp + waitlist + STANDING_DERIVED sweep, pre-game reminder job, game-issue notification, game-result two-step flow, iCal REST endpoints.
