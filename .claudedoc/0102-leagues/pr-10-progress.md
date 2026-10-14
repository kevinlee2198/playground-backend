# PR 10 — Casual: OccurrenceRsvp + StandingRsvp + waitlist

**Branch:** `0102-leagues/pr-10-rsvp` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 10
**Requirements ref:** §3.14–3.15, §4.1 (`GameSeries.myStandingRsvp`, `GameSeriesOccurrence.rsvps`),
§4.10, §8 (#13/#14), design §5.4, §5.5, §14.2, §15.5
**Depends on:** PR 9 (GameSeries + materialization, merged as #143).
**Status:** **Implemented** — steps A–G landed on the branch (see §9 for the deviations taken during
implementation). The spec below is preserved as the design record.

> **Plan review incorporated.** Every §PR-10 claim in the implementation plan was verified against
> `main`. Material corrections, all folded in below:
> the plan's `tombstoneFor`/`untombstoneFor` and `findBySeriesIdInAndLocalOccurrenceDateInAndUserId`
> do not exist (§1.2 — built here); design §5.4's sweep code calls APIs that don't exist
> (`series.getGroup()`, a 5-arg `rruleExpander.expand`) — rewritten against
> `SeriesOccurrenceCalculator` (§2.6); design §14.2's waitlist FIFO keys on `created_at`, which
> lets a stale NO/MAYBE row that flips to YES-at-cap **jump the queue** — a `waitlisted_at`
> column replaces it and **the plan's "Flyway migrations: none" is overturned** (V1 edit, §2.1);
> `updateStandingDerivedFuture` (PR 1) bypasses the cap and never promotes a vacated YES — it is
> **replaced**, not called (§2.6); `OccurrenceRsvpChangedEvent` / `StandingRsvpChangedEvent` are
> **dropped** (no v1 consumer — requirements §8 has no notification for them; PR 8/9 precedent);
> only `WaitlistPromotedEvent` survives (PR 11's #14); the plan's "concurrent YES upserts" and
> "no deadlock" acceptance criteria are satisfied by the series-row lock argument, not by a
> concurrency test (§3.4, same stance as PR 9 §3.4); `actualStatus` is **dropped** from the upsert
> result (it is `rsvp.status`); `rsvps(status)` loses its argument (§2.8 — a `@BatchMapping` cannot
> take `@Argument`; the list is group-bounded, clients filter).

> **Design review incorporated** (4 blockers, 13 should-fixes, 11 nits — all resolved below).
> Material outcomes: **(1)** the post-withdrawal guest swap cannot run as the system user —
> `createGuestParticipant` writes `added_by_user_id = principal.id()` and the system id (−2) is not a
> `playground_user` row (FK) — core gains an explicit-attribution overload (§2.4, §4.3); **(2)**
> `rsvps(status)` cannot be a `@BatchMapping` with an argument — argument dropped (§2.8); **(3)**
> standing changes **reconcile in place** instead of delete-and-rederive, so a `startsFromDate`-only
> edit never costs a held YES or a queue position (§2.6); **(4)** departure cleanup deletes **all** of
> the user's unresolved rows (tombstoned or not, any date) — otherwise un-skip resurrects a departed
> member's YES (§3.6); **(5)** one promotion primitive `promoteUpToCap` replaces "one promotion per
> vacated slot", so a lowered cap takes effect by attrition and un-skip/cap-raise drain the waitlist
> (§2.5); **(6)** no `clearAutomatically` on the bulk tombstone updates (it would detach the locked
> series the caller is about to save); the updates run before any RSVP read (§2.2, §4.5); **(7)**
> the shared series-auth helper keeps PR 9's two-tier denial for admin actions (§2.4, §3.5); **(8)**
> departure locks the group's series with one ordered `@Lock` query, not a load-then-lock (§3.6);
> **(9)** removing an RSVP covered by a standing RSVP **reverts to the standing default** (the sweep
> would re-create it anyway) (§4.2); **(10)** the RSVP actions live on `game_series.yaml` as
> member-level verbs (`rsvp`, `withdraw_rsvp`, `standing_rsvp`) following the `materialize`
> precedent — the plan's two near-empty policies are **not** created (§2.3; deviation recorded in
> §8); **(11)** the status/`waitlistedAt` invariant lives on the entity (`changeStatus`), waitlist
> selection in one package-private component (§3.2); **(12)** `upcomingOccurrences` also reports
> `game.startDate` for materialized dates (§2.9); **(13)** guest names are validated at RSVP time
> (§2.7). Verified correct: the §3.5 Hibernate diagnosis (managed entity + lock upgrade ⇒ version
> check), the system principal's `system` Cerbos role, the "no self-only Cerbos condition" argument.

> **PM behavior review incorporated** (3 blockers, 7 should-fixes; agrees with six of the original
> seven open items, overturns one). Material outcomes: **(a)** RSVP writes are **rejected once the
> occurrence's start instant has passed** — upsert, remove, and withdraw (overturns the "no past-date
> rejection" proposal: a retroactive YES→NO would fire #14 for a game already played and promote a
> waitlister into its participant list) (§3.7); **(b)** **a guest counts as a slot and the party is
> all-or-nothing** — ten members each with a +1 would put 20 people on a court capped at 10
> (§2.5; **product decision, pending user sign-off**, §8); **(c)** departure also **withdraws** the
> member from future SCHEDULED materialized games (a frozen WAITLIST row could otherwise be promoted
> into a game they no longer belong to) (§3.6); **(d)** withdrawal removes the **whole party** — the
> promoted guest participant is recorded on the RSVP row at materialization so it can be removed
> (§2.1, §4.3); **(e)** TEAM-game withdrawal also removes the caller from any team instance (core
> permits self-removal while not FINALIZED, `team_instance.yaml:77-88`) (§4.3); **(f)**
> `removeStandingRsvp` on an ENDED series deletes only the standing row (requirements §3.9 keeps
> occurrence rows read-only) (§4.4); **(g)** promotions keep the row's `source` (a system promotion
> is not a user write) (§3.2); **(h)** a post-materialization **late-join** is flagged as a cross-PR
> product decision (§8 — recommended: defer, "materialize late" is the group norm and the window is
> at most 7 days early). Requirement amendments the spec implies are recorded in §7.1.

---

## 1. What already exists (DO NOT recreate)

**1.1 Domain (`league/casual/domain/`)** — `OccurrenceRsvp` is complete: `@Table("occurrence_rsvp")`,
**plain entity (not `AbstractAuditingEntity`)** with `@CreationTimestamp createdAt` /
`@UpdateTimestamp updatedAt` matching V1's `created_at`/`updated_at`; fields `seriesId`,
`localOccurrenceDate`, `userId`, `status` (`RsvpStatus{YES,NO,MAYBE,WAITLIST}`), `source`
(`RsvpSource{STANDING_DERIVED,EXPLICIT}`), `guestName`, `resolvedToGameId`, `tombstonedAt`. No
`@Version` (the series row lock is the mutex, §3.4). Public `setStatus` exists — **removed** in §3.2.
`StandingRsvp` is complete and **does** extend `AbstractAuditingEntity<Long>`: `seriesId`, `userId`,
`defaultStatus` (`RsvpStatus` — the YES/NO/MAYBE restriction is **not** enforced in Java; §2.7
enforces it in the schema), `startsFromDate` (nullable). `GameSeries.isSkipped(date)`,
`maxParticipants` (nullable), `@Version`.

**1.2 Repositories** — `OccurrenceRsvpRepository`: `findBySeriesIdAndLocalOccurrenceDateForUpdate`
(`PESSIMISTIC_WRITE`, **excludes tombstoned rows**), `findBySeriesIdAndLocalOccurrenceDateAndUserId`
(no tombstone filter), `findBySeriesIdAndLocalOccurrenceDate`,
`findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull` (PR 9's YES finder),
`markResolvedToGame` (native bulk UPDATE, no `clearAutomatically` — loaded rows go stale after it),
`updateStandingDerivedFuture` (native; **replaced in PR 10, §2.6 — delete it and its repository
test**). `StandingRsvpRepository`: `findBySeriesIdAndUserId`, `findBySeriesId`.
`GameSeriesRepository.findByIdForUpdate`, `findByGroupIdAndStatus` (unlocked, unordered — **not**
usable for departure cleanup, §3.6). `GameRepository.findBySourceSeriesIdAndSourceOccurrenceDate`
(the "is this occurrence materialized" probe) and `…DateIn` (window form). Core
`IndividualParticipantRepository.findByGame_IdAndUserId`. **Nothing** for tombstoning, waitlist
ordering, or batch `(series, date)` lookups exists.

**1.3 Exceptions (`league/exception/`)** — `OccurrenceAlreadyMaterializedException(Long, LocalDate)`
exists **unused since PR 1** (PR 9 declined to use it for idempotent materialization). PR 10 gives it
its producer (§3.3). `OccurrenceSkippedException`, `InvalidOccurrenceDateException`,
`GameSeriesEndedException`, `GameSeriesNotFoundException`, `GroupArchivedException` all exist with
GraphQL error DTOs in `league/casual/controller/dto/error/`.

**1.4 Series services (PR 9)** — `GameSeriesServiceImpl.addGameSeriesSkipDate` /
`removeGameSeriesSkipDate` go through `lockForSkipDateChange`: unlocked `findById` → Cerbos →
`findByIdForUpdate` → archived-group guard → array mutation. **PR 10 adds the tombstone hooks after
the lock** (§4.5). `updateGameSeries` has **no** series lock (optimistic `@Version` only).
`GameFromSeriesServiceImpl.createGameFromSeriesOccurrence` already promotes YES rows + guests for
INDIVIDUAL formats (as the materializer, who is game owner) and calls `markResolvedToGame`
unconditionally; it has a package-private `Clock` constructor (reuse the pattern for "today").
`GameSeriesServiceImpl.resource(groupId, seriesId)` is the package-private `game_series` resource
builder; `authorize(...)` decides member vs non-member denial with a second `read` check (PR 9 §9.5).
`upcomingOccurrences` → `toOccurrence` computes `startInstant` from the **current** rule even for a
materialized date (ignores its `game` argument) — fixed in §2.9.

**1.5 Authorization plumbing** — `LeaguePermissionContext.isAllowed(principal, resource, action)` with
`group_member` / `group_admin` from `derived_roles_league.yaml` (`league_roles`), keyed on resource
attr `groupId` against `principal.groupRoles` (**active memberships only** —
`LeaguePrincipalAttributeContributor.loadGroupRoles` filters `departedAt IS NULL`).
`LeaguePermissionContext.buildPrincipal` hard-codes roles to `{"user"}` — a `system` wildcard in a
league policy is unreachable through it. `PlaygroundResourceAction` has `READ/LIST/REMOVE/UPDATE/
MATERIALIZE/…` but no RSVP verbs (action strings derive from `toString().toLowerCase()`). Core's
`individual_participant.yaml`: `create` for `game_owner`/`game_editor`/`game_group_admin`, plus
PUBLIC self-join and accepted-invitee self-join rules; `delete` for owner/editor/group admin **and
self when `game_status != FINALIZED`**; `system` wildcard. `team_instance.yaml`: `remove_user` for
owner/editor/group admin **and self** (`principal.id in team_member_ids`, not FINALIZED).
`SecurityUtil.getSystemUser()` has id `SecurityConstants.SYSTEM_USER_ID = −2`, which is **not a
`playground_user` row**; its `ROLE-SYSTEM` authority is lowercased to the Cerbos role `system` by
`SecurityUtil.convertPlaygroundUserToPermissionPrincipal` (which `GamePermissionPrincipals.build`
keeps). On main the system user is used for **reads only** (`core/listener/GameNotificationListener`);
no core write runs as the system user today. `createGuestParticipant` writes
`GuestParticipant.addedByUserId = principal.id()` (NOT NULL FK to `playground_user`) and rejects blank
names (`GameParticipantServiceImpl:277-285`); it returns the guest's `IndividualParticipant`.

**1.6 GraphQL / infra** — `GameSeriesOccurrenceGraphQLDto` is a **record**
`(series, localOccurrenceDate, startInstant, isSkipped, materializedGame)` — usable as a
`@BatchMapping` key. `BatchUserResolver.resolveBatch(...)` (`league/competition/controller/`) is the
`user: User!` batch pattern (`GroupMembershipController.membershipUser`; no blocked-user handling to
mirror). Result unions register in `ResultUnionTypeResolverConfiguration` (GameSeries block
~165-171). `group/game-context.graphqls` is the extend-`Game` precedent. The repo has **no
`BatchLoaderRegistry` / `DataLoader` precedent** — batch fields are `@BatchMapping` only, and Spring
GraphQL batch methods cannot take `@Argument`. `Group.timezone` (String) is the wall-clock anchor.
Requirements §4.14 already lists `OccurrenceAlreadyMaterializedError`.

**1.7 Membership departure** — `removeGroupMember` / `leaveGroup` set `departedAt` and publish
`GroupMembershipChangedEvent`; **nothing touches RSVPs**. A departed member's future YES would still
be promoted at materialization. PR 10 closes this (§3.6).

**1.8 PR 9 follow-ups PR 10 inherits** (`pr-09-pr-description.md` "Known follow-ups") — all four touch
PR 10 code and are folded in: (a) skip-dating a materialized occurrence (§4.5), (b) the unlocked
auth read → row lock re-read surfacing an optimistic-lock error (§3.5), (c) `GameDefaultsRequiredError`
unreachable from `createGameSeries` (§2.10), (d) `Game.sourceOccurrence` N+1 group lookup and
rule-recomputed `startInstant` (§2.9). Plus PR 9 §6's deferred ITs: YES-promotion + guests, skip-date
tombstones (§6).

---

## 2. What PR 10 adds

### 2.1 `occurrence_rsvp` columns (new — design gaps; **V1 Flyway edit**)
- **`waitlisted_at TIMESTAMPTZ`** — design §14.2 picks the oldest WAITLIST row by `created_at`. A
  row is created the first time a user answers at all; a member who said NO a month ago and flips to
  YES on a full occurrence would be placed **ahead** of everyone who waitlisted last week.
  `updated_at` is wrong too (a guest-name edit would bump the position). Set when a row enters
  WAITLIST, cleared when it leaves, re-entry gets a fresh value (back of the queue). CHECK
  `((status = 'WAITLIST') = (waitlisted_at IS NOT NULL))`; `occurrence_rsvp_waitlist_idx` becomes
  `(series_id, local_occurrence_date, waitlisted_at, id) WHERE status = 'WAITLIST'`. Ties (sweep
  rows created in one transaction share `Instant.now(clock)`) break on `id` — deterministic.
- **`promoted_guest_participant_id BIGINT REFERENCES individual_participant(id) ON DELETE SET NULL`** —
  set by materialization when a YES row's guest is promoted (INDIVIDUAL games), so a later withdrawal
  can remove the whole party (§4.3). Nullable; null for TEAM games and guest-less rows.
- Entity fields `waitlistedAt: Instant`, `promotedGuestParticipantId: Long`. The invariant is
  maintained by the entity (§3.2), never by a setter.

### 2.2 Repository additions
- `OccurrenceRsvpRepository`:
  - `findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(seriesIds, dates)` — `rsvps`
    batch (over-fetches the cross product; the resolver filters to the exact pairs it asked for;
    sorted in memory, §2.8) *(step F)*; also reused by the sweep's window preload (with tombstoned
    rows: a second variant **without** the tombstone filter, `findBySeriesIdAndLocalOccurrenceDateIn`
    — single series, all rows) *(step E)*.
  - `findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(seriesIds, dates, userId)`
    — `myRsvp` batch (the plan's shape plus the tombstone filter; bounded by the batch's dates, not
    by the series' history) *(step F)*.
  - `findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNullAndTombstonedAtIsNull(seriesId, userId,
    STANDING_DERIVED)` — the user's unresolved derived rows for standing reconciliation (date filter
    in memory; one user's rows per series) *(step E)*.
  - `findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(seriesIds, userId)` — departure cleanup,
    tombstoned included *(step D)*; `findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(...)` — the
    departed member's frozen rows, to withdraw from SCHEDULED future games *(step D)*.
  - `findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(seriesId,
    WAITLIST, today)` — cap-raise: which future dates have a waitlist *(step E)*.
  - `@Modifying` **JPQL** `tombstone(seriesId, date, now)` — `set tombstonedAt = :now, updatedAt =
    :now where … and tombstonedAt is null`; `untombstone(seriesId, date, now)` — `set tombstonedAt =
    null, updatedAt = :now where … and tombstonedAt is not null`. **No `clearAutomatically`**: the
    caller holds the locked `GameSeries` (with its edited `skipDates`) and the `Group`; clearing
    would detach them and the subsequent `save` would merge a detached instance. No RSVP entity is
    loaded before either update on either path (§4.5) — documented on the methods *(step C)*.
  - Delete `updateStandingDerivedFuture` + its default overload + `OccurrenceRsvpRepositoryTest.UpdateStandingDerivedFuture`.
- `StandingRsvpRepository`: `findBySeriesIdInAndUserId(seriesIds, userId)` (`myStandingRsvp` batch;
  also departure cleanup) *(steps D, F)*.
- `GameSeriesRepository`: `@Query("select gs.groupId from GameSeries gs where gs.id = :id")
  Optional<Long> findGroupIdById(Long id)` — the auth-read projection (§3.5; a `@Query` because a
  derived method cannot project a scalar) *(step B)*; `@Lock(PESSIMISTIC_WRITE)
  List<GameSeries> findByGroupIdAndStatusOrderByIdAsc(groupId, status)` — departure cleanup locks
  the group's ACTIVE series in one statement, in id order, with nothing managed beforehand (§3.6)
  *(step D)*.

### 2.3 Cerbos — member-level verbs on `game_series.yaml` (deviation from the plan's 2 policies)
The plan's `occurrence_rsvp.yaml` / `standing_rsvp.yaml` would be pure `groupId` member gates: their
`read`/`list` rules are never evaluated (reads ride the parent occurrence/series gating, §2.8) and a
`system` wildcard is unreachable through `LeaguePermissionContext` (§1.5). Following the
`materialize` precedent, `game_series.yaml` gains one rule: `rsvp` (upsert + remove), `withdraw_rsvp`,
`standing_rsvp` (upsert + remove) → `group_member` OR `group_admin`, with a comment that the
services only ever write the caller's own row — no "on behalf of" action exists in v1
(requirements §4.10), so an `ownerId == principal.id` condition would guard nothing; a future
on-behalf-of action adds it deliberately. `PlaygroundResourceAction.RSVP`, `WITHDRAW_RSVP`,
`STANDING_RSVP`. No new `ResourceKinds`. After editing the policy: `./gradlew test --rerun`
(PR 9 §9.9). Recorded in §8 for sign-off since the plan and design §8.4 list two kinds.

### 2.4 Services (`league/casual/service/` + `impl/`)
- **`OccurrenceRsvpService`** — `upsertOccurrenceRsvp(UpsertOccurrenceRsvpRequest, principal)`,
  `removeOccurrenceRsvp(seriesId, date, principal)`, `withdrawFromOccurrence(seriesId, date,
  principal)` (§4.1–4.3); internal, principal-free, same transaction as the caller:
  `tombstoneOccurrence(series, date)` / `untombstoneOccurrence(series, date)` (skip-date hooks, §4.5),
  `dropRsvpsForDepartedMember(groupId, userId)` (membership departure, §3.6), `promoteUpToCap(series,
  date)` (cap raise, §4.6); reads: `findForOccurrences(Collection<SeriesDate>)`,
  `findMineForOccurrences(Collection<SeriesDate>, principal)`. `record SeriesDate(Long seriesId,
  LocalDate date)` in `service/dto/`.
- **`StandingRsvpService`** — `upsertStandingRsvp(UpsertStandingRsvpRequest, principal)`,
  `removeStandingRsvp(seriesId, principal)`, `sweepForSeries(seriesId)` (principal-free — PR 12's
  job and the un-skip hook), `findMineForSeries(Collection<Long> seriesIds, principal)` (§4.4).
- **`OccurrenceWaitlist`** (package-private `@Component` in `service/impl/`) — the single home of
  `effectiveStatus(series, rows, party, answer)` and `promoteUpToCap(series, date, lockedRows, gameId)`
  (§2.5), used by both services, the skip-date/cap hooks and departure. Publishes
  `WaitlistPromotedEvent`.
- **`SeriesAccess`** (package-private `@Component`) — `lockAsMember(seriesId, action, resourceFactory,
  principal)` / `lockAsAdmin(...)`: projection read of `groupId` (§3.5) → Cerbos → denial handling →
  `findByIdForUpdate` → locked `GameSeries`. `lockAsMember` maps any denial to
  `GameSeriesNotFoundException` (member-level actions: a denial can only be a non-member).
  `lockAsAdmin` keeps PR 9's two-tier denial (second `read` check → non-member NotFound, member
  `InsufficientGroupRoleException`). Retrofitted into `GameFromSeriesServiceImpl` (member),
  `lockForSkipDateChange` and `updateGameSeries` (admin — the latter **gains** the lock, §4.6).
- All services take `Clock` via the PR 9 package-private-constructor pattern; "today"/"now" are
  `clock`-derived; "today" is computed in the series' group timezone.
- **Core additions** *(step D)*: `GameParticipantService.createGuestParticipant(gameId, displayName,
  addedByUserId, principal)` overload — authorization unchanged (`update` on the game as `principal`),
  attribution explicit. Needed because the post-withdrawal swap runs as the system user (§4.3), whose
  id is not a `playground_user` row; attributing the guest to the promoted member is also the truthful
  record. The existing 3-arg method delegates with `principal.id()`.

### 2.5 Waitlist, parties and the cap (the one place status changes)
- **Party** = the member plus their guest if `guestName != null`; `size ∈ {1, 2}`. **A guest counts as
  a slot** (PM decision pending sign-off, §8): `yesCount(rows) = Σ over YES rows of party size`.
  `cap = series.maxParticipants` (null ⇒ unlimited, nothing is ever waitlisted).
- `effectiveStatus(answer = YES, party)`: `room = cap − yesCount(rows excluding this row)`; party fits
  (`size ≤ room`) ⇒ `YES`, else ⇒ `WAITLIST`. **All-or-nothing**: a YES+guest with one slot left
  waitlists the party. The rule is uniform — adding a guest to a held YES at cap re-evaluates the
  party of two and waitlists it (the response's `wasWaitlisted` says so; the member can re-tap YES
  without the guest to get their single slot back if it is still free). A row already WAITLIST
  asking YES again stays WAITLIST **keeping `waitlistedAt`** (a repeated tap is not a re-entry).
- **`promoteUpToCap(series, date, lockedRows)`** — the only promotion primitive: walk WAITLIST rows
  by `(waitlistedAt, id)`; for each, if its party fits the remaining room, promote (`changeStatus(YES)`,
  `source` kept, `WaitlistPromotedEvent(seriesId, date, userId, gameId-or-null)`), else skip it and
  continue (a party of two at the head must not leave a single freed slot empty). Called after any
  transition out of YES (upsert, remove, withdraw, standing change, departure), after untombstone,
  and after a cap raise. Because it promotes only while `yesCount < cap`, **a lowered cap takes
  effect by attrition**: nobody is demoted, and dropouts are not backfilled until the count is
  under the new cap.
- No demotion ever (requirements say nothing; demoting people who already committed is the wrong
  product behavior — stated on `updateGameSeries`'s description).

### 2.6 Standing sweep and standing changes (design §5.4, rewritten against real APIs)
`applyStanding(series, timezone, standing, today, windowRows)`: occurrences =
`occurrenceCalculator.occurrenceDates(series, tz, today, today + 14d)` minus `series.isSkipped`,
minus dates `< standing.startsFromDate`, minus **materialized** dates (preloaded with
`findBySourceSeriesIdAndSourceOccurrenceDateIn`; RSVPs are frozen post-materialization). For each
date with **no row at all** for `(series, date, user)` in `windowRows` (preloaded once per sweep,
tombstoned included — a tombstoned row means the date was skipped and the row will return on un-skip
with its history): create a `STANDING_DERIVED` row via `effectiveStatus(defaultStatus, party size 1)`
(a standing YES at cap waitlists, requirements §3.15). Existing rows of either source are untouched.
`sweepForSeries(seriesId)`: series lock **first**, then ENDED ⇒ return; `findBySeriesId` standings in
id order → `applyStanding` each (deterministic who-gets-the-last-slot). The nightly job (PR 12) and
the un-skip hook (§4.5) call this; PR 12 runs one transaction per series.
**Standing change** (`upsertStandingRsvp` on an existing standing, or `removeStandingRsvp`) is a
**diff over the user's unresolved, non-tombstoned, future (`date ≥ today`) `STANDING_DERIVED` rows**,
occurrence rows locked per date:
- `date < new startsFromDate` (or remove): delete the row; `promoteUpToCap` if it was YES.
- the row already satisfies the new default (status equals it, or status is YES/WAITLIST against a
  YES default): keep it — **a `startsFromDate`-only edit or a re-save never costs a held YES or a
  queue position**.
- otherwise: `changeStatus(effectiveStatus(newDefault))`, `promoteUpToCap` if it left YES, source
  stays `STANDING_DERIVED`.
Then (upsert only) `applyStanding` fills the gaps. EXPLICIT rows are never touched (requirements
§3.15). This replaces `updateStandingDerivedFuture`, which set the new status blindly (over the cap
on a flip to YES; no backfill on a flip away).

### 2.7 GraphQL — `src/main/resources/graphql/group/rsvp.graphqls`
- `enum RsvpStatus { YES NO MAYBE WAITLIST }`, `enum RsvpSource { STANDING_DERIVED EXPLICIT }`,
  `enum RsvpAnswer { YES NO MAYBE }` — the **input** enum for both mutations (WAITLIST is an outcome,
  never a request) and `StandingRsvp.defaultStatus`'s type (the YES/NO/MAYBE invariant is
  unrepresentable rather than validated). Java stays `RsvpStatus`; Spring GraphQL maps enums by name.
- `type OccurrenceRsvp implements Node { id: ID!, series: GameSeries!, localOccurrenceDate: Date!,
  user: User!, status: RsvpStatus!, source: RsvpSource!, guestName: String, waitlistedAt: DateTime,
  createdAt: DateTime! }` — `series` so a mutation response can navigate back to its occurrence for
  cache updates; `waitlistedAt` so the UI can say "you're #N"; `resolvedToGame` is **not** exposed
  (the occurrence's `materializedGame` already says it).
- `type StandingRsvp implements Node { id: ID!, series: GameSeries!, user: User!, defaultStatus:
  RsvpAnswer!, startsFromDate: Date }`.
- `extend type GameSeriesOccurrence { rsvps: [OccurrenceRsvp!]!, myRsvp: OccurrenceRsvp }` — no
  `status` argument (§2.8); tombstoned excluded; **frozen rows included** after materialization
  (the TEAM-game who's-coming list, PR 9 §3.6); ordered `(waitlistedAt NULLS LAST, updatedAt, id)`:
  answered members first by when their current answer was given, then the waitlist in queue order.
  Plain list, not a connection — bounded by group size (`occurrence_rsvp_identity_uidx`), same
  reasoning as `upcomingOccurrences`. No per-row auth: the parent occurrence only resolves for
  members (precedent: `GameSeries.group`). Guest names, NO answers and the waitlist order are
  visible to every member — expected in a pickup group.
- `extend type GameSeries { myStandingRsvp: StandingRsvp }`.
- Inputs: `UpsertOccurrenceRsvpInput { seriesId: ID!, occurrenceDate: Date!, answer: RsvpAnswer!,
  guestName: String }` — `guestName` is **stripped, rejected when blank or longer than 100
  characters, and accepted only with `answer: YES`** (`IllegalArgumentException` → BAD_REQUEST, PR 9's
  `requirePositive` precedent; validated **before** the series lock); an upsert **fully replaces**
  `guestName` — a re-tap of YES without it drops the guest; a guest rides along through the waitlist.
  `OccurrenceRsvpTargetInput { seriesId: ID!, occurrenceDate: Date! }` (remove + withdraw),
  `UpsertStandingRsvpInput { seriesId: ID!, defaultStatus: RsvpAnswer!, startsFromDate: Date }`.
- Responses: `UpsertOccurrenceRsvpResponse { rsvp: OccurrenceRsvp!, wasWaitlisted: Boolean! }`
  (`wasWaitlisted` ≡ `answer == YES && rsvp.status == WAITLIST` — true on a repeated tap while
  waitlisted; `actualStatus` **is** `rsvp.status`), `RemoveOccurrenceRsvpResponse { rsvp:
  OccurrenceRsvp }` (**null = you are now a non-responder; non-null = reverted to your standing
  default**, §4.2), `WithdrawFromOccurrenceResponse { rsvp: OccurrenceRsvp!, promotedUser: User }`,
  `UpsertStandingRsvpResponse { standingRsvp: StandingRsvp! }`, `RemoveStandingRsvpResponse {
  removed: Boolean! }`.
- Errors (new DTOs; exceptions new unless noted): `OccurrenceAlreadyMaterializedError { seriesId,
  occurrenceDate }` (exception exists, §1.3), `OccurrenceAlreadyStartedError { seriesId,
  occurrenceDate, startInstant }` (§3.7), `OccurrenceNotMaterializedError { seriesId, occurrenceDate }`,
  `OccurrenceRsvpNotFoundError { seriesId, occurrenceDate }` (withdraw with no YES/WAITLIST row),
  `GameNotScheduledError { gameId, status }` (withdraw after the game left SCHEDULED). Reused:
  `GameSeriesNotFoundError`, `GameSeriesEndedError`, `OccurrenceSkippedError`,
  `InvalidOccurrenceDateError`. **No `InsufficientGroupRoleError`** on any RSVP union — every action is
  member-level, so a denial is always "not found" (§3.1). `AddGameSeriesSkipDateResult` gains
  `OccurrenceAlreadyMaterializedError` (§4.5).
- Unions list exactly the producible errors (PR 9 rule); register all five in
  `ResultUnionTypeResolverConfiguration`.
- Mutations: `upsertOccurrenceRsvp`, `removeOccurrenceRsvp`, `withdrawFromOccurrence`,
  `upsertStandingRsvp`, `removeStandingRsvp(seriesId: ID!)`. Descriptions state the reminder-audience
  consequence (#13 reminds YES + non-responders): a NO is an answer, a removed RSVP with no standing
  makes the member a non-responder, a removed RSVP with a standing reverts to the standing default.
- Controllers: `OccurrenceRsvpController` (3 mutations + `rsvps`/`myRsvp` batch resolvers +
  `OccurrenceRsvp.user`/`series`), `StandingRsvpController` (2 mutations + `myStandingRsvp` +
  `StandingRsvp.user`/`series`). Field resolvers take the principal via `@ContextValue(required =
  false)` + anonymous fallback; mutations via `@AuthenticationPrincipal` (PR 9 convention).
  Converters follow `*InputGraphQLDtoTo*Request` / `*To*GraphQLDto`.

### 2.8 Batch resolvers (Gap 12 + `rsvps` + `myStandingRsvp`)
`GameSeriesOccurrence.rsvps` / `myRsvp` are `@BatchMapping`s keyed on the record DTO (no `@Argument`
— Spring GraphQL batch methods accept only sources, principal, context values and the loader
environment, because a `DataLoader` merges calls regardless of arguments; the plan's `rsvps(status)`
is therefore dropped and clients filter the group-bounded list). Collect distinct `SeriesDate` pairs
→ one `…SeriesIdIn…DateIn…` query → bucket by pair → in-memory sort → `HashMap` results (nullable
values — CLAUDE.md). `myRsvp` for an anonymous principal → all null without a query.
`myStandingRsvp` keys on `GameSeriesGraphQLDto` → `findBySeriesIdInAndUserId`. `OccurrenceRsvp.series`
/ `StandingRsvp.series` batch through `GameSeriesService.findReadableByIds` (one Cerbos check per
group, PR 9 §3.2) — the parent was already member-gated, but the DTO is also reachable from mutation
responses, so the live check is kept.

### 2.9 `Game.sourceOccurrence` / `upcomingOccurrences` `startInstant` (PR 9 follow-up d)
`GameSeriesService.occurrenceOf(series, date)` loads the group per call → N+1 from
`GameContextGroupContributor.gameSourceOccurrence`, and both it and `upcomingOccurrences.toOccurrence`
recompute `startInstant` from the **current** rule — after a `dtstart` edit the same occurrence shows
two different instants depending on the path. Fix: **whenever a game exists, `startInstant =
game.startDate`** (the materialized truth) — in `toOccurrence` and in the contributor, which builds
the occurrence DTO itself from the game (`isSkipped = series.isSkipped(date)`, `materializedGame =
game`). `occurrenceOf` and its group lookup are **deleted**.

### 2.10 `GameDefaultsRequiredError` reachability (PR 9 follow-up c)
`CreateGameSeriesInput.gameDefaults` is `GameMetadataInput!`, so `requireMatching`'s null branch is
unreachable from `createGameSeries`, and a SOFTBALL/SWIM series request lands on the misleading
`GameDefaultsSportMismatchError(expected SOFTBALL, provided BASKETBALL)`. Fix in
`GameDefaults.requireMatching`: check `SUPPORTED_SPORTS.contains(sport)` **first** and throw
`GameDefaultsRequiredException(sport, SUPPORTED_SPORTS)` with the message "Sport X has no game
defaults; supported sports: […]". The error type's fields already say what the client needs; its
schema description now covers both "omitted" and "unsupported sport". `createLeague` gets the same
behavior for free (same latent bug).

---

## 3. Critical correctness rules

### 3.1 Authorization on every write — member-level, self-only, auth before lock
Every RSVP mutation: projection read `findGroupIdById` (no managed entity, §3.5) → Cerbos on
`game_series` carrying `groupId` → denial ⇒ `GameSeriesNotFoundException` (a denial can only be a
non-member — every RSVP action is member-level, so there is no `InsufficientGroupRoleError` branch) →
`findByIdForUpdate(seriesId)` → **re-check active membership** (`findByGroupIdAndUserIdAndDepartedAtIsNull`,
one indexed query) — closes the race where a member authorizes, waits on the series lock held by
their own removal (§3.6), and writes a row after the cleanup. The row written is always `(seriesId,
date, principal.id)` — the request carries no `userId`. The sweep and the departure/skip-date/cap
hooks are internal and principal-free; they run inside a transaction whose entry point already
authorized.

### 3.2 One status mutator
`OccurrenceRsvp.changeStatus(RsvpStatus, Instant now)` maintains `waitlistedAt` (set on entry to
WAITLIST, cleared on exit, untouched on WAITLIST→WAITLIST); the public `setStatus` is removed. The
DB CHECK (§2.1) backs it. `source` is set explicitly by callers (user writes ⇒ `EXPLICIT`; sweep ⇒
`STANDING_DERIVED`; promotions and reconciliations ⇒ unchanged). Bulk JPQL updates never touch
`status`.

### 3.3 Post-materialization rows are read-only — except withdrawal
Any `upsert`/`remove` on an occurrence with a materialized game ⇒
`OccurrenceAlreadyMaterializedException` → `OccurrenceAlreadyMaterializedError` (probe:
`gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate`, taken **after** the series lock so a
concurrent materializer can't slip between the probe and the write). The only post-materialization
write is `withdrawFromOccurrence` (§4.3) — and departure, which applies the same semantics (§3.6).
Frozen rows keep `resolvedToGameId`; a withdrawal flips the status in place (the frozen list shows
the dropout as NO — the audit trail, PR 9's "frozen-plus-withdrawal" model). **Late-join after
materialization is not possible** in this PR (§8 decision).

### 3.4 Lock order — series row, then occurrence rows; no concurrency test
Every league-module writer of `occurrence_rsvp` for a series takes `GameSeriesRepository.findByIdForUpdate`
(or the ordered `@Lock` list query, §3.6) first: upsert/remove/withdraw, sweep, skip-date hooks
(PR 9 already does), departure cleanup, cap-raise promotion, and materialization. The series lock is
the per-series mutex; the occurrence-row `FOR UPDATE` (`findBySeriesIdAndLocalOccurrenceDateForUpdate`)
is kept on the per-occurrence paths as the documented second level, never taken without the first.
Scope of the claim: core's game deletion writes `resolved_to_game_id = NULL` via `ON DELETE SET NULL`
without the series lock — benign (it touches no status) and outside this module. The plan's
"concurrent YES upserts at cap — exactly one gets YES" and "no deadlock under parallel RSVP load"
criteria follow from serialization on the series row; like PR 9 §3.4 they are argued, not
load-tested — unit tests assert the **order** of repository calls (`InOrder`: series lock before any
RSVP read), and the ITs run serially.

### 3.5 Unlocked auth read → row lock (PR 9 follow-up b)
PR 9 loads the series with `findById` (managed, lock mode READ) for the Cerbos attrs and then
`findByIdForUpdate` on the same id; Hibernate's entity initializer **upgrades the lock mode on the
already-managed instance with a version check**, so a concurrent write between the two reads surfaces
as `ObjectOptimisticLockingFailureException` instead of serializing (confirmed in design review).
Fix: the auth read becomes the scalar projection `findGroupIdById` — nothing is managed before the
`FOR UPDATE` read, which then simply waits. A **second** `findByIdForUpdate` on an entity this
transaction already locked (e.g. the un-skip hook calling `sweepForSeries`) is safe: the mode is not
upgraded, so there is no version check. Applied through `SeriesAccess` (§2.4) to materialization,
skip dates, `updateGameSeries`, and every RSVP write. Unit-tested by asserting `findById` is never
called on those paths.

### 3.6 Departed members (new — plan gap)
`removeGroupMember` / `leaveGroup` call `occurrenceRsvpService.dropRsvpsForDepartedMember(groupId,
userId)` **in the same transaction**, before publishing the membership event:
1. `findByGroupIdAndStatusOrderByIdAsc(groupId, ACTIVE)` with `@Lock(PESSIMISTIC_WRITE)` — one
   statement, locks in id order (Postgres locks rows above the sort), nothing managed beforehand
   (§3.5); two departures in the same group cannot deadlock. ENDED series are out of scope
   (requirements §3.9: archived/ended series' RSVPs are read-only).
2. Delete the user's `StandingRsvp` rows in those series.
3. **Unresolved rows, tombstoned or not, any date** (`findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull`):
   for each live (non-tombstoned) YES, lock the occurrence rows and `promoteUpToCap` after it leaves;
   then **delete** every row. Tombstoned rows must go too — un-skip would otherwise resurrect a
   departed member's YES; past unresolved rows inside the `today − 7d` materialization window carry
   the same risk and older ones are dead anyway.
4. **Resolved rows** whose game is `SCHEDULED` with `startDate` in the future
   (`findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull` + a batch game load): apply **withdrawal
   semantics as the system user** (§4.3 steps 4–5: YES/WAITLIST → NO, `promoteUpToCap`, INDIVIDUAL
   participant/guest removal and promoted-party add, TEAM team-instance removal). Rows on past,
   started or cancelled games are untouched — their record stands.
Rationale: the alternative (filter non-members at promotion time) leaves a departed YES holding a
capped slot for weeks and a frozen WAITLIST row promotable into a game they no longer belong to.
Defensively, `promoteUpToCap` **skips rows whose user is no longer an active member** (one membership
query per promotion attempt; normally zero rows).

### 3.7 Time
"Today"/"now" come from the injected `Clock`; "today" in the group timezone (PR 9 pattern).
**RSVP writes close at the occurrence's start instant**: `upsert`, `remove` and `withdraw` reject with
`OccurrenceAlreadyStartedError` once `now ≥ startInstant` (`occurrenceCalculator.startInstant`, or
`game.startDate` when materialized). A retroactive YES→NO would otherwise fire #14 for a game already
played and promote a waitlister into its participant list; recording who actually played belongs to
the materializer and admins via core. The sweep never creates past rows (its window starts today).

---

## 4. Flows

### 4.1 `upsertOccurrenceRsvp(seriesId, date, answer, guestName)` — `@Transactional`
1. Pure input validation (`guestName` rules, §2.7) — before any lock.
2. `SeriesAccess.lockAsMember(seriesId, RSVP)` → locked series (non-member ⇒
   `GameSeriesNotFoundError`); active-membership re-check (§3.1).
3. `status == ENDED` ⇒ `GameSeriesEndedError`. (No archived-group guard: archive cascades ENDED.)
4. `series.isSkipped(date)` ⇒ `OccurrenceSkippedError`; `!isOccurrence(series, tz, date)` ⇒
   `InvalidOccurrenceDateError` (group loaded once for the timezone); `now ≥ startInstant` ⇒
   `OccurrenceAlreadyStartedError` (§3.7).
5. Materialized probe ⇒ `OccurrenceAlreadyMaterializedError` (§3.3).
6. `findBySeriesIdAndLocalOccurrenceDateForUpdate` → rows; `mine` = caller's row or null.
7. `wasYes = mine != null && mine.status == YES`; set `guestName` (replace); `target =
   effectiveStatus(answer, party)` (§2.5); create or `changeStatus` `mine`; `source = EXPLICIT`.
8. If `wasYes && mine.status != YES` ⇒ `promoteUpToCap`.
9. Return `(mine, wasWaitlisted)`.

### 4.2 `removeOccurrenceRsvp(seriesId, date)` — `@Transactional`
Steps 2–5 as above (ENDED/skipped/invalid-date/started/materialized are all rejected — a skipped
date's rows are tombstoned, not removable). Lock rows; no row ⇒ `rsvp: null`. If YES ⇒ promotion
after it leaves. Then: **if the caller has a `StandingRsvp` covering the date** (`startsFromDate` null
or ≤ date), the row is not deleted but re-derived — `changeStatus(effectiveStatus(defaultStatus,
party 1))`, `source = STANDING_DERIVED`, `guestName = null`, returned as `rsvp` ("reset to my
default"; the sweep would re-create it at midnight anyway, so a non-responder state could not be
honored). Otherwise delete the row ⇒ `rsvp: null` — the member is now a non-responder for #13.

### 4.3 `withdrawFromOccurrence(seriesId, date)` — `@Transactional` (post-materialization dropout)
1. `lockAsMember(seriesId, WITHDRAW_RSVP)`; membership re-check. ENDED is **allowed** (a materialized
   game in an ended series is still a game people may drop out of).
2. Game probe: absent ⇒ `OccurrenceNotMaterializedError` ("use upsertOccurrenceRsvp");
   `game.gameStatus != SCHEDULED` ⇒ `GameNotScheduledError`; `now ≥ game.startDate` ⇒
   `OccurrenceAlreadyStartedError` (core games often stay SCHEDULED after tip-off — a withdrawal ten
   minutes in must not promote and notify anyone).
3. Lock rows; caller's row absent or status ∉ {YES, WAITLIST} ⇒ `OccurrenceRsvpNotFoundError`.
4. `wasYes`; `changeStatus(NO)` (`source = EXPLICIT`; `guestName` kept — audit; the frozen list
   reads "Maya NO, +1 Alice" and the UI shows guests on YES rows only).
5. Participant effects, by `game.participationType` (the branch PR 9 §3.6 took):
   - **INDIVIDUAL:** remove the caller's `IndividualParticipant` (`findByGame_IdAndUserId` →
     `deleteIndividualParticipant(id, principal)` — self-delete while not FINALIZED; missing row ⇒
     no-op) and the guest's (`promotedGuestParticipantId` → `deleteIndividualParticipant` **as the
     system user** — a guest row has no `userId`, so self-delete does not apply; missing/null ⇒
     no-op). Then, if `wasYes`, `promoteUpToCap` with `gameId`; for each promoted party: skip the
     participant add if `findByGame_IdAndUserId` already has them (added through core;
     `individual_participant_game_user_uq` would otherwise roll the withdrawal back), else
     `createIndividualParticipant` **as the system user** and, for a guest,
     `createGuestParticipant(gameId, name, addedByUserId = promotedUserId, systemUser)` (§2.4 — the
     system id is not a `playground_user` row, so the attribution must be explicit), recording
     `promotedGuestParticipantId` on the promoted row. The withdrawing member is not the game owner;
     the authorization that matters (membership, queue position) already happened on `game_series`,
     and `individual_participant.yaml`'s `system` wildcard applies (role verified, §1.5).
   - **TEAM:** `promoteUpToCap` if `wasYes` (no participant writes — teams form game-day from the
     frozen list, which now shows the withdrawal and the promotion); remove the caller from any team
     instance on the game (`getTeamInstancesByGameId` → `getRosterInTeamInstances` → the one
     containing the caller → `removeUserFromTeamInstance(…, principal)` — self-removal is allowed
     while not FINALIZED). Guests placed on a team by the admin stay (no link to the RSVP; the
     admin's roster).
6. Return `(mine, promotedUser-or-null)` — the first promoted party's user, for the response; every
   promotion still publishes its own event.

### 4.4 `upsertStandingRsvp` / `removeStandingRsvp` / `sweepForSeries`
Upsert: `lockAsMember(seriesId, STANDING_RSVP)`; membership re-check; ENDED ⇒ `GameSeriesEndedError`;
load-or-create `StandingRsvp(seriesId, userId)`; if it existed and (`defaultStatus` or
`startsFromDate`) changed ⇒ reconcile (§2.6 diff); save; `applyStanding` for this user only (**not** a
whole-series sweep — other members' derived rows are unaffected by my change).
Remove: `lockAsMember(seriesId, STANDING_RSVP)`; no row ⇒ `removed: false`; else delete the standing
row ⇒ `removed: true`; **on an ACTIVE series only**, also drop my future unresolved derived rows
(delete with promotion where YES) — on ENDED the occurrence rows stay as they are (requirements §3.9).
`sweepForSeries(seriesId)`: §2.6, principal-free, `@Transactional`, lock first, ENDED after the lock.

### 4.5 Skip-date hooks (in `GameSeriesServiceImpl`, after `lockAsAdmin`)
`addGameSeriesSkipDate`: if already skipped ⇒ no-op (unchanged). Else **materialized probe ⇒
`OccurrenceAlreadyMaterializedError`** whose message tells the admin to cancel the game instead
(PR 9 follow-up a — the game exists; skipping its date would tombstone a frozen list and hide a game
from the calendar; cancelling a game has its own audience and notifications and stays a core action;
once cancelled the date shows a cancelled `materializedGame` — the record). Else add the date,
`save`, then `occurrenceRsvpService.tombstoneOccurrence(series, date)` (JPQL bulk update; **no
promotion** — the whole occurrence is gone; no RSVP row is loaded before it). `AddGameSeriesSkipDateResult`
gains the error.
`removeGameSeriesSkipDate`: if not skipped ⇒ no-op. Else remove the date, `save`,
`untombstoneOccurrence(series, date)` (rows return with their prior statuses and `waitlistedAt`),
then lock the occurrence rows and `promoteUpToCap` (the cap may have been raised while the date was
skipped — §4.6's query excludes tombstoned rows, so this is the only path that drains them; if the
cap was lowered, nothing happens — attrition), then `standingRsvpService.sweepForSeries(seriesId)`
for standings that gained the date (design §5.4's "also called on skip-date changes"; re-locking the
already-locked series is safe, §3.5). All RSVP changes happen on the locked series.

### 4.6 Cap raise (in `updateGameSeries`)
`updateGameSeries` now takes the series lock via `lockAsAdmin` after auth (the `expectedVersion`
check stays). When `request.maxParticipants()` is non-null and greater than the current cap, after
the save: for each future unresolved date with WAITLIST rows (§2.2 finder, grouped by date), lock the
occurrence rows and `promoteUpToCap`. Without this hook a waitlist never drains after an admin makes
room — the plan missed it. Lowering the cap does nothing (attrition, §2.5).

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Deliverable |
|---|---|
| **docs** | This spec (post-reviews) + implementation-plan amendments committed. |
| **A** | `PlaygroundResourceAction.{RSVP, WITHDRAW_RSVP, STANDING_RSVP}` + the `game_series.yaml` member-verb rule. Additive. `./gradlew test --rerun`. |
| **B** | V1: `waitlisted_at` + CHECK + reindex, `promoted_guest_participant_id` (§2.1); entity fields + `changeStatus` (public `setStatus` removed); `findGroupIdById` projection + ordered `@Lock` finder; `SeriesAccess` (member/admin) retrofitted into `GameFromSeriesServiceImpl`, `lockForSkipDateChange`, `updateGameSeries` (§3.5) — existing unit tests updated; `GameDefaults.requireMatching` unsupported-sport fix (§2.10) + test; `upcomingOccurrences` `startInstant` from the game (§2.9). |
| **C** | `OccurrenceRsvpRepository` additions (JPQL tombstone/untombstone, batch finders, waitlist/cap-raise finders, delete `updateStandingDerivedFuture`) + repository tests. |
| **D** | Core: `createGuestParticipant` attribution overload + materialization records `promotedGuestParticipantId`. `OccurrenceWaitlist` (`effectiveStatus`, `promoteUpToCap`), `WaitlistPromotedEvent`, `OccurrenceRsvpService` upsert/remove/withdraw (§4.1–4.3), tombstone/untombstone, departure cleanup (§3.6) wired into `GroupMembershipServiceImpl`. `OccurrenceWaitlistTest`, `OccurrenceRsvpServiceImplTest`. |
| **E** | `StandingRsvpService` (§2.6, §4.4) + skip-date hooks (§4.5) + cap-raise hook (§4.6). `StandingRsvpServiceImplTest`, `GameSeriesServiceImplTest` additions. |
| **F** | `rsvp.graphqls` + controllers + converters + DTOs + error DTOs + batch resolvers (§2.7–2.8) + `Game.sourceOccurrence` rewrite (delete `occurrenceOf`) + union registration. GraphQL controller tests. |
| **G** | `OccurrenceRsvpIntegrationTest` (+ PR 9's deferred ITs) + finalize this doc + PR description draft. |

Verification gate per commit (non-negotiable): `./gradlew spotlessApply && ./gradlew test` (`--rerun`
after any policy edit); no `*` imports; `@Autowired` constructors; Edit/Write tools only.

---

## 6. Testing

- **Unit (`OccurrenceWaitlistTest`):** `effectiveStatus` — under cap YES; at cap WAITLIST; party of
  two with one slot left waitlists; guest added to a held YES at cap waitlists the party; null cap
  never waitlists; repeated YES while waitlisted keeps `waitlistedAt`. `promoteUpToCap` — oldest by
  `(waitlistedAt, id)` not `createdAt` (the queue-jump regression); party of two at the head skipped
  when one slot frees, next single promoted; promotes while under cap only (cap lowered 3→2 with 3
  YES: a dropout promotes nobody; a second dropout promotes); keeps `source`; skips departed users;
  one event per promoted party with the given `gameId`.
- **Unit (`OccurrenceRsvpServiceImplTest`):** input validation before any lock (blank / over-long
  guest, guest without YES); auth-first (non-member ⇒ NotFound before any lock; `findById` never
  called; `InOrder`: series lock → membership re-check → `…ForUpdate`); ENDED / skipped /
  invalid-date / **started** / materialized rejections; YES→NO promotes; YES→YES no promotion;
  WAITLIST→NO no promotion; STANDING_DERIVED → EXPLICIT flip; guest replaced/dropped on re-upsert;
  remove: absent ⇒ null, YES ⇒ promotion, **standing-covered ⇒ re-derived STANDING_DERIVED row
  returned**, uncovered ⇒ deleted; withdraw: not materialized / not SCHEDULED / **started** / no row /
  NO row rejections; YES ⇒ NO + promotion with `gameId`; INDIVIDUAL ⇒ caller's participant deleted as
  caller, guest participant deleted as system, promoted party added as system with explicit guest
  attribution, **already-participant promoted user skipped**, missing caller participant no-op; TEAM
  ⇒ no participant writes, caller removed from their team instance; WAITLIST ⇒ NO without promotion;
  tombstone/untombstone delegate to the JPQL updates with no prior RSVP read; departure cleanup:
  ordered lock query (no `findById`), standing deleted, **tombstoned and past unresolved rows deleted
  too**, live YES promoted before deletion, resolved rows on SCHEDULED future games withdrawn as
  system, rows on started/cancelled games untouched.
- **Unit (`StandingRsvpServiceImplTest`):** window `[today, today+14]` in group tz; skip dates and
  materialized dates excluded; `startsFromDate` (null = immediate; future start creates nothing before
  it); existing EXPLICIT and STANDING_DERIVED rows untouched (design §15.5 "sweep respects EXPLICIT");
  standing YES at cap ⇒ WAITLIST row; **reconcile: `startsFromDate`-only edit keeps a held YES and a
  queue position; re-save is a no-op; YES→NO transitions in place with promotion; NO→YES goes through
  the cap; rows before the new start deleted with promotion; EXPLICIT/past/resolved kept**; remove on
  ACTIVE drops derived rows with promotion, **on ENDED deletes only the standing row**; sweep locks
  before the ENDED check; per-user apply on upsert; standings processed in id order; window rows
  preloaded once.
- **Unit (`GameSeriesServiceImplTest` additions):** add-skip-date on materialized ⇒ error before any
  array change; add ⇒ `save` then tombstone, no promotion; remove ⇒ untombstone → `promoteUpToCap` →
  sweep; cap raise ⇒ lock taken, `promoteUpToCap` per waitlisted date; cap lower ⇒ nothing; member
  non-admin on skip-date/update still gets `InsufficientGroupRoleException` after the `SeriesAccess`
  retrofit; `upcomingOccurrences` reports `game.startDate` for a materialized date. `GameDefaultsTest`:
  SOFTBALL ⇒ `GameDefaultsRequiredException` with `supportedSports`. `GameFromSeriesServiceImplTest`:
  `promotedGuestParticipantId` recorded.
- **Repository (`OccurrenceRsvpRepositoryTest`):** waitlist finder order by `(waitlisted_at, id)`
  regardless of `created_at` (design §15.5 FIFO, right column); CHECK rejects WAITLIST without
  `waitlisted_at` and vice versa; tombstone touches only live rows of `(series, date)` and bumps
  `updated_at`; untombstone restores only tombstoned ones; batch pair finders (with and without
  tombstone filter); ordered `@Lock` series finder returns ascending ids; `ON DELETE SET NULL` on
  `promoted_guest_participant_id`.
- **GraphQL controller:** every union branch per mutation (incl. the new `AddGameSeriesSkipDateResult`
  branch); `wasWaitlisted` on first and repeated tap; `rsvps` ordering and frozen rows; `myRsvp` null
  when absent and for anonymous; `myStandingRsvp`; `OccurrenceRsvp.series` / `StandingRsvp.series`;
  `Game.sourceOccurrence.startInstant == game.startDate` after a `dtstart` edit (§2.9 regression).
- **Integration (`OccurrenceRsvpIntegrationTest`, GraphQL-only, real Cerbos):**
  1. **Maya's Friday series** (tennis SINGLES = INDIVIDUAL, cap 3): A YES, B YES + "Alice", C YES ⇒ C
     `WAITLIST` + `wasWaitlisted` (party of two filled the cap); D YES ⇒ WAITLIST behind C; A → NO ⇒
     C reads `myRsvp.status == YES`, D still waitlisted (FIFO with two waitlisters, design §15.5);
     materialize ⇒ game has 2 user participants + 1 `GuestParticipant` (PR 9's deferred acceptance
     criterion); `sourceOccurrence.rsvps` shows the frozen list; post-materialization
     `upsertOccurrenceRsvp` ⇒ `OccurrenceAlreadyMaterializedError`; B withdraws ⇒ B's and Alice's
     participants are gone, B reads NO, D is promoted **with D's guest** (the FK regression) and both
     are participants.
  2. **Basketball (TEAM) series:** YES RSVPs → materialize ⇒ zero participants, `rsvps` frozen; admin
     rosters a member on a team; that member withdraws ⇒ status NO, off the team, promotion visible in
     `rsvps`.
  3. **Standing RSVP:** `upsertStandingRsvp(YES)` ⇒ `upcomingOccurrences(today, +14d)` each show
     `myRsvp { status: YES, source: STANDING_DERIVED }`; an explicit NO on one date survives a standing
     change to MAYBE while the other dates flip; a `startsFromDate`-only change keeps a held YES;
     `removeOccurrenceRsvp` on a covered date returns the re-derived row; `removeStandingRsvp` clears
     the derived rows and leaves the explicit one.
  4. **Skip date:** RSVPs exist → `addGameSeriesSkipDate` ⇒ `rsvps` empty, `myRsvp` null; cap raised
     meanwhile; `removeGameSeriesSkipDate` ⇒ rows return and the waitlisted one is promoted;
     skip-dating a materialized occurrence ⇒ `OccurrenceAlreadyMaterializedError`.
  5. **Non-member and departure:** every RSVP mutation ⇒ `GameSeriesNotFoundError`;
     `removeGroupMember` on a YES member with a tombstoned future YES on another date ⇒ waitlisted
     member promoted, departed member's rows gone, un-skip does **not** bring the departed YES back;
     departure of a YES participant on a SCHEDULED future game ⇒ withdrawn, waitlister promoted into
     the game.
  6. **Cap:** two waitlisted, cap 1 → 3 ⇒ both read YES; cap 3 → 2 with 3 YES, one drops ⇒ no
     promotion; a second drops ⇒ promotion.
  7. **Started occurrence** (series anchored in the past so today's occurrence has started): upsert /
     remove / withdraw ⇒ `OccurrenceAlreadyStartedError`.

---

## 7. Deferred / out of scope

- Nightly `StandingRsvpMaterializationJob` (PR 12 — `sweepForSeries`, one transaction per series).
  **Until PR 12 lands, the 14-day standing window does not roll forward** — derived rows exist only
  for dates within 14 days of the last upsert / un-skip (state in the PR description).
- #13 reminder job (PR 12 — audience = YES + non-responders, where a non-responder is an active member
  with no live row; standing RSVPs cover the window, remove reverts to the standing default).
- #14 `RSVP_WAITLIST_PROMOTED` fan-out (PR 11 consumes `WaitlistPromotedEvent`; triggers: YES→other,
  remove, withdraw, standing change, departure, cap raise, un-skip. **Until PR 11, a promoted member
  learns only via `myRsvp.status`** — state in the PR description).
- `OccurrenceRsvpChangedEvent` / `StandingRsvpChangedEvent` — dropped (no consumer; re-add with one).
- RSVP on behalf of another member (admin) — not in requirements; the policy comment marks where the
  self-only condition would go.
- **Post-materialization late-join** — §8 #3.
- Guests placed on a TEAM-game team by the admin are not removed on withdrawal (no link to the RSVP).
- Demotion when a cap is lowered — deliberately none (attrition).
- `updateGameSeries` cannot clear `maxParticipants` (partial-update `null` = unchanged) — pre-existing
  PR 9 limitation.
- League PRIVATE-game read gap (PR 9 §7) — unchanged.

### 7.1 Requirement amendments this spec implies (record in requirements.md with the docs commit)
- §4.10: `actualStatus` dropped (it is `rsvp.status`); `withdrawFromOccurrence` added — YES or
  WAITLIST rows only, game SCHEDULED and before its start; allowed on ENDED series (amends §3.9's
  read-only wording for materialized games); `removeOccurrenceRsvp` reverts to the standing default
  when one covers the date.
- §3.14: waitlist FIFO keys on the time the member entered the waitlist (re-entry to the back; a
  repeated YES keeps the position); **a guest counts as a slot, parties are all-or-nothing** (pending
  §8 #1); no demotion when the cap is lowered (attrition); raising the cap promotes; `STANDING_DERIVED`
  rows are also created by `upsertStandingRsvp`'s immediate apply and by un-skip; skip-dating a
  materialized occurrence errors; un-skip restores tombstoned rows with their prior status and queue
  position and then drains the waitlist up to the cap; **RSVP writes are rejected after the occurrence
  start**; post-materialization: read-only except withdrawal (PR 9 decision, now written down).
- §3.15: a standing change reconciles in place (explicit answers always win; only rows whose derived
  answer changes move); `removeStandingRsvp` on an ENDED series leaves occurrence rows alone.
- §3.10 (GroupMembership): departure drops the member's standing RSVP and all unresolved RSVPs with
  promotion, and withdraws them from future SCHEDULED materialized games.
- §5 / design §8.4: no `occurrence_rsvp` / `standing_rsvp` Cerbos kinds — member verbs on `game_series`
  (pending §8 #2).
- §8 #13: a non-responder is an active member with no live RSVP row for the occurrence.

## 8. Decisions (user-approved; nothing open)

1. **Guests count toward `maxParticipants`; parties are all-or-nothing (§2.5).** PM blocker, adopted.
   The alternative (guests don't count, like PR 9's `maxTeamSize`) means a cap of 10 can put 20
   people on the court.
2. **RSVP verbs on `game_series.yaml` instead of two new policies (§2.3).** Design-review
   simplification, approved. Deviates from the plan and design §8.4's 16-kind inventory; the
   mechanism (`league_roles` via `LeaguePermissionContext`) is identical, only the file count changes.
3. **Post-materialization late-join — deferred.** Any member may materialize up to 7 days early;
   from then on nobody new can say YES or join the waitlist. Rationale for deferring: PR 9's PM
   review chose the frozen list with withdrawal as the one carve-out (withdrawal has a correctness
   cost — reminder audience, waitlist — late-join only a convenience cost); the window is bounded
   and "materialize late" is a group norm; it is a mutation + union + cap evaluation against both
   frozen rows and core-added participants + system-user participant add + ITs. A follow-up
   `joinMaterializedOccurrence` can reuse this PR's withdrawal machinery.

Settled by the reviews and adopted without further input: `waitlisted_at` column; departure cleanup
in the membership transaction (extended to materialized SCHEDULED games); cap-raise promotion in
scope; system principal for the post-withdrawal swap (with explicit guest attribution); skip-dating a
materialized occurrence is an error; writes rejected after the occurrence start; `guestName` only with
YES; `promoted_guest_participant_id` so withdrawal removes the party; TEAM withdrawal removes the
caller from their team; `rsvps` has no `status` argument; `actualStatus` dropped;
`OccurrenceRsvpChangedEvent`/`StandingRsvpChangedEvent` dropped; `updateGameSeries` gains the
pessimistic lock; PR 9 follow-ups (§2.9, §2.10, §3.5, §4.5) in scope.

---

## 9. Implementation notes — deviations from the spec

1. **Membership re-check lives in `SeriesAccess.lockAsActiveMember`** (§3.1 put it in the RSVP
   services). Both RSVP services use it; materialization keeps the plain `lockAsMember` (Cerbos
   already excludes departed members and there is no cleanup race to close there).
2. **`occurrenceOf` deleted outright** (§2.9): `GameContextGroupContributor` builds the occurrence
   DTO from the game (`startInstant = game.startDate`), and `upcomingOccurrences` does the same for
   materialized dates. No batch replacement was needed.
3. **`GameDefaultsRequiredException.unsupportedSport(...)`** factory carries the "no game defaults
   support" message; the existing constructor keeps the "omitted" message (§2.10).
4. **Promotion primitive signature:** `OccurrenceWaitlist.promoteUpToCap(series, date, lockedRows,
   gameId, now)` returns the promoted rows; the cap-raise hook is
   `OccurrenceRsvpService.promoteUpToCapForFutureOccurrences(series)` (one lock + promote per
   future waitlisted date). Departed members are skipped with one membership lookup per
   promotion attempt.
5. **Departure cleanup** (§3.6) deletes tombstoned/past unresolved rows **without** locking their
   occurrence rows (nothing to promote); only live YES rows take the occurrence lock. Frozen rows
   on SCHEDULED, not-yet-started games go through the same `withdraw` routine as a user withdrawal,
   with the system user as the actor for every participant write.
6. **`WithdrawalResult` carries `promotedUserId`**, resolved to `promotedUser` by a `@BatchMapping`
   on `WithdrawFromOccurrenceResponse`.
7. **`rsvps` display order** is computed in memory: `waitlistedAt` nulls first (answered rows),
   then `updatedAt`, then id — the repository finder has no `OrderBy`.
8. **`promotedGuestParticipantId` persists via dirty checking** before `markResolvedToGame`'s native
   update (Hibernate auto-flushes before native SQL); the withdrawal integration scenario proves it
   (Alice is removed with Bob).
9. **Integration fixtures anchor today's occurrence two hours ahead** (`now + 2h` in New York, with
   the date taken from that instant) so the start-instant cutoff never bites a test that runs late
   in the day; the "started" scenario anchors one hour back.
10. **`GameNotScheduledError.status` reuses core's `GameStatus` enum** in the schema.
11. **Gradle caveat** (PR 9 §9.9) still applies: `cerbos/policies` is not a test input — step A was
    verified with `./gradlew test --rerun`.

**Final code review (post-implementation) — corrections folded in:**

12. **A held YES is never demoted on a re-tap** (§2.5 gap): `effectiveYes` excludes the caller's own
    slot, so under a lowered cap a YES member re-tapping YES would have been waitlisted. The cap is
    re-evaluated only when the party grows (a guest is added); a same-or-smaller party keeps YES.
13. **Promotion runs after every upsert/remove**, not only when a YES leaves: dropping a guest frees
    a slot too. `promoteUpToCap` is a no-op without room.
14. **Standing changes also delete the member's tombstoned derived rows** (§2.6 spec gap): un-skip
    would otherwise restore an answer the old standing gave, and the sweep would then skip the date
    because a row exists. They are re-derived from the current standing on un-skip.
15. **Promotions skip started occurrences** (§3.7 consistency): un-skip, cap raise and departure
    only drain waitlists for occurrences whose start instant is still ahead.
16. **Bulk updates leave `updated_at` alone** (tombstone, untombstone, and PR 9's
    `markResolvedToGame`): it tracks when a member's answer last changed, which orders `rsvps`.
17. **Materialization sets `resolvedToGameId` on the promoted rows** so the managed entities agree
    with the native bulk update if anything dirties them later in the transaction.
18. **Departure batch-loads the frozen rows' games** (`findAllById`).
19. **Integration fixture window:** the standing scenario derives expectations from the sweep's own
    "today" (two occurrences when the fixture anchor has crossed midnight, three otherwise), so the
    test holds in the 22:00–24:00 New York window.
