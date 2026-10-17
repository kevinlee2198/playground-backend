# PR 12 — Quartz jobs: 5 jobs + #12 / #13 notifications

**Branch:** `0102-leagues/pr-12-quartz-jobs` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 12
**Requirements ref:** §3.5 (Season), §3.14–3.16 (RSVP, Invitation), §8 #12 / #13, design §10
**Depends on:** PR 11 (merged as #145).
**Status:** **Implementation complete** — steps A–H committed. PR description draft:
`pr-12-pr-description.md`. See §9 for deviations.

> **Plan review incorporated.** Every §PR-12 claim was verified against `main`:
> **(1)** `game_reminder_sent` / `game_series_upcoming_sent` exist in V1 with no entity, repository or
> reader. Both are reshaped (§2.4): occurrence-keyed claims for group series, game-keyed for league games.
> **(2)** `SeasonServiceImpl.setSeasonStatus` requires a principal; a principal-free
> `autoCompleteSeason` is added (precedent: PR 11's principal-free chat-sync methods) (§2.2).
> **(3)** `StandingRsvpService.sweepForSeries(id)` and `SeriesOccurrenceCalculator` exist, principal-free,
> as PR 9 / PR 10 promised. Reused as-is.
> **(4)** #12 / #13 were deferred from PR 11 and land here. #13 splits into a group and a league
> template (PR 11's #5 / #6 precedent) — **20 league templates total** (§2.5).
> **(5)** Existing jobs live in their module's `job` package (`core.job`, `resource.job` with
> `@NamedInterface`) and register centrally in `configuration/QuartzConfiguration`. The plan's
> `league/job/LeagueQuartzConfig` is dropped for that convention.
> **(6)** Integration tests run the real scheduler on the JDBC store; a 15-minute job firing mid-test
> could add notifications. Scheduler auto-start is disabled in tests (§6).
> **(7)** Design §10.1's daily 01:00 UTC season run completes a UTC−8 league's season ~a day late; it runs
> hourly (§2.2).
> **(8)** `season.graphqls` calls `COMPLETED` "terminal"; neither code nor requirements §3.5 enforce that.
> Docs corrected; reopening past `endDate` is rejected (user decision §8).

> **PM review incorporated** (2 blockers, 6 should-fixes, 5 nits). Material outcomes:
> **(B1)** #12 audience narrowed — members minus live NO before materialization, attendees after (user
> decision). **(B2)** Materialized games are reminded **from their own game row**, independent of series
> status (`endGameSeries` does not cancel materialized games) and of how far the game moved from its source
> date (§2.4). **(S3)** Post-materialization audience = YES rows ∪ the game's roster (direct adds count).
> **(S4)** MAYBE included in #13 before materialization (user decision). **(S5)** Notifications link to the
> **live** `GameSeriesOccurrence` instead of a `startInstant` snapshot — a later time edit or skip shows
> correctly. **(S6)** No "occurrence cancelled" notice; the live link is the v1 mitigation (user decision).
> **(S7)** #13 extended to league games, audience = both rosters (user decision). **(S8)** `Invitation`
> reports `EXPIRED` on read once past `expiresAt` (new rule — see design review S3); the sweep is
> housekeeping.
> **(N9)** Season docs corrected: `COMPLETED` is a label (drives `currentSeason` / filters), not a lock;
> leftover SCHEDULED games keep working. Verified correct by the reviewer: rolling windows + catch-up,
> atomic claim-with-outbox, #12 suppression inside 2 h, WAITLIST excluded, standing-sweep timing (rows
> exist ≥13 days ahead, so #12 / #13 audiences see standing answers), `lastEventAt = expiresAt`, scope cuts.

> **Design review incorporated** (0 blockers, 10 should-fixes, 8 nits). Material outcomes: **(S1)** no
> `Clock` bean exists and Quartz builds job instances itself, so integration tests drive the **services**
> with a chosen `now`; jobs get unit tests with a fixed clock (§6). **(S2)** `NotificationRecipients` move
> spelled out (class + used methods public, test moves) (§5 B). **(S3–S5)** `InviteLink` does **not**
> synthesize `EXPIRED` on read — the read-time rule is new, uses `Instant.now()` like
> `InvitationServiceImpl.isExpired`; no league invitation query filters by status, so the sweep is pure
> housekeeping; Cerbos already gates on `isExpired` (§2.3). **(S6)** reschedule flow corrected — a claimed
> #13 is not re-sent (§4). **(S7)** tokens are ISO strings (§2.4). **(S8)** **unit = one occurrence / one
> game**: the job asks for due units (read-only), then each unit re-reads and re-checks inside its own
> transaction — a bad date can't roll back its siblings' claims (§2.4). **(S9)** per-league timezone parse
> guarded; `SeasonServiceImpl` gains a `Clock`; guard sits after auth + no-op, `COMPLETED → ACTIVE` only
> (§2.2). **(S10)** `overwrite-existing-jobs` is false — cron edits need it or a rename (§7). Nits: standing
> sweep moved to 02:20 (02:00 is `staleCleanupJob`); finder bounds `GreaterThan` / `LessThanEqual`;
> WAITLIST receiving #12 is deliberate; archived groups' materialized games are still reminded (games
> outlive the archive); per-tick N+1 noted. Claim entities kept over a `JdbcClient` component — no JDBC
> precedent in the codebase; `InviteLinkRedemption` is the composite-id precedent.

---

## 1. What already exists (DO NOT recreate)

- **Quartz:** `spring.quartz.job-store-type=jdbc`, non-clustered, qrtz tables in V1.
  `configuration/QuartzConfiguration` registers `staleCleanupJob` (cron) + `orphanLivestreamCleanupJob`
  (60 s) as `@Bean JobDetail` (`storeDurably`) + `@Bean Trigger`. Jobs implement `org.quartz.Job`,
  `@Autowired` constructor injection.
- **Season:** `SeasonRepository.findByStatusAndEndDateBefore` (unused PR 1 seed); `Season @Version`;
  `SeasonStatusChangedEvent(…, changedById)`; PR 11 #7 fan-out → all league members minus a non-null
  actor. `League.timezone NOT NULL`. `SeasonNotMutableException` is never thrown.
- **Invitation:** statuses `SENT, ACCEPTED, DECLINED, REVOKED, EXPIRED`;
  `findByStatusAndExpiresAtBefore` (unused PR 1 seed); partial index
  `invitation_expiry_sweep_idx … WHERE status = 'SENT'`. Writes already reject a past-`expiresAt` row
  (`requireSentAndUnexpired`); `resolveInvite` returns empty for one. Reads
  (`InvitationToInvitationGraphQLDto`) expose the raw status.
- **Series / RSVP:** `GameSeriesRepository.findByStatus`; `StandingRsvpService.sweepForSeries`
  (transactional, series lock, no-op on ENDED, 14-day window); `SeriesOccurrenceCalculator`;
  `GameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn`; RSVP batch finder
  `findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull`; `GroupMembershipRepository
  .findByGroupIdAndDepartedAtIsNull`; `SeriesDate(seriesId, date)` DTO; `GameSeriesOccurrence` record +
  `GameSeriesServiceImpl.toOccurrence` (PR 10 §2.9: game exists ⇒ `startInstant = game.startDate`).
  `endGameSeries` leaves materialized games SCHEDULED.
- **Recipients:** `NotificationRecipients.gameRosters(gameId)` (team-instance members ∪ individual
  participants) — PR 11.
- **Clock pattern:** `@Autowired` constructor passes `Clock.systemUTC()` to a package-private one.
- **Notifications:** `NotificationPublisher.publish(List)` records `CreateNotificationApplicationEvent` in
  `event_publication` in the caller's transaction; after-commit listener persists + pushes. #14
  `RsvpWaitlistPromotedNotification` (`series`, `occurrenceDate`, `game`) is the shape precedent;
  `LeagueNotificationController` has series / game batch helpers.

---

## 2. What PR 12 adds

### 2.1 Jobs (`league/job/`, `@NamedInterface("job")`)

Thin: read `now` from an injected `Clock`, load candidate ids via services, call one service method per
unit in `try/catch` (log + continue), log counts. `@DisallowConcurrentExecution` on each. Registered in
`configuration/QuartzConfiguration`; crons `.inTimeZone(UTC)`, minutes staggered.

| Job | Trigger | Units |
|---|---|---|
| `SeasonAutoTransitionJob` | `0 5 * * * ?` hourly | `SeasonService.findSeasonIdsDueForCompletion(now)` → `autoCompleteSeason(id, now)` |
| `InvitationExpirySweepJob` | `0 10 * * * ?` hourly | `InvitationService.expireOverdueInvitations(now)` (one bulk call) |
| `StandingRsvpMaterializationJob` | `0 20 2 * * ?` daily | `GameSeriesService.findActiveSeriesIds()` → `StandingRsvpService.sweepForSeries(id)` |
| `GameSeriesUpcomingNotificationJob` (#12) | `0 15 * * * ?` hourly | `OccurrenceNotificationService.findDueUpcoming(now)` → `sendUpcoming(unit, now)` |
| `PreGameReminderJob` (#13) | `0 0/15 * * * ?` | `OccurrenceNotificationService.findDueReminders(now)` → `sendReminder(unit, now)`; `LeagueGameReminderService.findDueGameIds(now)` → `remind(gameId, now)` |

The jobs never publish themselves — publishing outside a transaction silently drops the event.

### 2.2 Season auto-transition + reopen guard (`competition/`)

- `findSeasonIdsDueForCompletion(Instant now): List<Long>` — candidates
  `findByStatusAndEndDateBefore(ACTIVE, utcDate(now).plusDays(1))` (UTC+14 is furthest ahead, so a due
  season has `endDate ≤ utcToday`), filtered by `endDate.isBefore(LocalDate.ofInstant(now, leagueZone))`.
  One league load per distinct league; a timezone that fails `ZoneId.of` is logged and its seasons
  skipped (never blocks the rest).
- `autoCompleteSeason(Long seasonId, Instant now)` — `@Transactional`, principal-free; re-checks
  `ACTIVE` + due; sets `COMPLETED`; publishes `SeasonStatusChangedEvent(…, changedById = null)` → #7 to
  all league members (admins included). Optimistic-lock failure → job logs, next hour retries.
- **Reopen guard:** `setSeasonStatus(ACTIVE)` with `endDate` before today in league timezone →
  `SeasonEndDatePassedException` → `SeasonEndDatePassedError { message, seasonId, endDate: Date! }` in
  `SetSeasonStatusResult` (union resolver already wired; schema entry + catch in `SeasonController`);
  message: "Extend the season's end date before reopening it." Placed after `assertLeagueAllowed` and the
  `previous == newStatus` no-op; applies to `COMPLETED → ACTIVE` only. "Today" comes from a new `Clock`
  (`SeasonServiceImpl` gains the standard two-constructor `Clock` pattern; `SeasonServiceImplTest`
  updated).
- **Docs (`season.graphqls`):** `COMPLETED` is a label that drives `currentSeason` and filters — games
  still schedule, play and confirm (results late-confirmed after completion still count). Reopenable while
  `endDate` is null or not yet passed; auto-set hourly after end-of-day on `endDate` in league timezone.
  `UpdateSeasonResult`'s "terminal" wording corrected; the dead `SeasonNotMutableError` is left as is
  (§7).

### 2.3 Invitation expiry (`shared/`)

- **Read-time truth (new rule):** `InvitationToInvitationGraphQLDto` maps `SENT` + `expiresAt <
  Instant.now()` → `EXPIRED` (same clock source as `InvitationServiceImpl.isExpired`; the converter stays
  no-arg). `resolveInvite` unchanged (already empty). Cerbos already denies on `isExpired`, so stored
  `SENT` + displayed `EXPIRED` never disagree on what's allowed.
- **Sweep:** `InvitationService.expireOverdueInvitations(Instant now): int` — `@Transactional`, one
  `@Modifying` JPQL update: `status = EXPIRED, lastEventAt = expiresAt, lastModifiedDate = :now where
  status = SENT and expiresAt < :now`. No event (no consumer). Unused `findByStatusAndExpiresAtBefore`
  removed. Pure housekeeping — persists what reads already show (no league invitation query filters by
  status today).

### 2.4 Occurrence + game reminders

**Tables (V1; replace `game_reminder_sent` + `game_series_upcoming_sent`):**
```sql
-- Group series: keyed by occurrence, so a send before materialization is not repeated after it.
CREATE TABLE game_series_occurrence_notification_sent (
    series_id             BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    local_occurrence_date DATE NOT NULL,
    template              TEXT NOT NULL,
    sent_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (series_id, local_occurrence_date, template),
    CONSTRAINT game_series_occurrence_notification_sent_template_chk
        CHECK (template IN ('GAME_SERIES_OCCURRENCE_UPCOMING', 'GAME_SERIES_OCCURRENCE_REMINDER'))
);
-- League games: one pre-game reminder per game.
CREATE TABLE game_reminder_sent (
    game_id BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
```
Entities without auditing base (`InviteLinkRedemption` precedent). Each repository has
`claim(...) : int` — native `INSERT … ON CONFLICT DO NOTHING`.

**Sources** (windows: #13 `(now, now + 2h]`, #12 `(now + 2h, now + 24h]`; lower bound exclusive):
- **(U) Unmaterialized occurrences** — per ACTIVE series: rule dates over
  `[localDate(now) − 1, localDate(now + lead) + 1]` in group timezone, minus `skipDates`, minus dates that
  have **any** materialized game (those belong to (M), or to nobody when not SCHEDULED); keep rule
  `startInstant` ∈ window.
- **(M) Materialized series games** — `GameRepository` derived finder: `sourceSeriesId IS NOT NULL`,
  `gameStatus = SCHEDULED`, `startDate` ∈ window. Series status and date drift are irrelevant. Claim key is
  `(sourceSeriesId, sourceOccurrenceDate, template)` — shared with (U), so materializing after a send
  never resends.
- **(L) League games** (#13 only) — `leagueId IS NOT NULL`, `SCHEDULED`, `startDate` ∈ `(now, now + 2h]`;
  claim `game_reminder_sent`.

**Unit = one occurrence (U), one game (M) or one league game (L).** Finding due units is a read-only
pass (U: `SeriesDate`s; M / L: game ids; finders use `GreaterThan` / `LessThanEqual` on `startDate`,
covered by `game_status_start_date_idx`). Each unit then runs in its own transaction and **re-reads and
re-checks** (series ACTIVE + not skipped + no game for U; game `SCHEDULED` + start in window for M / L)
before `claim`; `claim` → 0 ⇒ skip; else resolve recipients, publish. Claim and the `event_publication`
row commit atomically. An empty audience still claims. A failing unit rolls back only itself and retries
next tick. Cost: per tick, one occurrence expansion + group/game load per ACTIVE series (N+1, fine at
current scale).

**Recipients** (system actor — nobody excluded as actor):
| | (U) unmaterialized | (M) materialized | (L) league |
|---|---|---|---|
| **#12** | active members − live `NO` rows | `YES` rows ∪ `gameRosters` | — |
| **#13** | live `YES`/`MAYBE` rows ∪ active members with no live row | `YES` rows ∪ `gameRosters` | `gameRosters` |

WAITLIST never receives #13 (implies a spot) but does receive #12 (deliberate — they may still get in).
RSVP-derived sets are intersected with active membership (departure already deletes rows;
belt-and-braces). Roster users are included as-is (direct adds attend). Materialized games of an archived
group are still reminded — archiving ends series, not games.

**Services:**
- `casual/service/OccurrenceNotificationService` — `findDueUpcoming(now)` / `findDueReminders(now):
  List<OccurrenceNotificationUnit>` (sealed: `Unmaterialized(SeriesDate)` | `Materialized(gameId)`),
  `sendUpcoming(unit, now)`, `sendReminder(unit, now)`.
- `competition/service/LeagueGameReminderService` — `findDueGameIds(now)`, `remind(gameId, now)`.
- `GameSeriesService.findActiveSeriesIds()` — principal-free.
- Recipients: `NotificationRecipients` (package-private, `league.listener`) moves to
  `league/shared/service`; class, constructor and the methods the new services use become public;
  `NotificationRecipientsTest` moves with it; listener + listener test imports updated.

**Tokens** (persisted contract — `Long` ids and ISO strings only, never `LocalDate` / `Instant`
objects): group templates `seriesId`, `occurrenceDate` (`LocalDate.toString()`), `gameId?`; league
`gameId`.

### 2.5 Notification surface

- `NotificationTemplate`: `GAME_SERIES_OCCURRENCE_UPCOMING` (#12), `GAME_SERIES_OCCURRENCE_REMINDER`
  (#13 group), `GAME_REMINDER` (#13 league).
- `notification.graphqls`:
  ```graphql
  """#12 — A game in one of your group's series starts within a day."""
  type GameSeriesOccurrenceUpcomingNotification implements Notification & Node {
    id: ID!  isRead: Boolean!  createdDate: DateTime!
    series: GameSeries        # member-only; null for non-members (§9.1 item 10)
    occurrenceDate: Date!
    """
    Live occurrence: current start time, skip state, materialized game, your RSVP. Null when the date is
    no longer an occurrence of the series' rule and was never materialized.
    """
    occurrence: GameSeriesOccurrence
    game: Game                # when materialized at send time (§9.1 item 11)
  }
  """#13 (group) — An occurrence you're going to, might go to, or haven't answered starts within two hours."""
  type GameSeriesOccurrenceReminderNotification implements Notification & Node { …same fields… }
  """#13 (league) — A league game you play in starts within two hours."""
  type GameReminderNotification implements Notification & Node {
    id: ID!  isRead: Boolean!  createdDate: DateTime!
    """The game. Null if deleted or no longer visible to you."""
    game: Game
  }
  ```
  `GameSeriesOccurrence` already exposes `myRsvp` / `rsvps` (PR 10) — the client gets "RSVP now" for free.
- `occurrence` resolution: new `GameSeriesService.findOccurrences(Collection<SeriesDate>, principal):
  Map<SeriesDate, GameSeriesOccurrence>` — readable series only (existing `findReadableByIds`), one
  group-timezone load per group, one materialized-game batch per series, reuses `toOccurrence`; absent key
  when the date is neither a rule occurrence nor materialized. `@BatchMapping` in
  `LeagueNotificationController` (`HashMap` loop — nulls); `materializedGame` goes through
  `gameGraphQLDtoFactory.createMap` as `GameSeriesController` does. `rsvps` / `myRsvp` batch on
  `(seriesId, date)` and work unchanged.
- DTOs, converter cases, `GraphQLConfig` type-resolver cases; `series` / `game` batch mappings reuse the
  #14 helpers.

### 2.6 Module wiring

- `league/job/package-info.java` — `@NamedInterface("job")`; `configuration` imports the job classes.

---

## 3. Critical correctness rules

1. **Idempotent under re-run**: season (status re-check), invitation (status predicate), sweep (missing
   rows only), reminders (claim PK).
2. **One transaction per unit**; a failing unit never blocks the rest.
3. **Claim + publish atomic** (same transaction; Modulith outbox).
4. **One claim key per occurrence across its lifetime** — (U) and (M) share
   `(series_id, local_occurrence_date, template)`.
5. **No principal in jobs**; services expose explicit principal-free methods for the system path only.
6. **Rolling windows** — a missed tick catches up; nothing is sent for a started occurrence/game, and #12
   is not sent inside 2 h.
7. **Never notify for**: skipped dates, unmaterialized dates of ENDED series, non-SCHEDULED games.

---

## 4. Flows

- **Weekly Tue 19:00, 8 members (3 YES, 1 NO, 1 MAYBE, 3 silent), never materialized:** Mon ~19:15 → #12
  to 7 (all but NO). Tue 17:00–17:15 → #13 to YES + MAYBE + silent = 7.
- **Same, materialized Mon morning with 3 YES + 1 admin-added player:** #12 Mon ~19:15 → those 4. #13 → 4.
- **#12 sent, then materialized:** no second #12 (shared claim key).
- **Series ended last week, its materialized game still SCHEDULED Tue:** #13 to the attendees via (M).
- **Materialized game rained out → moved 6 days later (before its #13 was claimed):** #13 fires ~2 h
  before the new start (M); #12 already claimed for that occurrence — not resent. Had #13 already been
  claimed, it is not resent either (§7).
- **Date skipped after #12:** no notice; the old #12's `occurrence.isSkipped` reads `true`.
- **League game Sat 10:00:** Sat ~08:00 → `GameReminderNotification` to both rosters.
- **Season endDate 2026-11-30, `America/Los_Angeles`:** completes ~00:05 local Dec 1; #7 to all members.
- **Admin reopens it without extending endDate:** `SeasonEndDatePassedError`.
- **Invitation past `expiresAt`, sweep not yet run:** reads `EXPIRED`; accept → `InvitationExpiredError`.

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Content |
|---|---|
| **A** | This spec. |
| **B** | V1 tables; two claim entities + repositories + `@DataJpaTest` (claim 1 then 0). Test base `spring.quartz.auto-startup=false` via `@DynamicPropertySource`. Move `NotificationRecipients` + its test to `league/shared/service` (public). |
| **C** | Season: `Clock` injection, due-finder, `autoCompleteSeason`, reopen guard + error + schema docs. |
| **D** | Invitation: read-time `EXPIRED`, `expireOverdueInvitations`. |
| **E** | 3 templates, GraphQL types, DTOs, converter, type resolver; `findOccurrences` + batch mappings. |
| **F** | `OccurrenceNotificationService`, `LeagueGameReminderService`, `findActiveSeriesIds`, game finders. |
| **G** | 5 jobs + `league/job` named interface + `QuartzConfiguration`. |
| **H** | Integration tests + requirements amendments (§7.1) + PR description. |

---

## 6. Testing

- **Unit (Mockito, `openMocks`, `@Nested`):** jobs with a fixed `Clock` — per-unit delegation, continue
  after a throwing unit. Season due-filter across UTC+14 / UTC−10, reopen guard. Reminder services: window
  edges (exclusive lower / inclusive upper), skip-date, materialized date excluded from (U), cancelled
  game, every recipient-table cell, claim-0 short-circuit. Converter: read-time `EXPIRED`.
- **Repository:** both claims idempotent; invitation bulk update hits only overdue `SENT`; game finders.
- **Controller (`@GraphQlTest`):** three new types resolve `series` / `occurrence` / `game`
  (occurrence null when not resolvable); `SeasonEndDatePassedError`; `Invitation.status` `EXPIRED`.
- **Integration** (scheduler stopped; call the **services** with a chosen `now` — no `Clock` bean exists
  and Quartz builds job instances itself, so job beans run only on the real clock; drain publications as
  PR 11 does):
  - Season `endDate = yesterday` → `COMPLETED`, #7 delivered; re-run → no second #7.
  - Invitation → sweep at `expiresAt + 1s` → `EXPIRED`; re-run no-op.
  - Series + RSVPs → #13 at `start − 2h` → YES + MAYBE + silent, not NO / WAITLIST; re-run no duplicate.
  - #12 at `start − 24h` → all but NO; materialize; #12 job again → no resend.
  - Materialized game of an ENDED series → #13 via (M).
  - League game → `GameReminderNotification` to both rosters.
  - Standing sweep job → derived rows for a date newly inside 14 days.
  - Context starts with all five triggers (cron validity).

---

## 7. Deferred / out of scope

- **Chat-sync reconciliation sweep** (design §5.2) — user decision.
- **"Occurrence cancelled" notice** on skip after #12 — live `occurrence` link is the v1 mitigation.
- **Re-notify on start-time change** after a send (materialized reschedules of league games are covered by
  #9; group reschedules are visible through the live link).
- **Auto-ending series past UNTIL / COUNT** — harmless; shows "active".
- **`updateSeason` cannot clear `endDate`** (partial-update null = unchanged) — pre-existing.
- **Dead `SeasonNotMutableError`** in `UpdateSeasonResult` — pre-existing; not removed here.
- **Quiet hours / preferences / push** — in-app only today; revisit #12's rolling timing with push.
- **`InvitationExpiredEvent`** — no consumer. **Clustered Quartz** — claims are DB-safe if it flips.
- **Cron edits after first boot** — `spring.quartz.overwrite-existing-jobs` defaults to false, so a JDBC
  store keeps the first-registered trigger; changing a cron later needs that flag or a trigger rename.

### 7.1 Requirement amendments (record in requirements.md with step H)
- §3.5: auto-transition hourly; `COMPLETED` is a label, not a lock; `setSeasonStatus(ACTIVE)` rejected
  once `endDate` has passed in league timezone (`SeasonEndDatePassedError`).
- §3.16: an invitation past `expiresAt` reads `EXPIRED` immediately; the hourly sweep persists it.
- §8 #12: ~24 h before each occurrence (not inside 2 h); audience = active members minus NO before
  materialization, attendees (YES ∪ roster) after.
- §8 #13: ~2 h before every SCHEDULED occurrence/game; group audience = YES + MAYBE + non-responders
  before materialization, attendees after; **league games included** (both rosters); WAITLIST never.
  Two templates (group / league) — catalog is 20 templates.
- §8: no notice when a date is skipped after #12 (live occurrence link instead).
- Design §10: supporting tables reshaped (§2.4).

---

## 8. Decisions (user-approved 2026-10-16)

1. **#13 covers every occurrence** (materialized or not), occurrence-keyed claims.
2. **#12 rolling ~24 h ahead**, hourly; suppressed inside 2 h.
3. **Reopen past `endDate` rejected.**
4. **Chat-sync reconciliation sweep left out.**
5. **#12 audience:** members minus NO; attendees after materialization.
6. **#13 includes MAYBE** before materialization.
7. **#13 extended to league games** (both rosters).
8. **No skip-cancellation notice in v1**; live occurrence link instead.
9. (Spec-level) Materialized games reminded from their own row; read-time invitation `EXPIRED`; season
   job hourly; jobs registered in `configuration/QuartzConfiguration`.

---

## 9. Implementation notes — deviations from the spec

Progress (commits on `0102-leagues/pr-12-quartz-jobs`): A `81556d8` / `ec4de41` spec · E `3904072`
templates + GraphQL types + `findOccurrences` · B `61bc3ae` claim tables + `NotificationRecipients`
move + scheduler off in tests · C `95a2dff` season · D `ce6cc4c` invitation · F `85aca4a` reminder
services · G `9a12837` jobs · H integration tests + requirements amendments (§7.1) + PR description.

1. **Step E landed before B.** The claim entity maps `NotificationTemplate` and the converter switch is
   exhaustive over the enum, so the templates (and their GraphQL surface) had to exist first for every
   commit to compile.
2. **`ReminderWindows` (`league/shared/service`)** holds the 2 h / 24 h leads and the two window
   predicates, shared by `OccurrenceNotificationServiceImpl` and `LeagueGameReminderServiceImpl` so
   the group and league reminders can't drift apart. Not named in the spec.
3. **`findOccurrences` resolves a materialized date even when it is no longer on the rule** (e.g. after
   an rrule edit) — the game exists, so the occurrence does. Absent only when neither holds.
4. **`InvitationRepository.expireOverdue(from, to, now)`** takes the statuses as parameters rather than
   fully-qualified enum literals in the JPQL string.
5. **No `SeasonController` GraphQL test exists**, so `SeasonEndDatePassedError`'s mapping is covered by
   the season integration test (union resolution, `endDate` serialization) rather than a new slice.
6. **`GameRepositoryTest` (core) is new** — core had no repository test for `GameRepository`; it covers
   the two window finders' bounds, status and null filters.
7. **Integration tests run the real job classes where the real clock suffices** (season with
   `endDate = yesterday`, invitation with `expires_at` pushed into the past via SQL, standing sweep
   after deleting derived rows) and the services with a chosen `now` for the reminder windows. Plus a
   trigger-registration check through the `Scheduler` bean.
8. **Mutation check.** Disabling the claim short-circuit turns both group-notification integration
   tests red. The materialized scenario initially passed under the mutation (it only asserted Bob, who
   leaves the audience after materialization); it now also asserts Maya's single #12.
9. **`RsvpWaitlistPromotedNotification.series`** now goes through the same `series(...)` helper as the
   two new group types (one loader). See 10 for its new filtering.

### 9.1 Post-implementation code review (code-reviewer + code-simplifier subagents)

10. **`series` is member-only and nullable on #12, #13 and #14.** The §2.5 schema had `series:
    GameSeries!` resolved unfiltered (the PR 11 aggregate model). But `GameSeries` is member-only: its
    `group: Group!` assumes a member viewer and `upcomingOccurrences` throws `GameSeriesNotFoundException`
    for non-members, which null-propagates through `series: GameSeries!` and blanks the whole
    notifications feed. Former members keep their #12/#13/#14, and the materialized audience includes
    non-member roster players, so this was reachable. `series` now resolves through
    `GameSeriesService.findReadableByIds` (null for non-members), and the controller no longer depends on
    `GameSeriesRepository`.
11. **#12 / #13 gain `game: Game`** (Cerbos-filtered, from the existing `gameId` token — present when the
    occurrence was materialized at send time). A non-member roster player has `series` and `occurrence`
    null, so this is their only way to the game. Members also reach it via `occurrence.materializedGame`.
12. **Send re-check locks the series row** (`findByIdForUpdate` in `resolve(Unmaterialized)`). Skip, end
    and materialize lock the series first; without the lock a skip committing between the re-check and
    the RSVP read tombstones every RSVP, and #13 would go to every member (NO included) for a skipped
    date. The materialized path's analogous race (a concurrent game cancel) is left: it at worst sends a
    reminder alongside the cancellation, and locking `game` would add a core-module lock finder.
13. **Simplifications:** the pre-materialization audience is one rule, "members minus {NO} (#12) or
    {NO, WAITLIST} (#13)" — equivalent to the old YES ∪ MAYBE ∪ unanswered form because RSVP is one row
    per (series, date, user) and there are exactly four statuses; redundant empty-input guards around
    `findOccurrences` removed; test helpers tidied (`sendAllUpcoming` / `sendAllReminders`,
    `insertSeriesGame` / `insertLeagueGame`, `statusOf`).
14. **Considered and not taken:** a shared job loop helper and a shared #12/#13 publish helper (two call
    sites each, different packages — a new abstraction for little gain); extracting the duplicated
    games-by-date map in `GameSeriesServiceImpl` (would touch pre-existing code); making the standing
    sweep's log conditional (behaviour change for consistency only).
