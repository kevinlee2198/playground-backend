# Leagues Backend — Implementation Plan

**Date:** 2026-04-16
**Status:** Draft — PR-by-PR execution plan. Usable as a kanban backlog.
**References:**
- Requirements: `./requirements.md` (v4, post-architecture-review)
- Design: `./design.md` (post-review)
- Phase 0 prerequisite: `../0103-phase0/phase0-user-player-consolidation.md` + `../0103-phase0/phase0-implementation-plan.md`
- V1 Flyway: `/src/main/resources/db/migration/V1__initial_schema.sql`
- Project conventions: `/CLAUDE.md`

**Prerequisites (must land before PR 1 of this plan):**
1. Phase 0 RFC merged (`core.Player` deleted, biometrics on `PlaygroundUser`, `GuestParticipant` in core).
2. Core-team dependencies partly in flight (see §2.2).

---

## 1. Overview

The leagues module introduces two top-level aggregates (`League`, `Group`) with shared primitives (Invitation, InviteLink, SlugGenerator, chat contribution, iCal). See requirements §1–§2 for product shape, design §1 for module layout. This plan sequences the work into **11 post-prerequisite PRs**, ordered so every PR is independently mergeable (compiles, passes spotless, has tests). (PRs 2 and 3 from an earlier revision — separate shared/competition and casual domain splits — were absorbed into PR 1.)

**Critical path (sequential):** PR 1 → PR 4 → PR 5 → PR 6 → PR 7 → PR 11/12/13.

**Parallelizable once PR 1 lands:**
- **PR 8, PR 9, PR 10** (casual service layers) are sequential within the casual track but can proceed alongside PR 6 / PR 7 on the competition track once PR 4 lands.
- **PR 11** (notification wiring) can land any time after PR 5/PR 8 (whichever creates chat rooms first) but is easier after both.
- **PR 12** (Quartz) can land any time after PR 7 (seasons) and PR 10 (RSVP sweep).
- **PR 13** (iCal) is a leaf — depends on PR 5 + PR 8 + PR 9 schedule reads but no downstream work.

**Rough sequencing:**

```
Prereqs → PR 1 ──► PR 4 ──► PR 5 ──► PR 6 ──► PR 7 ──┐
                      │                              │
                      └──► PR 8 ──► PR 9 ──► PR 10 ──┤
                                                    │
                     PR 11 (chat sync) ◄────────────┤
                     PR 12 (Quartz)    ◄────────────┤
                     PR 13 (iCal)      ◄────────────┘
```

Target totals per design §17: 11 leagues-module PRs. Target lines-of-Java per PR: 1.5k–4k; PR 1, PR 7, and PR 10 are the largest.

---

## 2. Prerequisites and coordinated cross-team work

### 2.1 Phase 0 (separate RFC — `0103-phase0/`)

**Must ship before PR 1.** Deletes `core.Player`, folds biometrics into `PlaygroundUser`, introduces `core.GuestParticipant`, registers the `Date` GraphQL scalar. All 15 tasks in `phase0-implementation-plan.md`.

**Acceptance gate for starting PR 1:** Phase 0 merged to `main`, `grep -rn "core.domain.Player" src/main/java` returns zero, `scalar Date` registered, `GuestParticipant` entity + repository exist.

### 2.2 Core-team work (must land before or during PR-sequence)

| Item | Blocks | Owner | Notes |
|---|---|---|---|
| **`core.GameOutcomeService`** (sport-polymorphic winner resolver reading `*TeamMetadata`) | **PR 7** (standings) | core | Interface must exist at PR 1 stub level so league's repositories compile. Implementation can trail until PR 7 merges. |
| **`BasketballGameListener` removal** (deprecated score-from-stats path) | PR 7 (accurate standings) | core | Coordination only — leagues reads `core.sport.*TeamMetadata` directly via `GameOutcomeService`. Must complete before PR 7 merges to main. |
| **`core.GuestParticipant`** entity + `addGuestToGame` mutation | PR 9 (materialization auto-promotes `OccurrenceRsvp.guestName`) | core | Already in Phase 0. |
| **`core.Game` column additions** (`leagueId`, `groupId`, `seasonId`, `sourceSeriesId`, `sourceOccurrenceDate`, `FORFEITED` status value) | PR 1 (Flyway), PR 5+ | core + leagues | DDL appended to `V1__initial_schema.sql` in **PR 1**; JPA `Game` entity updates (`@Column` additions + enum value) land in PR 1 as well since the entity is core-owned. Leagues PRs assume these columns exist. |
| **`core.TeamInstance.sourceTeamId` + `color`** | PR 1, PR 6 (team creation stamps color) | core + leagues | DDL in PR 1. Entity column additions in PR 1. |
| **`core.Location.timezone`** validation against `ZoneId.getAvailableZoneIds()` | PR 1 | core | Column may already exist (design §2.19); PR 1 adds `IF NOT EXISTS` and application-layer validation helper. |

### 2.3 User-module work

- **`User.icalToken: String?`** column (unique index) + `rotateIcalToken` mutation. **Recommendation:** land inline with PR 13 (iCal) so it ships atomically with the feature that consumes it. The column addition lands in `V1__initial_schema.sql` via PR 1. The mutation is exported by the `user` module in PR 13.

### 2.4 Notification-module work (contributed from leagues)

| Item | PR | Notes |
|---|---|---|
| **`LeagueChatRoom` SINGLE_TABLE subclass** (discriminator `LEAGUE`, column `league_id`) | PR 1 (DDL) + PR 5 (JPA entity in `notification.domain` package) | Entity lives in `notification` module per design §3.4. League module holds FK `Long chatRoomId` only. |
| **`CasualGroupChatRoom` subclass** (discriminator `CASUAL_GROUP`, column `group_id`) | PR 1 + PR 8 | Named to avoid colliding with existing generic `GroupChatRoom` (Q9, requirements §3.9). |
| **`ChatRoomService.createLeagueChatRoom(leagueId, creatorUserId)` / `createCasualGroupChatRoom(...)`** factory methods | PR 5 (League) + PR 8 (Group) | Called atomically inside `LeagueService.createLeague` / `GroupService.createGroup`. |
| **`LeagueChatRoomSyncListener`** in `notification.listener` package | PR 11 | Consumes `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent`, calls `ChatRoomMemberService` add/remove/update. Design §9.3. |
| **Exported interfaces `LeagueChatRoomLookup` / `GroupChatRoomLookup`** (in `league/shared/api` or equivalent) | PR 5 + PR 8 | Read-only interface — `getChatRoomId(ownerId): Long`. Consumed by notification module; keeps module boundary clean. |

---

## 3. PR-by-PR plan

### Catalog

| # | Title | Depends on | Size |
|---|---|---|---|
| 1 | Schema + Entities + Core Changes (V1 additions, all JPA entities, all repositories, `package-info.java`) | Prereqs | XL |
| 2 | *(absorbed into PR 1 — see revised PR 1 scope)* | — | — |
| 3 | *(absorbed into PR 1 — see revised PR 1 scope)* | — | — |
| 4 | Shared — Invitation + InviteLink service/controller/Cerbos | PR 1 | L |
| 5 | Competition — Organization + League + Season + chat provisioning | PR 1, PR 4 | L |
| 6 | Competition — LeagueTeam + LeaguePlayer + copyTeamsFromPreviousSeason | PR 5 | M |
| 7 | Competition — Schedule + Forfeit + GameResult + Standings | PR 6, core.GameOutcomeService | L |
| 8 | Casual — Group + GroupMembership + GroupPlayer + chat provisioning | PR 1, PR 4 | M |
| 9 | Casual — GameSeries + RRULE expander + materialization | PR 8 | L |
| 10 | Casual — OccurrenceRsvp + StandingRsvp + waitlist | PR 9 | L |
| 11 | Notification wiring — 17 types, fan-out, chat sync | PR 5, PR 8 | M |
| 12 | Quartz — 5 jobs + supporting tables | PR 7, PR 10 | M |
| 13 | iCal — REST endpoints, serializer, icalToken + rotate | PR 5, PR 8, PR 9 | M |

---

### PR 1: Schema + Entities + Core Changes

**Depends on:** Phase 0 merged.

**Scope:** V1 schema additions, all JPA entities, all repositories, module `package-info.java`, and core-entity column additions — all bundled in a single PR so the module boots atomically. PRs 2 and 3 from earlier plan revisions (separate "Domain + Repositories" splits) are absorbed here.

#### 1a. Flyway — append to `V1__initial_schema.sql`

Per CLAUDE.md ("always add changes to the V1 flyway" — this app has no consumers), edit the existing `V1__initial_schema.sql` in place rather than chaining a V2. The dev DB is recreated on each `bootRun`.

- Sequences (one per league-owned table, `START WITH 1 INCREMENT BY 50 CACHE 50`).
- Tables: `organization`, `organization_admin`, `league`, `league_membership`, `season`, `league_team`, `league_team_roster`, `league_player`, `casual_group` (physical table name for `Group` — reserved word; JPA `@Table(name = "casual_group")`), `group_membership`, `group_player`, `game_series`, `occurrence_rsvp`, `standing_rsvp`, `invitation`, `invitation_token` index, `invite_link`, `invite_link_redemption`, `game_result`.
- **Match existing V1 conventions:** `TEXT` for string/enum columns (not `VARCHAR`); `geography(Point, 4326)` for geo (matches `location.geo`); `BIGINT` audit columns (`created_by`, `last_modified_by`); `TIMESTAMPTZ` audit timestamps.
- CHECK constraints: `invitation.recipient_exactly_one`, `invite_link.uses_consistent`, `season.dates_order`, `game_result.not_both_confirmed_and_disputed`, `chat_room.owner_by_type`, `game.source_series_atomic`, `game.league_or_group_not_both`.
- Partial unique indexes per design (`league_membership_active_uidx`, `invitation_pending_*_uidx`, etc.).
- Column additions to existing tables: `game.league_id`, `game.group_id`, `game.season_id`, `game.source_series_id`, `game.source_occurrence_date`; `team_instance.source_team_id`, `team_instance.color`; `location.timezone`; `playground_user.ical_token` (unique partial index); `chat_room.league_id`, `chat_room.group_id` with the owner-by-type CHECK.
- Supporting Quartz tables: `game_reminder_sent(game_id, reminder_type, offset_hours, sent_at)` unique on `(game_id, reminder_type, offset_hours)`; `game_series_upcoming_sent(series_id, local_occurrence_date)` unique. Landing here so PR 12 can wire the jobs without another DDL pass.

#### 1b. Core-entity changes (existing modules)

- `src/main/java/com/wilton/playground/core/domain/Game.java` — add 5 new `Long` / `LocalDate` fields + getters returning `Optional` per CLAUDE.md; add `FORFEITED` to `GameStatus` enum.
- `src/main/java/com/wilton/playground/core/domain/TeamInstance.java` — add `sourceTeamId: Long?`, `color: String?` fields + Optional getters.
- `src/main/java/com/wilton/playground/core/domain/Location.java` — add `timezone: String?` + Optional getter (only if not already present post-Phase-0).
- `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java` — add `icalToken: String?` field + Optional getter. No rotate mutation yet (ships with PR 13).

#### 1c. League module skeleton

- New module package: `src/main/java/com/wilton/playground/league/` with sub-packages per design §1 (`shared/`, `competition/`, `casual/`, `ical/`, `job/`, `listener/`, `security/`, `exception/`).
- `league/package-info.java` annotated `@ApplicationModule(displayName = "League")`.

#### 1d. Shared domain + repositories

- `league/shared/domain/`: `Invitation`, `InviteLink`, `InviteLinkRedemption`, `OwnerType` (enum), `InvitationStatus`, `MembershipRole`, `InvitationOwner` (sealed interface permitting `League` and `Group` — both types exist in this PR, so full `permits League, Group` from the start).
- `league/shared/repository/`: `InvitationRepository`, `InviteLinkRepository`, `InviteLinkRedemptionRepository`.

#### 1e. Competition domain + repositories

- `league/competition/domain/`: `Organization`, `OrganizationAdmin`, `League`, `LeagueMembership`, `Season`, `LeagueTeam`, `LeagueTeamRoster`, `LeaguePlayer`, `GameResult`, plus enums (`LeagueVisibility`, `LeagueStatus`, `LeagueRole`, `SeasonStatus`, `PlayerStatus`, `DepartureReason`).
- `@MapsId` relationship on `GameResult` with a nullable `@OneToOne Game` per design §3.2 — uses cross-module soft reference for `gameId` + `@MapsId` on PK; **no** `@OneToOne(fetch=LAZY)` navigation across module boundary, just shared PK.
- `@Version` on `Organization`, `League`, `Season`, `LeagueTeam` per requirements §7.
- `league/competition/repository/`: `OrganizationRepository`, `OrganizationAdminRepository`, `LeagueRepository`, `LeagueMembershipRepository`, `SeasonRepository`, `LeagueTeamRepository`, `LeagueTeamRosterRepository`, `LeaguePlayerRepository`, `GameResultRepository`. Derived query methods per design §4.1; `@Query` only where derivation can't express (notably `GameResultRepository.findStandingsRawRows(seasonId)`).

#### 1f. Casual domain + repositories

- `league/casual/domain/`: `Group` (`@Table("casual_group")`), `GroupMembership`, `GroupPlayer`, `GameSeries`, `OccurrenceRsvp`, `StandingRsvp`, plus enums (`GroupVisibility`, `GroupStatus`, `GroupRole`, `GameSeriesStatus`, `RsvpStatus`, `RsvpSource`).
- `GameSeries.skipDates: Set<LocalDate>` backed by PostgreSQL `DATE[]` (JPA `@Type(ListArrayType.class)` or equivalent).
- `@Version` on `Group`, `GameSeries` per requirements §7.
- `GameSeriesOccurrence` is a **virtual** record (not a JPA entity) — lives in `casual/rrule/` as a plain Java record with `(series, localOccurrenceDate, startInstant, materializedGame, isSkipped)`.
- `league/casual/repository/`: `GroupRepository` (`findBySlug`), `GroupMembershipRepository`, `GroupPlayerRepository`, `GameSeriesRepository` (`findByGroupIdAndStatus`, `findByIdForUpdate` with `@Lock(LockModeType.PESSIMISTIC_WRITE)`, `findActive`), `OccurrenceRsvpRepository`, `StandingRsvpRepository`.
- Key `@Query` methods: `OccurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate` (`@Lock PESSIMISTIC_WRITE`), `updateStandingDerivedFuture` (`@Modifying @Query` — design §5.4 SQL), `markResolvedToGame(seriesId, date, gameId)` (`@Modifying @Query`).

#### 1g. Exception types

`league/exception/` — one file per type to match existing codebase conventions:

- Competition: `SlugUnavailableException`, `LastAdminException`, `StaleWriteException`, `SportTypeImmutableException`, `LeagueArchivedException`, `SeasonNotMutableException`, `CrossLeaguePlayerException`, `InvalidTimezoneException`, `OrganizationNotFoundException`, `LeagueNotFoundException`, `SeasonNotFoundException`, `LeagueTeamNotFoundException`, `LeaguePlayerNotFoundException`, `InsufficientLeagueRoleException`, `InsufficientOrganizationRoleException`, `GameResultAlreadyConfirmedException`, `GameResultNotReportedException`, `SelfConfirmBlockedException`, `ScoreNotEnteredException`.
- Casual: `GroupNotFoundException`, `GroupArchivedException`, `GroupPlayerNotFoundException`, `GameSeriesNotFoundException`, `OccurrenceAlreadyMaterializedException`, `OccurrenceSkippedException`, `RRuleInvalidException`, `InsufficientGroupRoleException`.

**Out of scope:** services, controllers, GraphQL schema additions for league/group types, Cerbos policies, events, notifications.

**Cerbos policies touched:** none.

**GraphQL schema changes:**
- [ ] **Gap 11 — Remove scalar FK fields from `Game` GraphQL type (breaking change):** Remove `leagueId`, `seasonId`, `groupId`, `sourceSeriesId`, `sourceOccurrenceDate` scalar fields from the `Game` type in `game.graphqls`. These will be replaced by typed object resolvers (`league`, `season`, `group`, `sourceSeries`) added in PR 5 and PR 9. This is an intentional breaking change — document in PR 1 description. The underlying JPA columns remain; only the GraphQL exposure changes.

**Tests required:**
- **Repository tests** (`@DataJpaTest` extending `AbstractDataJpaTest`): at least one per repository verifying partial-unique-index constraints and non-trivial derived queries. Focus cases: `LeagueMembershipRepository.countActiveAdmins`, `LeagueRepository.findByOrganizationIdAndSlug` (unique-within-org), `LeagueTeamRepository.findIdsWhereCaptain`, `GameResultRepository.findAllByGameIdIn` (for standings batching), `GroupRepository.findBySlug` with `status = ARCHIVED`, `OccurrenceRsvpRepository` unique index on `(series_id, local_occurrence_date, user_id)`, waitlist FIFO ordering.
- **Core-entity JPA tests:** new `Game` columns load correctly; `TeamInstance.color` round-trip; `Game.status = FORFEITED` accepted; `GameSeries.skipDates` array round-trip verified.
- **SQL sanity:** manually verify CHECK constraint catches both `league_id` and `group_id` set on a `game` row.

**Acceptance criteria:**
- [ ] `./gradlew bootRun --args='--spring.profiles.active=local'` starts cleanly against a recreated dev DB; Flyway reports V1 applied once.
- [ ] `./gradlew test` green (existing tests still pass; new repository + entity tests pass).
- [ ] `./gradlew spotlessApply` — clean diff.
- [ ] No new `*` imports; no inline FQCNs; all Optional getters follow CLAUDE.md pattern.
- [ ] `Modulith.verify()` passes — no import from `casual/` into `competition/`, no cross-module violations.
- [ ] Grep: `grep -rn "TODO" src/main/resources/db/migration/V1__initial_schema.sql` returns zero.

---

### PR 4: Shared — Invitation + InviteLink (service + controller + Cerbos)

**Depends on:** PR 1. **Pattern-establishing PR.**

**Scope:**
- **Services:**
  - `league/shared/service/SlugGenerationService.java` (+ `impl/SlugGenerationServiceImpl.java`) — per design §14.4, with reserved-words set from requirements §10.
  - `league/shared/service/InvitationService.java` (+ impl) — `sendInvitations` (batch, rate-limited stub returning `RateLimitException`), `resendInvitation`, `revokeInvitation`, `acceptInvitation` (accepts `{token}` OR `{invitationId}`), `declineInvitation`. **Accept orchestration deferred** — at this PR, `acceptInvitation` creates Membership + LeaguePlayer via **service-interface stubs** (`LeagueMembershipFacade` / `GroupMembershipFacade` / `LeaguePlayerFacade` — interfaces in `league/shared/api/`, implementations land in PR 5 (competition) and PR 8 (casual)). This keeps PR 4 mergeable.
  - `league/shared/service/InviteLinkService.java` (+ impl) — `createInviteLink`, `revokeInviteLink`, `redeemInviteLink` with atomic decrement (uses `@Modifying @Query` on `InviteLinkRepository.decrementUsesRemaining(linkId)` returning `int` — returns 0 if exhausted/revoked/expired, throws the appropriate exception).
  - `league/shared/service/GameIssueReportService.java` (+ impl) — `reportGameIssue` rate-limited stub (notification fan-out lands in PR 11).
  - `league/shared/security/LeagueRateLimiter.java` — `@Component` wrapping Bucket4j per design §13; buckets per rate-limit key (e.g., `sendInvitations:{userId}:{ownerId}`, `disputeGameResult:{gameId}:{userId}`, etc.). Rate-limit logic for `disputeGameResult` unused until PR 7 — define bucket now to keep config centralized.
- **Controllers:**
  - `league/shared/controller/InvitationController.java`, `InviteLinkController.java`.
  - Converter pattern: `*InputGraphQLDtoTo*Request` + `*To*GraphQLDto` in `controller/converter/`.
  - DTOs in `controller/dto/` (input and GraphQL DTO classes).
  - `@PreAuthorize("isAuthenticated()")` on all handlers.
  - Union result types returned as `Object` narrowed by GraphQL schema.
- **GraphQL schema files:**
  - `src/main/resources/graphql/invite/invitation.graphqls` — types `Invitation`, `InvitePreview`, `InviteLink`, `OwnerType`, `InvitationStatus`, `InvitationRecipientInput @oneOf`, `OwnerRefInput @oneOf`, `SendInvitationsInput`, result unions per requirements §4.11, `RateLimitError`, `InvitationNotFoundError`, etc.
  - `src/main/resources/graphql/league-common.graphqls` — `MembershipRole`, `DepartureReason`, `OwnerType`, `GameSort`, `scalar Date` reference.
- **Cerbos policies:**
  - `cerbos/policies/invitation.yaml` — actions: `read`, `send`, `revoke`, `accept` (token-gated bypass for accept).
  - `cerbos/policies/invite_link.yaml` — actions: `read`, `create`, `revoke`, `redeem` (token-gated bypass).
  - `cerbos/derived_roles/league_roles.yaml` — `org_admin`, `league_admin`, `league_member`, `group_admin`, `group_member`, `team_captain_for_game` (landed here to avoid a cross-PR split even though some are consumed later).
- `league/security/LeaguePrincipalAttributeContributor.java` implementing the project's `PrincipalAttributeContributor` interface — loads `orgAdminIds`, `leagueRoles`, `groupRoles`, `captainOfLeagueTeamIds` per design §8.3. Called once per request via `computeIfAbsent` caching on `PlaygroundPrincipal` (per CLAUDE.md's no-`@RequestScope` rule).
- `league/shared/api/LeagueMembershipFacade`, `GroupMembershipFacade`, `LeaguePlayerFacade` — stub interfaces, implementations provided by PR 5 / PR 8. At this PR, ship **no-op default methods** so `InvitationService.acceptInvitation` compiles and tests pass with an explicit "not yet wired" log when no bean implements them. Alternative: mark `InvitationService.acceptInvitation` as `@ConditionalOnBean` — prefer the stub approach.

**Out of scope:** League/Group/Organization services (PR 5 / PR 8), events (PR 5 / PR 8 / PR 11), notification fan-out (PR 11).

**Cerbos policies touched:** `invitation.yaml`, `invite_link.yaml`, `derived_roles/league_roles.yaml` (3 files).

**Flyway migrations:** none.

**GraphQL schema changes:** `invite/invitation.graphqls`, `league-common.graphqls`.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 7 — Backend email invite templates [DEFERRED from PR 4]:** Author Thymeleaf email templates in the `notification` module for league and group invite flows. Template files: `src/main/resources/templates/email/league-invitation.html` and `src/main/resources/templates/email/group-invitation.html`. Templates receive `invitePreviewUrl`, `ownerName`, `senderName`, `recipientName` (if known), and `expiresAt` context variables. Locale is derived from the invited `PlaygroundUser`'s language/locale setting (fall back to `Locale.ENGLISH` for email-only invites where no user exists yet). Wire templates into `InvitationService.sendInvitations` — when the recipient is an email address, dispatch via `notification.EmailService.sendTemplated(...)`. When the recipient is a user ID, fall back to in-app notification only (email opt-in governed by user preferences — do not hard-send to known users without consent). **Blocker:** the `notification.EmailService.sendTemplated(...)` API does not yet exist. Landing the templates now without the sending API leaves dead code. Ship this task alongside (or after) the EmailService API — likely rolled into PR 11 (notification wiring) where the surrounding email fan-out lives. `InvitationService.sendInvitations` in PR 4 dispatches via in-app notification only (or a TODO log for email-only invites) until Gap 7 lands.
- [ ] **Gap 8 — `RateLimitError.retryAfterSeconds`:** Add `retryAfterSeconds: Int!` field to the `RateLimitError` GraphQL type in `invite/invitation.graphqls` (this type is shared across all rate-limited mutations — define once here, reuse by reference in `league/schedule.graphqls` and `league/game-result.graphqls`). In the error mapper / exception handler that converts `RateLimitException` to `RateLimitError`, extract `Bucket4j.estimateAbilityToConsume(...).getNanosToWaitForRefill()` and convert to seconds (`Math.ceil(nanos / 1_000_000_000.0)`). Pass the value through `LeagueRateLimiter` when throwing the exception (add `retryAfterNanos` field to `RateLimitException`).

**Tests required:**
- **Unit:** `SlugGenerationServiceTest` (slugify rules, reserved words, collision fallthrough `-2..-99`, `SlugUnavailableException` at 100); `InvitationServiceTest` with Mockito (dedupe logic, expires-at enforcement, status transitions). Per CLAUDE.md: `MockitoAnnotations.openMocks(this)` + manual constructor injection.
- **GraphQL controller tests** (`@GraphQlTest` extending `AbstractGraphQlTest`): `InvitationControllerTest` — `sendInvitations` batch cap (200), `@oneOf` enforcement (exactly one of `userId`/`email`), union result shapes; `InviteLinkControllerTest` — create, redeem, revoke.
- **Integration tests** (`@SpringBootTest` extending `AbstractIntegrationTest`, real Cerbos policies): send → accept flow with stub Membership facade (one-PR-local fake or a minimal test-time bean).

**Acceptance criteria:**
- [ ] Build green, spotless clean, Modulith verify passes.
- [ ] Cerbos policies load in Testcontainers (`cerbos compile` step in Testcontainers init).
- [ ] Rate-limit bucket behavior verified (e.g., 11th `sendInvitations` call returns `RateLimitError`).
- [ ] Atomic decrement on `InviteLinkRepository.decrementUsesRemaining` verified under concurrent redeem.

---

### PR 5: Competition — Organization + OrganizationAdmin + League + LeagueMembership + Season

**Depends on:** PR 1, PR 4.

**Scope:**
- **Services:**
  - `league/competition/service/OrganizationService.java` (+ impl) — `createOrganization`, `updateOrganization` (`@Version`), `archiveOrganization`, `addOrganizationAdmin`, `removeOrganizationAdmin`, `leaveOrganization` (enforces `LastAdminError` via `OrganizationAdminRepository.countActiveAdmins`).
  - `league/competition/service/LeagueService.java` (+ impl) — `createLeague`, `updateLeague`, `archiveLeague`, `resolveByIdOrSlug`, `requireById`. **`createLeague` is the key atomic transaction:** inside a single `@Transactional`:
    1. Validate `organizationId` exists.
    2. Generate slug (via `SlugGenerationService`).
    3. Insert `League` row.
    4. Call `notification.ChatRoomService.createLeagueChatRoom(leagueId, creatorUserId)` — returns `Long chatRoomId`.
    5. Set `League.chatRoomId = chatRoomId`, save.
    6. Insert creator's `LeagueMembership(ADMIN)` via `LeagueMembershipService.create(...)`.
    7. Insert creator's `ChatRoomMember(ADMIN)` via `notification.ChatRoomMemberService.addMember(chatRoomId, creatorUserId, ADMIN)`.
    8. `publishAfterCommit(new LeagueCreatedEvent(leagueId, chatRoomId, createdById))`.
  - `league/competition/service/LeagueMembershipService.java` (+ impl) — full membership CRUD; emits `LeagueMembershipChangedEvent` with `added`, `removed`, `roleChanges` (consumed by PR 11 chat sync). `createOrReactivate(leagueId, userId, role)` implements the "previously-removed row reactivates" rule from requirements §3.8 — but **without** the LeaguePlayer side-effect (that's PR 6). Implement `LeagueMembershipFacade` from PR 4.
  - `league/competition/service/SeasonService.java` (+ impl) — `createSeason`, `updateSeason`, `setSeasonStatus`, `deleteSeason` (with `SeasonHasReferencedGamesError` when `Game.seasonId` references exist).
- **Events (`league/competition/event/`):** `OrganizationCreatedEvent`, `OrganizationArchivedEvent`, `OrganizationAdminAddedEvent`, `OrganizationAdminRemovedEvent`, `LeagueCreatedEvent`, `LeagueArchivedEvent`, `LeagueMembershipChangedEvent` (record with `addedUserIds`, `removedUserIds`, `roleChanges`), `SeasonCreatedEvent`, `SeasonStatusChangedEvent`.
- **Controllers:**
  - `OrganizationController`, `LeagueController`, `LeagueMembershipController` (or fold member ops into `LeagueController` — match existing codebase — design §7 shows single-controller per aggregate), `SeasonController`.
  - Converter pattern: input → request, domain → GraphQL DTO.
- **GraphQL schema:**
  - `src/main/resources/graphql/league/organization.graphqls`, `league.graphqls`, `season.graphqls`.
  - Queries: `organization(idOrSlug)`, `organizations(filter, first, after)`, `myOrganizations(first, after)`, `league(idOrSlug)`, `leagues(filter, ...)`, `myLeagues(role, ...)`, `Organization.leagues`, `Organization.admins`, `Organization.viewerIsAdmin`, `League.seasons`, `League.currentSeason`, `League.members`, `League.invitations`, `League.inviteLinks`, `League.chatRoom`, `League.viewerIsAdmin`, `League.viewerMembership`, `Season.games`.
  - `League.chatRoom: ChatRoom!` resolver — simple delegate: fetch by `chatRoomId` from `notification.ChatRoomRepository` via an exported `ChatRoomReadService` (read-only interface from notification module).
  - Viewer-scoped resolvers (`viewerIsAdmin`, `viewerMembership`) implemented as `@BatchMapping` per design §6.5 — batched Cerbos `CheckResources` call.
- **Cerbos policies (6 files):**
  - `organization.yaml`, `organization_admin.yaml`, `league.yaml`, `league_membership.yaml`, `season.yaml`. (`league_player` and `league_team` come with PR 6.)
- **Notification-module contribution (lives in `notification` package, but shipped in this PR):**
  - `notification/domain/LeagueChatRoom.java` — `@Entity @DiscriminatorValue("LEAGUE")`.
  - `notification/service/ChatRoomService.createLeagueChatRoom(Long leagueId, Long creatorUserId): Long` — returns `chatRoomId`. Inserts `LeagueChatRoom` row + first `ChatRoomMember` for creator.
  - `notification/api/LeagueChatRoomLookup.java` — interface exported via `@ApplicationModule` package-info. Implementation in `league/competition/service/impl/LeagueChatRoomLookupImpl.java` — reads `League.chatRoomId` by `leagueId`.
- **Exported shared API:**
  - `league/shared/api/LeagueMembershipFacade.java` — implemented by `LeagueMembershipService` to satisfy `InvitationService.acceptInvitation` orchestration from PR 4.

**Out of scope:** LeagueTeam, LeaguePlayer, copyTeams (PR 6). Schedule, GameResult, Standings (PR 7). Group (PR 8). Chat-sync listener (PR 11) — events are emitted but not yet consumed.

**Cerbos policies touched:** `organization.yaml`, `organization_admin.yaml`, `league.yaml`, `league_membership.yaml`, `season.yaml` (5 new).

**Flyway migrations:** none.

**GraphQL schema changes:** `league/organization.graphqls`, `league/league.graphqls`, `league/season.graphqls`.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 11 — `Game.league`, `Game.season`, `Game.group` `@BatchMapping` resolvers:** Add `@BatchMapping` resolvers on the `Game` type for `league: League`, `season: Season`, `group: Group`. Each resolver receives the batch of `Game` entities, extracts the relevant FK (`leagueId`, `seasonId`, `groupId`), bulk-fetches via the corresponding repository, and returns the mapped results. Return `null` for games not linked to that aggregate. These live in a new `GameContextSchemaContributor` (or folded into `LeagueController` — follow codebase conventions for which controller contributes Game fields). `sourceSeries` resolver deferred to PR 9 where `GameSeries` domain exists.
- [ ] **Gap 14 — Public-league unauthenticated read:** Flip `@PreAuthorize` to `@PreAuthorize("permitAll()")` on the `league(idOrSlug)`, `leagues(filter)`, `organization(idOrSlug)`, `organizations(filter)`, and `Season.games` resolvers (queries only — mutations remain auth-required). Update Cerbos `league.yaml` and `organization.yaml` and `season.yaml`: add `anonymous` role with `read` permission gated on `R.attr.visibility == "PUBLIC"`. For UNLISTED leagues, anonymous callers receive `null` (treat as not-found) — implement a visibility guard in the service layer (`LeagueService.resolveByIdOrSlug` checks visibility vs. auth state). Groups remain auth-required; no Cerbos changes to `group.yaml` for anonymous access.

**Tests required:**
- **Unit:** `OrganizationServiceTest` (`LastAdminError`, `@Version` stale-write, archive side-effects), `LeagueServiceTest` (atomic chat-room creation, slug collision), `SeasonServiceTest` (date-order validation, status transition).
- **GraphQL controller tests:** `LeagueControllerTest` for `createLeague` (success + error unions), `viewerIsAdmin` batching proof (mock Cerbos to count invocations — should be 1 per batch, not N per row).
- **Integration tests:** End-to-end: create Org → add admin → create League → verify `LeagueChatRoom` row exists with `league_id` set and `room_type = 'LEAGUE'`, creator is `ChatRoomMember(ADMIN)`. Separate test: second admin invitation accept (using PR 4 facade) wires membership but chat sync not yet live (document expectation — that's PR 11).
- **Repository tests:** covered in PR 1.

**Acceptance criteria:**
- [ ] Build + tests green; Modulith verify passes.
- [ ] `createLeague` integration test asserts atomicity under simulated chat-room-creation failure (transaction rolls back, no orphan `League` row).
- [ ] Cerbos: `CheckResources` for `league.update` denies non-admin caller; `organization_admin.add` requires org admin.
- [ ] `myLeagues(role: ADMIN)` returns created league for creator; `myLeagues(role: MEMBER)` returns empty.

---

### PR 6: Competition — LeagueTeam + LeagueTeamRoster + LeaguePlayer + copyTeamsFromPreviousSeason

**Depends on:** PR 5.

**Scope:**
- **Services:**
  - `league/competition/service/LeagueTeamService.java` (+ impl) — CRUD, `setLeagueTeamCaptain` (validates captain is rostered non-removed real-user player), hard-delete-or-soft-archive (check `TeamInstance.sourceTeamId` references via a new `TeamInstanceRepository.countBySourceTeamId(teamId)` method added by this PR to the `core` module — small cross-module add), `copyTeamsFromPreviousSeason(sourceSeasonId, targetSeasonId, teamIds?, carryCaptains, dryRun)`.
    - `dryRun = true` returns the planned copy as a read-only DTO without persisting (design §15.5 requires this explicit test).
    - `dryRun = false` copies teams + (optional captain) + rostered `LeaguePlayer` references (roster entries point at the same `LeaguePlayer.id` since players are league-scoped, not season-scoped).
  - `league/competition/service/LeaguePlayerService.java` (+ impl) — `createLeaguePlaceholderPlayer`, `updateLeaguePlaceholderPlayer`, `deleteLeaguePlaceholderPlayer` (blocks if `LeagueTeamRoster` references exist → `PlaceholderHasReferencesError`), `addLeaguePlayerToTeam`, `removeLeaguePlayerFromTeam`, `removeLeaguePlayer`, `swapLeagueTeamPlayer`, `createOrReactivatePlayer(leagueId, userId, displayName)` — implements the auto-creation hook required by `InvitationService.acceptInvitation`.
  - **Implement `LeaguePlayerFacade`** from PR 4 — wires the LeaguePlayer side-effect into invitation acceptance.
- **Events:** `LeagueTeamCreatedEvent`, `LeagueTeamDeletedEvent`, `LeagueTeamRosterChangedEvent`, `LeagueTeamCaptainChangedEvent`, `LeaguePlayerAddedEvent`, `LeaguePlayerRemovedEvent`, `LeaguePlayerSwappedEvent`.
- **Controllers:**
  - `LeagueTeamController`, `LeaguePlayerController`.
- **GraphQL schema:**
  - `src/main/resources/graphql/league/league-team.graphqls`, `league-player.graphqls`.
  - Queries: `Season.teams`, `League.players`, `League.teams(seasonId: ID!)`.
  - Mutations per requirements §4.7.
  - `CopyTeamsFromPreviousSeasonInput { sourceSeasonId, targetSeasonId, teamIds, carryCaptains, dryRun }` and `CopyTeamsFromPreviousSeasonResult` that returns either `PlannedCopyResponse` (dry-run preview) or `AppliedCopyResponse` (actual copy).
- **Cerbos policies (2 new):**
  - `league_team.yaml`, `league_player.yaml`.

**Out of scope:** Schedule, GameResult, Standings (PR 7). Integration with `core.TeamInstance.sourceTeamId` stamping on game-create — PR 7 covers that.

**Cerbos policies touched:** `league_team.yaml`, `league_player.yaml`.

**Flyway migrations:** none.

**GraphQL schema changes:** `league/league-team.graphqls`, `league/league-player.graphqls`.

**Tests required:**
- **Unit:** `LeagueTeamServiceTest` (captain-must-be-rostered, hard-delete-vs-archive decision), `LeaguePlayerServiceTest` (placeholder references guard, swap atomicity, `createOrReactivatePlayer` duplicate prevention).
- **Integration tests (from design §15.5):**
  - `copyTeamsFromPreviousSeason(dryRun=true)` doesn't persist.
  - Accept invitation auto-creates `LeaguePlayer` (verify via query after `acceptInvitation`).
  - Accept with existing `REMOVED` player reactivates (no duplicate row).
  - `swapLeagueTeamPlayer` atomicity.
- **GraphQL:** roster CRUD happy-path + error unions.

**Acceptance criteria:**
- [ ] Integration test verifies invitation-accept → LeaguePlayer create → re-invite same user after `REMOVED` → row status flips back to `ACTIVE`, no duplicate row.
- [ ] `copyTeamsFromPreviousSeason` with 10 teams completes in one transaction; dry-run returns preview.
- [ ] Captain assignment to non-rostered user returns typed error in union.

---

### PR 7: Competition — Schedule + Forfeit + GameResult + Standings

**Depends on:** PR 6, `core.GameOutcomeService` implemented by core team.

**Scope:**
- **Services:**
  - `league/competition/service/LeagueScheduleService.java` (+ impl) — `createScheduledGame(@oneOf leagueScope | groupScope)`, `rescheduleGame` (`@Version` on `Game`), `cancelGame` (`@Version`), `forfeitGame(gameId, winnerTeamInstanceId)`, `refreshTeamInstanceFromTeam(teamInstanceId)`.
    - Materializes `Game` via existing `core.GameLifecycleService.createGameFromSeries(...)` / `createScheduledGame(...)` — passes `leagueId`, `seasonId?`, `groupId?` (for group scope), `sourceSeriesId?`, `sourceOccurrenceDate?` plus stamps `TeamInstance.sourceTeamId` and `TeamInstance.color` from `LeagueTeam`.
    - `forfeitGame`: atomic transaction — set `Game.status = FORFEITED` + insert `GameResult(reportedById = admin, confirmedById = admin, confirmedAt = now, forfeitWinnerTeamInstanceId)`. Bypasses two-step.
    - `refreshTeamInstanceFromTeam`: re-copies current `LeagueTeam.name` + `color` + roster onto the `TeamInstance`. Used when a team renames mid-season.
  - `league/competition/service/GameResultService.java` (+ impl) — `reportGameResult(gameId)`, `confirmGameResult(gameId)`, `disputeGameResult(gameId, note?)`.
    - `reportGameResult`: verifies score is entered by calling `core.GameOutcomeService.getGameWinner(gameId)` — throws `ScoreNotEnteredException` when empty AND game isn't a draw-capable sport (for draw-capable sports, an unconfirmed "who won" is legitimate — accept the empty result and record the report; `getGameWinners` will resolve to draw at standings time).
    - `confirmGameResult`: enforces `confirmedById != reportedById` unless caller is League Admin; blocks with `SelfConfirmBlockedException` for non-admins; rate-limiting on confirms not required (low-volume).
    - `disputeGameResult`: **hard-deletes** the `GameResult` row. Rate-limited 1/24h per `(gameId, userId)` via existing `LeagueRateLimiter`.
  - `league/competition/service/StandingsService.java` (+ impl) — `standingsForSeason(seasonId)` per design §4.3: fetch `StandingsRawRow` list, batch-call `GameOutcomeService.getGameWinners(nonForfeitGameIds)`, aggregate in Java, sort `winPct DESC, team.name ASC`.
- **Events:** `GameScheduledEvent`, `GameRescheduledEvent`, `GameCancelledEvent`, `GameForfeitedEvent`, `TeamInstanceRefreshedFromTemplateEvent`, `GameResultReportedEvent`, `GameResultConfirmedEvent`, `GameResultDisputedEvent`.
- **Controllers:**
  - `LeagueScheduleController`, `GameResultController`.
  - **`GameResultSchemaContributor`** (design §6.6) — `@Controller` with `@BatchMapping(typeName = "Game", field = "result")`, `viewerCanReportResult`, `viewerCanConfirmResult`, `viewerCanRaiseFlag` (raise-flag semantics from existing core `GameCorrectionFlag` — kept), `viewerGameRole`. All as `@BatchMapping` for the reasons in design §6.5.
  - `Season.standings` resolver on `SeasonController`.
- **GraphQL schema:**
  - `src/main/resources/graphql/league/schedule.graphqls` — scheduled-game types, create/reschedule/cancel/forfeit/refresh mutations, `GameSort` already in `league-common.graphqls`.
  - `src/main/resources/graphql/league/game-result.graphqls` — `GameResult` type, `Game.result` field contribution, `Game.viewerCan*` resolvers, report/confirm/dispute mutations, `StandingRow`, `Season.standings: [StandingRow!]!`, all errors.
- **Cerbos policies (1 new):**
  - `game_result.yaml` per design §8.2. `read`/`report`/`confirm`/`dispute` actions with derived roles `league_member`, `team_captain_for_game`, `league_admin`.

**Out of scope:** GameSeries materialization (PR 9). Chat sync on membership changes (PR 11).

**Cerbos policies touched:** `game_result.yaml` (1 new file).

**Flyway migrations:** none.

**GraphQL schema changes:** `league/schedule.graphqls`, `league/game-result.graphqls`.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 1 — `Game.sportAllowsDraws`:** Add `sportAllowsDraws: Boolean!` field to the `Game` type in `game.graphqls` (or `league/game-result.graphqls`). Implement as a `@SchemaMapping` (or `@BatchMapping` if batched alongside other Game fields) that performs a static mapping from `SportType` enum to `true`/`false` — no DB query needed.
- [ ] **Gap 2 — `CAPTAIN` in `GameRole`:** Add `CAPTAIN` value to the existing `GameRole` enum. Update `viewerGameRole` resolver (in `GameResultSchemaContributor`) to apply precedence order: `ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR`. Captain is determined by checking `LeagueTeamRepository.findIdsWhereCaptain(userId)` against game team instances.
- [ ] **Gap 3 — `createScheduledGames` batch mutation:** Implement `createScheduledGames(input: [CreateScheduledGameInput!]!): [CreateScheduledGameResult!]!` mutation. Cap: 50 games per call (return `BatchCapExceededError` if exceeded). Each row processed in its own transaction so a per-row failure records an error at that index without aborting others. Return type is a per-index result array where each entry is either the created `Game` or an error (include `rowIndex: Int!` on the error type). Add `CreateScheduledGamesBatchInput`, `CreateScheduledGameRowResult` (union), and `BatchCapExceededError` to `league/schedule.graphqls`. Controller + service method follow the same converter pattern as the single-game variant.
- [ ] **Gap 9 — `reportGameResultWithScore` atomic mutation:** Add `reportGameResultWithScore` mutation with a `@oneOf` sport-specific score input wrapper. Java-side: sealed interface `ReportWithScoreInput` with one permit per sport. GraphQL-side: `@oneOf` input type `SportScoreInput` with one optional field per sport. Return type union includes `GameResult` (success), `ScoreValidationError` (malformed score), `TeamScoreError` (per-team field error with `ScoreErrorCode` enum), and existing auth/conflict errors. Service method is a single transaction: validate score shape → write sport-specific `*TeamMetadata` score fields → call `GameResultService.reportGameResult(gameId)`. Add `ScoreValidationError`, `TeamScoreError`, `ScoreErrorCode` to `league/game-result.graphqls`. Flag in PR notes: this supersedes the three-mutation sequence (`enterScore` → `reportGameResult` → confirm) for clients that have score data at report time — the old mutations remain but are considered deprecated for this flow.
- [ ] **Gap 10 — `Game.outcome`:** Add `GameOutcome` enum with 6 values (`NOT_REPORTED`, `SCORE_ENTERED`, `REPORTED_AWAITING_CONFIRM`, `CONFIRMED_WIN`, `CONFIRMED_DRAW`, `FORFEITED`) to `game.graphqls`. Implement `Game.outcome: GameOutcome!` as a `@BatchMapping` resolver in `GameResultSchemaContributor`. Resolver logic: for each Game in the batch, compute state from `GameResult` row existence + `confirmedAt` + `sportAllowsDraws` + `Game.status`. `NOT_REPORTED` when no score and no result. `SCORE_ENTERED` when sport-specific `*TeamMetadata` has scores but no `GameResult` row. `REPORTED_AWAITING_CONFIRM` when `GameResult` exists with `confirmedAt IS NULL`. `CONFIRMED_WIN` / `CONFIRMED_DRAW` (draws only when `sportAllowsDraws=true`) when confirmed. `FORFEITED` when `Game.status = FORFEITED`.

**Tests required:**
- **Unit:** `GameResultServiceTest` — self-confirm blocked for non-admin; admin override; dispute deletes row; `ScoreNotEnteredException` for point-sport without score. `StandingsServiceTest` — draw math (`winPct = wins / gamesPlayed`), forfeit bypasses `GameOutcomeService`, sort order.
- **GraphQL controller:** `GameResultControllerTest` — self-confirm returns `SelfConfirmBlockedError` union variant; admin override succeeds; `Game.viewerCanReportResult` true for participants and admins.
- **Integration (design §15.5):**
  - Forfeit bypasses `GameOutcomeService` — `forfeitGame` sets `FORFEITED` + `GameResult`; standings query returns that team as winner without consulting `*TeamMetadata`.
  - Dispute hard-deletes `GameResult`, enabling re-report.
  - Admin override self-confirms.
  - End-to-end: Rick schedules a game → Red's captain enters basketball scores via `updateTeamMetadata` → reports result → Blue's captain confirms → `Season.standings` reflects Red 1-0, Blue 0-1.
- **Repository:** `GameResultRepository.findStandingsRawRows(seasonId)` query correctness — mix of FORFEITED + confirmed + unconfirmed games.

**Acceptance criteria:**
- [ ] `GameOutcomeService` integration: pass core-team smoke test (basketball score, racquet-sport gamesWon, tennis sets) before PR merges.
- [ ] Integration test: standings reflect only confirmed + forfeit games, unconfirmed games excluded.
- [ ] Dispute rate-limit: second dispute within 24h on same `(gameId, userId)` returns `RateLimitError` union variant.
- [ ] No N+1 queries on `Season.standings` — verify via Hibernate statistics that aggregation runs in <=3 queries.

---

### PR 8: Casual — Group + GroupMembership + GroupPlayer + chat provisioning

**Depends on:** PR 1, PR 4. Can run parallel with PR 5/PR 6/PR 7 on the competition track.

**Scope:**
- **Services:**
  - `league/casual/service/GroupService.java` (+ impl) — `createGroup` (atomic with `CasualGroupChatRoom` creation, mirrors PR 5 pattern), `updateGroup`, `archiveGroup` (cascades `ACTIVE` `GameSeries` → `ENDED` in the same transaction — requires `GameSeriesRepository.updateStatusByGroupId(groupId, ENDED)` `@Modifying @Query`), `resolveByIdOrSlug`.
  - `league/casual/service/GroupMembershipService.java` (+ impl) — full CRUD; emits `GroupMembershipChangedEvent`. Implements `GroupMembershipFacade`.
  - `league/casual/service/GroupPlayerService.java` (+ impl) — placeholder CRUD only per requirements §4.8. No auto-creation on invitation accept (per requirements §3.11).
- **Events:** `GroupCreatedEvent`, `GroupArchivedEvent` (carries `cascadedSeriesIds`), `GroupMembershipChangedEvent`, `GroupPlayerAddedEvent`, `GroupPlayerRemovedEvent`.
- **Controllers:**
  - `GroupController`, `GroupMembershipController` or folded, `GroupPlayerController`.
- **GraphQL schema:**
  - `src/main/resources/graphql/group/group.graphqls` — `Group` type, queries (`group(idOrSlug)`, `myGroups`), mutations per requirements §4.5 and §4.8.
  - `Group.chatRoom: ChatRoom!` resolver.
- **Cerbos policies (3 new):**
  - `group.yaml`, `group_membership.yaml`, `group_player.yaml`.
- **Notification-module contribution:**
  - `notification/domain/CasualGroupChatRoom.java` — `@DiscriminatorValue("CASUAL_GROUP")`.
  - `notification/service/ChatRoomService.createCasualGroupChatRoom(Long groupId, Long creatorUserId): Long`.
  - `notification/api/GroupChatRoomLookup.java` + impl `league/casual/service/impl/GroupChatRoomLookupImpl.java`.

**Out of scope:** GameSeries (PR 9). RSVP (PR 10). Chat sync (PR 11).

**Cerbos policies touched:** `group.yaml`, `group_membership.yaml`, `group_player.yaml`.

**Flyway migrations:** none.

**GraphQL schema changes:** `group/group.graphqls`.

**Tests required:**
- **Unit:** `GroupServiceTest` — archive cascades all `ACTIVE` series to `ENDED`; `LastAdminError` on sole-admin leave; slug globally unique.
- **Integration (design §15.5):**
  - `LastAdminError` across all three aggregates (Org, League, Group) — a shared parameterized test.
  - Maya creates a Group → chat room exists → second member invited and accepted → `GroupMembership` exists.
- **GraphQL controller:** `GroupControllerTest` — create, update, archive unions.

**Acceptance criteria:**
- [ ] `createGroup` integration test asserts atomicity under chat-room failure (transaction rollback).
- [ ] `archiveGroup` cascades `GameSeries` status + emits `GroupArchivedEvent` with the cascaded IDs list.

---

### PR 9: Casual — GameSeries + RRULE expander + materialization

**Depends on:** PR 8.

**Scope:**
- **RRULE expander:**
  - `league/casual/rrule/WeeklyRruleExpander.java` — narrow subset parser per design §14.3 and requirements §3.12. `FREQ=WEEKLY`, `INTERVAL in {1,2}`, `BYDAY`, `UNTIL xor COUNT xor neither`; hard cap 100 occurrences per call.
  - `league/casual/rrule/RruleSubset.java` — parsed record.
  - `league/casual/rrule/RruleValidator.java` — validates user-submitted RRULE on `createGameSeries` / `updateGameSeries` → throws `RRuleInvalidException`.
- **Services:**
  - `league/casual/service/GameSeriesService.java` (+ impl) — CRUD, `addGameSeriesSkipDate`, `removeGameSeriesSkipDate`, `upcomingOccurrences(from, to)` (calls expander, capped 100), `expandAllSeriesInWindow(groupId, from, to)` (used by PR 13 iCal feed).
  - `league/casual/service/GameFromSeriesService.java` (+ impl) — `createGameFromSeriesOccurrence(seriesId, localOccurrenceDate)` per design §5.5. Atomic transaction:
    1. `GameSeriesRepository.findByIdForUpdate(seriesId)`.
    2. Check skip-date → `OccurrenceSkippedException`.
    3. Check idempotency via `gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate` — if exists, return existing.
    4. Insert `Game` via `core.GameLifecycleService.createGameFromSeries(...)`.
    5. Read YES RSVPs → add `GameParticipant` via `core.GameParticipantService.addIndividualParticipants`.
    6. Read RSVPs with non-null `guestName` → add `GuestParticipant` via `core.GameParticipantService.addGuests`.
    7. `OccurrenceRsvpRepository.markResolvedToGame(seriesId, date, gameId)`.
    8. Schedule pre-game reminder (PR 12 implements; here, insert `game_reminder_sent` row or publish event — decide: publish `GameScheduledEvent` from core; PR 12 picks it up).
- **Events:** `GameSeriesCreatedEvent`, `GameSeriesUpdatedEvent`, `GameSeriesEndedEvent`, `OccurrenceMaterializedEvent`.
- **Controllers:** `GameSeriesController`.
- **GraphQL schema:**
  - `src/main/resources/graphql/group/game-series.graphqls` — `GameSeries`, `GameSeriesOccurrence`, `GameSeries.upcomingOccurrences(from: Date!, to: Date!)`, `createGameSeries`, `updateGameSeries`, `endGameSeries`, `addGameSeriesSkipDate`, `removeGameSeriesSkipDate`, `createGameFromSeriesOccurrence`.
- **Cerbos policies (1 new):** `game_series.yaml`.

**Out of scope:** RSVP + waitlist (PR 10). Pre-game reminder scheduling (PR 12).

**Cerbos policies touched:** `game_series.yaml`.

**Flyway migrations:** none.

**GraphQL schema changes:** `group/game-series.graphqls`.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 4 — Reverse-cursor pagination (confirmed, no new task):** Bottom-up cursor pagination for `GameSeries.upcomingOccurrences` is already spec'd in design §6.2 (sort ASC, `last`/`before`). No implementation change needed; this note confirms the design intent is carried through.
- [ ] **Gap 11 — `Game.sourceSeries` `@BatchMapping` resolver:** Add `@BatchMapping` resolver on the `Game` type for `sourceSeries: GameSeries`. Resolver bulk-fetches `GameSeries` by `sourceSeriesId` from the batch of `Game` entities. Returns the series regardless of `series.status` (i.e., an ENDED series is still returned — the game retains its lineage link). Add field `sourceSeries: GameSeries` to the `Game` type in `game.graphqls`. Resolver lives in `GameSeriesController` or a new `GameContextSeriesContributor`.

**Tests required:**
- **Unit (from design §15.5):** `WeeklyRruleExpanderTest` — `INTERVAL=2` with `BYDAY=MO,WE,FR` across DST (America/New_York spring-forward, fall-back). `RruleValidatorTest` — rejects `FREQ=DAILY`, `INTERVAL=3`, both `UNTIL` and `COUNT`.
- **Integration (from design §15.5):**
  - Materialize occurrence promotes YES RSVPs + guests.
  - Materialization idempotency: concurrent `createGameFromSeriesOccurrence` calls — second one returns existing game without error.
  - Skip-date added after RSVPs exist → tombstones them.
- **GraphQL:** `upcomingOccurrences` cap enforcement.

**Acceptance criteria:**
- [ ] Unique index `game_series_occurrence_uidx` catches concurrent inserts; second call catches the constraint violation and returns existing game.
- [ ] RRULE expander unit test passes across DST boundary.
- [ ] Integration test: Maya's Friday 5pm series → RSVPs YES + "+1 Alice" → materialize → Game has 1 `GameParticipant` (Maya's user) + 1 `GuestParticipant` (Alice).

---

### PR 10: Casual — OccurrenceRsvp + StandingRsvp + waitlist

**Depends on:** PR 9.

> **Spec amendments (`pr-10-progress.md`, verified against `main`; user-approved):**
> `tombstoneFor`/`untombstoneFor` and the 3-column `In` finder don't exist — built there.
> **"Flyway migrations: none" is overturned** (V1 edit): `occurrence_rsvp.waitlisted_at` (+ CHECK,
> waitlist index re-keyed) because design §14.2's `created_at` FIFO lets a stale NO→YES jump the
> queue, and `promoted_guest_participant_id` so withdrawal removes the whole party. `rsvps(status)`
> loses its argument (a `@BatchMapping` cannot bind `@Argument`). `actualStatus` is dropped (it is
> `rsvp.status`). `OccurrenceRsvpChangedEvent`/`StandingRsvpChangedEvent` dropped (no consumer);
> `WaitlistPromotedEvent` kept. **No `occurrence_rsvp.yaml`/`standing_rsvp.yaml`**: member verbs
> `rsvp`/`withdraw_rsvp`/`standing_rsvp` on `game_series.yaml` (same `league_roles` mechanism).
> `updateStandingDerivedFuture` (PR 1) deleted — standing changes reconcile in place. Guests count
> toward `maxParticipants` (parties all-or-nothing); one `promoteUpToCap` primitive (lowered cap
> applies by attrition; cap raise / un-skip drain the waitlist). RSVP writes close at the occurrence
> start. Removing a standing-covered RSVP reverts to the standing default. Membership departure
> drops the member's RSVPs in-transaction and withdraws them from future SCHEDULED games.
> Skip-dating a materialized occurrence errors (`OccurrenceAlreadyMaterializedError`, the previously
> unused exception's producer). PR 9 follow-ups folded in (projection auth read, `GameDefaultsRequiredError`
> reachability, `Game.sourceOccurrence` N+1 + `startInstant` from the game). The "concurrent YES"
> and "no deadlock" criteria are satisfied by the series-row lock argument (PR 9 §3.4 stance).
> Post-materialization late-join deferred to a follow-up.

**Scope:**
- **Services:**
  - `league/casual/service/OccurrenceRsvpService.java` (+ impl) — `upsertOccurrenceRsvp`, `removeOccurrenceRsvp`. Waitlist promotion per design §14.2 with the lock ordering: `findByIdForUpdate(seriesId)` → `findBySeriesIdAndLocalOccurrenceDateForUpdate`. `STANDING_DERIVED → EXPLICIT` flip on user-initiated write. Tombstone rule on skip-date (set `tombstoned_at` on existing RSVPs for `(seriesId, date)`). **`withdrawFromOccurrence(seriesId, date)`** (required per PR 9's PM review): post-materialization dropout — flips the caller's frozen YES row to NO, promotes the oldest WAITLIST entry (#14), thereby correcting the #13 reminder audience.
  - `league/casual/service/StandingRsvpService.java` (+ impl) — `upsertStandingRsvp` (triggers `sweepForSeries` immediately), `removeStandingRsvp`, `sweepForSeries(seriesId)` per design §5.4.
  - Add `addGameSeriesSkipDate` / `removeGameSeriesSkipDate` hooks from PR 9 to call `OccurrenceRsvpService.tombstoneFor(seriesId, date)` / `untombstoneFor(seriesId, date)` — keeps the skip-date / tombstone invariant atomic.
- **Events:** `OccurrenceRsvpChangedEvent`, `WaitlistPromotedEvent`, `StandingRsvpChangedEvent`.
- **Controllers:** `OccurrenceRsvpController`, `StandingRsvpController`.
- **GraphQL schema:**
  - `src/main/resources/graphql/group/rsvp.graphqls` — `OccurrenceRsvp`, `StandingRsvp`, `GameSeriesOccurrence.rsvps(status)`, `GameSeries.myStandingRsvp`, `upsertOccurrenceRsvp`, `removeOccurrenceRsvp`, `upsertStandingRsvp`, `removeStandingRsvp`. Result DTO carries `actualStatus` + `wasWaitlisted`.
- **Cerbos policies (2 new):** `occurrence_rsvp.yaml`, `standing_rsvp.yaml`.

**Out of scope:** Nightly Quartz sweep (PR 12). Notification #14 `RSVP_WAITLIST_PROMOTED` fan-out (PR 11).

**Cerbos policies touched:** `occurrence_rsvp.yaml`, `standing_rsvp.yaml`.

**Flyway migrations:** none.

**GraphQL schema changes:** `group/rsvp.graphqls`.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 12 — `GameSeriesOccurrence.myRsvp`:** Add `myRsvp: OccurrenceRsvp` field to the `GameSeriesOccurrence` type in `group/game-series.graphqls` (schema change can land in `group/rsvp.graphqls` as a type extension — follow existing schema extension patterns). Implement as a `@BatchMapping` resolver keyed on `(seriesId, localOccurrenceDate, viewerUserId)`. Resolver fetches `OccurrenceRsvp` rows for the batch of occurrences for the current user in a single query: `OccurrenceRsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndUserId(...)`. Returns `null` when no RSVP exists for that occurrence. Resolver lives in `OccurrenceRsvpController`.

**Tests required:**
- **Unit:** `OccurrenceRsvpServiceTest` — YES at cap → WAITLIST; YES drop → promote oldest WAITLIST FIFO; STANDING_DERIVED → EXPLICIT flip on user write; skip-date tombstones.
- **Repository (from design §15.5):**
  - `STANDING_DERIVED` sweep respects `EXPLICIT` rows.
  - Waitlist FIFO ordering (index `occurrence_rsvp_waitlist_idx`).
- **Integration (from design §15.5):**
  - Waitlist FIFO promotion on YES drop.
  - Upsert standing RSVP triggers immediate sweep of future occurrences.
  - Skip-date added after RSVPs tombstones them; removing skip-date reactivates.
- **GraphQL:** union result shape; `actualStatus` / `wasWaitlisted` surfacing.

**Acceptance criteria:**
- [ ] Concurrent YES upserts at cap — exactly one gets YES, others get WAITLIST (no double-count).
- [ ] No deadlock under parallel RSVP load on same series across different dates (lock order test).
- [ ] Materialize occurrence promotes YES RSVPs + guests — **integration test deferred from PR 9** (PR 9 covers promotion at unit level; promotion is INDIVIDUAL-participation-only per PR 9 spec §3.6 — TEAM-sport games materialize participant-less).

---

### PR 11: Notification wiring — 17 types, fan-out, chat sync

**Depends on:** PR 5, PR 7, PR 8, PR 10 (needs all event types defined).

**Scope:**
- **Notification types:**
  - Add 17 values to existing `notification.NotificationType` enum per requirements §8.
  - Add supporting notification DTO templates / message builders.
- **Fan-out listener (in `league/listener/`):**
  - `NotificationFanoutListener.java` — one `@ApplicationModuleListener` per event type per requirements §8 (17 handlers). Calls `notification.NotificationService.send(...)`.
  - Key handlers (the more-complex ones):
    - `GameResultReportedEvent` → resolve opposing team's captain via `LeagueTeamRepository.findCaptainsForGameExceptReporter(gameId, reportedById)` → send #16.
    - `GameResultConfirmedEvent` → all game participants + league admins (deduped) → send #17.
    - `GameForfeitedEvent` → game participants + both team captains (deduped) → send #11.
    - `GameIssueReportedEvent` → owning-aggregate admins + game scorekeeper → send #15.
    - `WaitlistPromotedEvent` → promoted user → send #14.
    - `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` → per added/removed → send #5/#6.
    - Note: there is **no materialization handler** — PR 9's PM review dropped `OccurrenceMaterializedEvent` (#8 is the wrong message/audience for group-materialized games; #12/#13 cover the moment). #8 `GAME_SCHEDULED` fires for league games via `GameScheduledEvent` only.
- **Chat-room sync listener (in `notification/listener/` — owned by notification module):**
  - `LeagueChatRoomSyncListener.java` per design §9.3. Consumes `LeagueMembershipChangedEvent` + `GroupMembershipChangedEvent`. Adds/removes/role-updates `ChatRoomMember` rows. Maps `ADMIN → ADMIN`, `MEMBER → MEMBER`, no `OWNER` (requirements §3.3, §3.9).
  - Uses exported `LeagueChatRoomLookup` / `GroupChatRoomLookup` from PR 5/PR 8.
  - Uses existing `notification.ChatRoomMemberService.addMember(chatRoomId, userId, role)` / `removeMember` / `updateRole` (`updateRole` may be a new method — add if missing).
- **Rate limiting:**
  - Expose `LeagueRateLimiter` buckets for `reportGameIssue` (3/24h per user), `sendInvitations` (10/hr per user-owner pair), `resendInvitation` (3/hr per invitation), `disputeGameResult` (1/24h per game-user pair). Bucket config concentrated in one `@Configuration` class.

**Out of scope:** Quartz jobs (PR 12) — notifications scheduled via Quartz land separately. iCal (PR 13).

**Cerbos policies touched:** none.

**Flyway migrations:** none.

**GraphQL schema changes:** add 17 enum values to the existing notification-module schema file (wherever `NotificationType` is defined).

**Tests required:**
- **Unit:** `NotificationFanoutListenerTest` with Mockito — one test method per notification type verifying the right recipients are computed.
- **Integration (from design §15.5):**
  - Chat member syncs on invitation accept (cross-PR end-to-end: `acceptInvitation` → `LeagueMembershipChangedEvent` → `ChatRoomMember` row exists).
  - Chat role syncs on promote/demote (`updateChatRoomMemberRole` called via listener).
  - Chat member removed on `removeLeagueMember` / `leaveLeague`.
  - Notification #16 `GAME_RESULT_REPORTED` delivered to opposing team's captain only.
  - Notification #17 `GAME_RESULT_CONFIRMED` delivered to all participants + league admins, deduped.

**Acceptance criteria:**
- [ ] End-to-end chat sync: create League → invite → accept → `ChatRoomMember(ADMIN|MEMBER)` row exists and matches aggregate role.
- [ ] Promote-to-admin updates `ChatRoomMember.role` atomically (eventually — after-commit listener).
- [ ] Notification delivery verified via Testcontainers + mock SMTP (email) or in-app notification table assertion.

---

### PR 12: Quartz jobs — 5 jobs + supporting tables

**Depends on:** PR 7 (Seasons, GameResult), PR 10 (StandingRsvp sweep), PR 11 (notifications).

**Scope:**
- **Note:** supporting tables (`game_reminder_sent`, `game_series_upcoming_sent`) shipped in PR 1 to avoid a follow-up Flyway. This PR wires the jobs.
- **Jobs (in `league/job/`):**
  - `SeasonAutoTransitionJob.java` — daily 01:00 UTC. Selects `season WHERE status='ACTIVE' AND end_date < <end-of-day in league timezone>`. Sets `status=COMPLETED`, publishes `SeasonStatusChangedEvent`. Idempotent. Uses `SeasonRepository.findActiveByEndDateBefore(LocalDate)` with per-league timezone filtering in Java.
  - `InvitationExpirySweepJob.java` — hourly. `UPDATE invitation SET status='EXPIRED' WHERE status='SENT' AND expires_at < NOW()`. Single `@Modifying @Query`.
  - `PreGameReminderJob.java` — every 30 min. Selects games in the 15-min window `NOW()+1h45m..NOW()+2h15m` with no `game_reminder_sent` row. Dispatches #13, inserts `game_reminder_sent`.
  - `GameSeriesUpcomingNotificationJob.java` — daily, per-series-timezone dispatch. For each ACTIVE series, find next non-skipped occurrence in next 24h; if not in `game_series_upcoming_sent`, dispatch #12, insert row.
  - `StandingRsvpMaterializationJob.java` — daily 02:00 UTC. For each ACTIVE `GameSeries`, call `StandingRsvpService.sweepForSeries(id)`.
- **Config:**
  - `league/job/LeagueQuartzConfig.java` — `@Bean JobDetail` + `@Bean Trigger` per job. Cron strings per design §10.

**Out of scope:** iCal (PR 13).

**Cerbos policies touched:** none.

**Flyway migrations:** supporting tables already in PR 1's V1 additions.

**GraphQL schema changes:** none.

**Tests required:**
- **Unit:** job executors tested directly without Quartz scheduler (instantiate job, call `execute`, verify state transitions + event emissions).
- **Integration:** at least one end-to-end per job — trigger via manual Quartz execution in `AbstractIntegrationTest`:
  - Season with `endDate = yesterday` → job runs → `status=COMPLETED`.
  - Invitation with `expires_at = 1 hour ago` → job runs → `status=EXPIRED`.
  - Game scheduled in 2 hours → job runs → `#13 PRE_GAME_REMINDER` delivered + `game_reminder_sent` row exists. Second run → no duplicate.

**Acceptance criteria:**
- [ ] Each job idempotent under re-run (verified by repeating the execute call in tests).
- [ ] Cron strings validate against Quartz parser at startup.
- [ ] No cross-job interference (e.g., `PreGameReminderJob` and `GameSeriesUpcomingNotificationJob` both running concurrently on the same data don't duplicate).

---

### PR 13: iCal endpoints + icalToken + rotate mutation

**Depends on:** PR 5, PR 8, PR 9.

**Scope:**
- **User-module mutation:**
  - `user/service/UserIcalTokenService.java` (+ impl) — `rotateIcalToken(userId): String` generates fresh 256-bit hex token, saves on `PlaygroundUser.icalToken`.
  - `user/controller/UserIcalTokenController.java` or fold into existing `CurrentUserController` — `rotateIcalToken: RotateIcalTokenResult!` mutation. Result union: `RotateIcalTokenResponse { token: String! }` + auth error.
  - GraphQL schema: `user.graphqls` adds the mutation + response union.
- **iCal REST endpoints (`league/ical/`):**
  - `IcalFeedController.java` — `GET /ical/league/{orgSlug}/{leagueSlug}.ics?token=...`, `GET /ical/group/{groupSlug}.ics?token=...` per design §12 and Gap 5 resolution. Use nested-path format for leagues (`orgSlug/leagueSlug`) to mirror the slug uniqueness scope (slugs are unique within an org, not globally). `@RestController`, not GraphQL. Authentication via `PlaygroundUserRepository.findByIcalToken(token)` — 401 on miss. 404 on aggregate miss. Empty `VCALENDAR` (200) on access revoked.
  - `IcalSerializer.java` — hand-rolled RFC 5545 writer per design §12.3. Methods: `serializeLeague(league, games)`, `serializeGroup(group, materializedGames, virtualOccurrences)`, `emptyCalendar(name)`. No external dependency.
  - `IcalTokenResolver.java` — helper for token → user resolution.
  - `IcalAccessControlService.java` — `viewerCanRead(League, user)` / `viewerCanRead(Group, user)` per design §12.4.
- **Security:**
  - Spring Security permits unauthenticated access to `/ical/**` since auth is via `token` query param. Add to `SecurityConfig`:
    ```java
    .requestMatchers("/ical/**").permitAll()
    ```
    Document: leak risk is mitigated by 256-bit token + per-user rotatable scope.
- **Config:**
  - Register endpoints in `SecurityConfig` permit-all matcher.
- **Service support:**
  - `ScheduleQueryService` (lives in `competition/service/` from PR 7) gains `findGamesInWindow(leagueId, seasonId?, from, to)` + `findGroupGames(groupId, from, to)` — if not already added in PR 7, add here.
  - `GameSeriesService.expandAllSeriesInWindow(groupId, from, to)` — **added here, not PR 9** (PR 9 deferred it: no consumer until this PR; the expander + occurrence-time components it composes are PR 9 deliverables).

**Out of scope:** CalDAV writeback, per-device tokens — explicit v1 cuts (requirements §4.17).

**Cerbos policies touched:** none — iCal is token-gated, not Cerbos-gated.

**Flyway migrations:** none (column added in PR 1).

**GraphQL schema changes:** `user.graphqls` — `rotateIcalToken` mutation.

**Additional tasks (frontend-contract resolutions):**
- [ ] **Gap 5 — iCal URL shape:** Routes follow the nested path format: `/ical/league/{orgSlug}/{leagueSlug}.ics` and `/ical/group/{groupSlug}.ics`. Update `SecurityConfig` permit-all matcher to `/ical/**` (already covered). Update `IcalFeedController` path variable binding to `@PathVariable String orgSlug, @PathVariable String leagueSlug` for league routes. Update `IcalSerializer` and any URL-generation helpers that reference the old flat-slug route.
- [ ] **Gap 13 — `User.icalToken` lazy-create resolver:** Add `icalToken: String!` field to the `User`/`CurrentUser` GraphQL type in `user.graphqls`. Implement as a resolver (not a direct field mapping) that calls a new `UserIcalTokenService.getOrCreateIcalToken(userId): String` method — idempotent: returns existing token if present, generates and saves a new 256-bit hex token if absent. This avoids requiring users to explicitly call `rotateIcalToken` before their first iCal URL. The `rotateIcalToken` mutation (already planned) forces a new token regardless. Resolver is `@PreAuthorize("isAuthenticated()")` — tokens are never exposed to unauthenticated callers.

**Tests required:**
- **Unit:** `IcalSerializerTest` — output round-trips against a small `ical4j`-based parser in the test classpath (one-time dep, `testImplementation`), or at minimum golden-string comparison on VCALENDAR output. Verify `DTSTART` in UTC, `X-WR-TIMEZONE` matches league timezone. `IcalAccessControlServiceTest` — PUBLIC League + non-blocked → yes; UNLISTED League non-member → no; removed member → returns empty calendar (not 403).
- **Integration (from design §15.5):**
  - iCal feed returns empty for removed user — removed user's rotate-issued token still authenticates (200), response body is empty VCALENDAR.
  - Invalid token → 401.
  - Unknown slug → 404.
  - Token rotation invalidates prior token — 401 on old token immediately after rotate.
- **Cross-PR end-to-end integration tests (from the requirements' journey personas — also serves as the plan's §5 high-value integration coverage):**
  - **Rick's journey:** create Organization → add admin → create League → create Season → send invitations → accept → create teams → copy teams from previous season → schedule a game → enter score via `updateTeamMetadata` → report result → confirm result → verify standings → archive league.
  - **Maya's journey:** create Group → invite friends → create GameSeries (weekly) → set standing RSVP → sweep runs → RSVP to one occurrence as EXPLICIT → add skip-date → materialize a future occurrence → verify participants + guest → subscribe to iCal feed → verify VEVENTs present.

**Acceptance criteria:**
- [ ] Feed HTTP 200 with `text/calendar` content-type; parses cleanly in Google Calendar (manual verification pre-merge).
- [ ] Token rotation invalidates old token within one request cycle.
- [ ] End-to-end Rick and Maya integration tests green; run-time under 30s combined.

---

## 4. PR sequence — detailed rationale

- **PR 1 first:** schema + all domain entities + repositories are foundational; every subsequent PR assumes columns and entity types exist. PR 1 absorbed the originally-separate "domain + repositories — shared/competition/casual" PRs so the module package + `@ApplicationModule` declaration ships in one pass alongside the DDL.
- **PR 4 before PR 5/PR 8:** Invitation + InviteLink are shared primitives. PR 4 ships with interface stubs for membership facades, letting both aggregate-creation PRs wire into it.
- **PR 5 before PR 6/PR 7:** League is the root aggregate for competition work. Seasons depend on League; teams depend on Season; GameResult depends on teams.
- **PR 6 before PR 7:** `GameResult.forfeitWinnerTeamInstanceId` and standings reference `LeagueTeam.id` via `TeamInstance.sourceTeamId`. `reportGameResult` also needs captain lookup (`LeagueTeam.captainUserId`).
- **PR 8 before PR 9/PR 10:** Group is the root aggregate for casual work. GameSeries belongs to Group; RSVPs belong to GameSeries.
- **PR 9 before PR 10:** RSVP service needs `GameSeries.maxParticipants` to enforce waitlist cap.
- **PR 11 after PR 5, PR 8:** chat-sync listener needs `LeagueChatRoomLookup` and `GroupChatRoomLookup`. After PR 7/PR 10 as well — handler list depends on all event types existing.
- **PR 12 after PR 7, PR 10:** Quartz jobs depend on `SeasonService.setSeasonStatus`, `StandingRsvpService.sweepForSeries`, and the notification fan-out (PR 11). `PreGameReminderJob` and `GameSeriesUpcomingNotificationJob` need PR 11's `NotificationService` fan-out in place.
- **PR 13 last:** iCal is a read-only cap; it consumes everything else but ships nothing new downstream. Also carries the end-to-end persona integration tests (Rick + Maya) which require the whole stack.

---

## 5. Testing strategy per PR

Per CLAUDE.md's four test layers. Columns = PR number.

| Layer | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 | 11 | 12 | 13 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Unit (JUnit 5 + Mockito) | — | — | — | Y | Y | Y | Y | Y | Y | Y | Y | Y | Y |
| GraphQL controller (`@GraphQlTest`) | — | — | — | Y | Y | Y | Y | Y | Y | Y | — | — | Y |
| Integration (`@SpringBootTest`) | Y (smoke) | Y | Y | Y | Y | Y | Y | Y | Y | Y | Y | Y | Y |
| Repository (`@DataJpaTest`) | Y | Y | Y | — | — | — | Y | — | — | Y | — | — | — |

**Cross-PR integration tests (design §15.5 high-value rows):**

| Test | Lands in PR |
|---|---|
| Accept invitation auto-creates LeaguePlayer | 6 |
| Accept with existing REMOVED player reactivates | 6 |
| Materialize occurrence promotes YES RSVPs + guests | 9 |
| STANDING_DERIVED sweep respects EXPLICIT rows | 10 |
| Waitlist FIFO promotion on YES drop | 10 |
| `copyTeamsFromPreviousSeason(dryRun=true)` doesn't persist | 6 |
| Forfeit bypasses GameOutcomeService | 7 |
| Dispute hard-deletes GameResult | 7 |
| Self-confirm blocked for non-admin | 7 |
| Admin override self-confirms | 7 |
| iCal feed returns empty for removed user | 13 |
| Chat member syncs on invitation accept | 11 |
| Chat role syncs on promote/demote | 11 |
| `LastAdminError` across Org + League + Group | 8 (parameterized) |
| Slug collision falls through `-2..-99` then errors | 4 |
| RRULE WEEKLY INTERVAL=2 with BYDAY across DST | 9 |
| **End-to-end Rick journey** | 13 |
| **End-to-end Maya journey** | 13 |

---

## 6. Rollout and verification

### Per-PR verification checklist

Before opening each PR:

```bash
./gradlew spotlessApply
./gradlew test
./gradlew bootJar                 # ensure fat-jar still builds
./gradlew bootRun --args='--spring.profiles.active=local'   # smoke start
```

- [ ] Spotless clean diff.
- [ ] All tests green.
- [ ] No new `*` imports (`grep -rn "^import .*\*;" src/` limited to modified files).
- [ ] No inline FQCNs in modified files (`grep -rEn "(com\.wilton|java\.)[a-z]+\.[A-Z][a-zA-Z]+\s+[a-z]" src/main/java/` against diff).
- [ ] `@Autowired` on constructors with dependencies.
- [ ] Modulith `Modules.of(Application.class).verify()` passes (or dedicated `ModulithTest`).
- [ ] Cerbos policies validate (`cerbos compile cerbos/policies/`).
- [ ] All DDL lands in `V1__initial_schema.sql` (CLAUDE.md convention — no V2+ chain for this pre-revenue app).

### Merge order gates

| Gate | Must pass before |
|---|---|
| Phase 0 RFC merged | PR 1 |
| PR 1 merged | PR 4 |
| PR 4 merged | PR 5, PR 8 |
| `core.GameOutcomeService` implemented in main | PR 7 merges (PR 7 PR can be open for review earlier with a stub) |
| PR 5 + PR 8 merged | PR 11 |
| PR 7 + PR 10 merged | PR 12 |
| All prior PRs merged | PR 13 |

### Branch strategy

- One feature branch per PR: `0102-leagues/pr-01-v2-migration`, `0102-leagues/pr-02-competition-domain`, etc. Base each PR on `main` (not on the previous PR) unless the previous PR is not yet merged — in which case stack on top and rebase after upstream merge.

---

## 7. Risks and mitigations

### 7.1 Cross-team dependency slippage

**`core.GameOutcomeService` not ready for PR 7.**
- *Mitigation:* Land PR 7 with a stub `GameOutcomeService` implementation returning empty `Optional` for all games. Standings will show everyone at 0-0-0 draws, but the pipeline compiles and tests run. Swap in the real implementation before merging to main. Coordinate with core owner on Q12 (requirements §13).

**Deprecated `BasketballGameListener` still writing score from stats during PR 7 rollout.**
- *Mitigation:* Q13. Add a feature flag `league.standings.read-from-metadata=true` (defaults true) so standings reads `*TeamMetadata` directly. Coordinate a core-team PR to delete `BasketballGameListener` in the same release cycle.

**`core.Game` column additions (PR 1 schema + entity update) might conflict with a concurrent core-team change.**
- *Mitigation:* Schedule PR 1 as the first and only change to `core.domain.Game` in a given sprint window. Coordinate with core owner in advance.

**Notification module ownership of `ChatRoomSyncListener`.**
- *Mitigation:* Design §16.1 and §9.3 already resolved — listener lives in `notification.listener` with exported lookup interfaces. PR 11 description is explicit. If notification owner pushes back, fall back to placing the listener in `league/listener/` and having it read `ChatRoomMemberService` via the existing public API.

**`User.icalToken` column — Phase 0 vs inline.**
- *Mitigation:* Land the column in `V1__initial_schema.sql` via PR 1, so it ships with leagues work. No Phase 0 coupling. The rotate mutation lives in `user` module (PR 13) but is trivial to add.

### 7.2 V1 as a single evolving migration

**Risk:** `V1__initial_schema.sql` grows large; a single syntax error or constraint conflict fails `bootRun` on a recreated dev DB.

**Mitigation:** Per-section testing via Testcontainers — spin up Postgres, apply V1, assert table list. In development, use `./gradlew bootRun --args='--spring.profiles.active=local'` with a recreated volume and monitor Flyway logs. Per CLAUDE.md, the app has no consumers, so V1 is rewritten freely rather than split into forward-only follow-ups.

### 7.3 Cerbos policy testing gap

**Risk:** Cerbos policies have no unit-test harness in this codebase; bugs only surface at integration-test time.

**Mitigation:** Dedicate one integration test per policy kind in the PR that introduces it (PRs 4, 5, 6, 7, 8, 9, 10 all have at least one). Standard pattern: create the resource, try the action with a principal who should be denied (expect `AccessDeniedException` / error-union variant), then with a principal who should be allowed. Cerbos policies in `cerbos/policies/` loaded by Testcontainers — tests catch real policy failures.

**Possible future follow-up:** dedicated Cerbos YAML linter job (Cerbos ships `cerbos compile --tests=...` — explore adding a `cerbos/tests/` directory in a later iteration, not this plan).

### 7.4 Rate-limiting scope creep

**Risk:** Bucket4j config sprawls across services.

**Mitigation:** Single `LeagueRateLimiter` component (PR 4) holds all buckets. New rate-limit rules add a method to `LeagueRateLimiter`, not a new component. Rate-limit tests live with the controller that consumes them.

### 7.5 Virtual threads + ThreadLocal

**Risk:** Per CLAUDE.md, `@RequestScope` and `RequestContextHolder` don't propagate. Principal attribute caching must not use either.

**Mitigation:** `LeaguePrincipalAttributeContributor` (PR 4) caches on `PlaygroundPrincipal` via `computeIfAbsent`. All viewer-scoped resolvers (`viewerIsAdmin`, `viewerMembership`, `Game.viewerCan*`) use `@BatchMapping`, not `@SchemaMapping`, to amortize Cerbos calls. Explicit unit test in `LeaguePrincipalAttributeContributorTest` verifies single-call-per-request.

### 7.6 Chat-owner permission drift

**Risk:** Requirements §3.3 says League MEMBER maps to `ChatRoomRole.MEMBER` with no OWNER. Existing notification module may have logic assuming OWNER exists.

**Mitigation:** PR 11 integration test explicitly asserts `ChatRoomMember.role in {ADMIN, MEMBER}` for league-owned and group-owned chat rooms. Chat moderation tests verify inherited mutations (`deleteChatMessage`, `removeChatRoomMember`, `updateChatRoomMemberRole`) work without OWNER role.

### 7.7 Modulith exports too lax / too strict

**Risk:** Spring Modulith `@ApplicationModule(allowedDependencies = ...)` mis-configuration blocks legitimate cross-module reads or permits unwanted ones.

**Mitigation:** Start lean — `league/package-info.java` exports only `league/shared/api/*` and `league/competition/api/*` (lookup interfaces). Widen only when `Modules.verify()` fails with a justified case. PR 5 establishes the first export (`LeagueChatRoomLookup`); subsequent PRs add minimal new exports.

### 7.8 Score-vs-result workflow confusion

**Risk:** Frontend or tests pass score fields to `reportGameResult` (as v3 envisioned).

**Mitigation:** GraphQL schema for `reportGameResult(gameId: ID!)` takes **only** `gameId`. PR 7's controller test asserts no score arguments. Requirements §4.6b explicitly documented.

### 7.9 iCal token leakage risk

**Risk:** Token in URL query string logged by reverse proxies.

**Mitigation:** Document in PR 13: tokens are rotatable. Tokens scoped to a single user. Revocation == rotation. No remediation beyond rotation for v1; future work could move token to header (requires CalDAV-style basic auth, out of scope).

---

## 8. Resolved decisions

Open questions from initial plan draft, resolved 2026-04-17 and updated with frontend-contract gap resolutions:

1. **Leagues enum columns → `TEXT`** to match existing V1 conventions (`game.game_status`, `chat_room.room_type`, etc.). No `VARCHAR(n)` for role/status/visibility discriminators. Sport-type / enum-like columns keep length bounds as implicit convention only, not DB-level.
2. **`LeagueChatRoomSyncListener` lives in the notification module.** Matches design §9.3 / §16.1 and existing `CoreEventNotificationListener` / `UserEventNotificationListener` patterns. League module exports `LeagueChatRoomLookup` / `GroupChatRoomLookup` interfaces for chat-room resolution.
3. **`league_team_captain_idx` partial index stays.** Required by `LeaguePrincipalAttributeContributor.findIdsWhereCaptain(userId)` for `captainOfLeagueTeamIds` principal attribute. Captain is display-only *in Cerbos terms* but still needs an efficient reverse-lookup.
4. **`rotateIcalToken` mutation ships in PR 13** (iCal endpoints PR). PR 1 adds the `ical_token` column only; the mutation co-locates with the feed endpoints that use it.
5. **Cerbos policy test harness (`cerbos/tests/`)** deferred to a post-v1 follow-up. Non-blocking.
6. **PR 4 uses facade stubs** for unfilled membership wiring (`LeagueMembershipFacade`, `GroupMembershipFacade` interfaces in `shared/`). PR 5 / PR 8 provide real implementations. No `@ConditionalOnBean` — simpler, mergeable.
7. **`lastEditedBy` / `lastEditedAt` on Game — explicitly deferred to v2.** These audit fields (Gap 6) are not included in v1. The `AbstractAuditingEntity` `updatedBy`/`updatedAt` fields exist at the entity level but are not exposed on the `Game` GraphQL type as dedicated `lastEditedBy`/`lastEditedAt` fields. Post-v1 follow-up: expose the underlying audit fields under a consistent naming convention once the edit-history story is scoped.
8. **`Game.leagueId`/`seasonId`/`groupId` scalar fields removed from GraphQL (Gap 11 — breaking change).** PR 1 removes the scalar FK fields from the `Game` GraphQL type. PR 5 adds `@BatchMapping` resolvers for `league`, `season`, `group` returning typed objects. PR 9 adds `sourceSeries`. The JPA columns are retained; only the raw FK scalars are dropped from the API surface.
9. **`createScheduledGames` batch cap is 50 (Gap 3).** Aligns with the `sendInvitations` cap pattern (200 for invites; 50 for game scheduling — lower cap due to heavier per-row transaction overhead).
10. **`reportGameResultWithScore` supersedes but does not hard-remove the three-mutation sequence (Gap 9).** The old `reportGameResult(gameId)` mutation remains for clients that enter scores separately via `updateTeamMetadata`. `reportGameResultWithScore` is the atomic variant for clients that have score data at report time. Both paths converge on the same `GameResult` row.
