# PR 12 — Quartz jobs: season auto-complete, invitation expiry, standing-RSVP sweep, #12 / #13 reminders

Adds the leagues module's five scheduled jobs and the two notifications PR 11 deferred: "game
tomorrow" (#12) and the pre-game reminder (#13). Spec: `.claudedoc/0102-leagues/pr-12-progress.md`
(§8 lists the user-approved decisions, §9 the deviations taken during implementation).

## What this adds

**Jobs** (`league.job`, registered in `configuration/QuartzConfiguration`, crons in UTC)

| Job | Schedule | Does |
|---|---|---|
| `SeasonAutoTransitionJob` | hourly :05 | Completes ACTIVE seasons whose `endDate` has passed in the league's timezone → #7 to all league members |
| `InvitationExpirySweepJob` | hourly :10 | Persists `EXPIRED` on SENT invitations past `expiresAt` |
| `StandingRsvpMaterializationJob` | daily 02:20 | Rolls the 14-day standing-RSVP window forward per ACTIVE series |
| `GameSeriesUpcomingNotificationJob` | hourly :15 | #12 about 24 h before each occurrence |
| `PreGameReminderJob` | every 15 min | #13 about 2 h before each group occurrence and league game |

Every job is `@DisallowConcurrentExecution`, reads `now` from a `Clock`, and processes one unit at a
time in its own transaction — a failing season / series / occurrence is logged and retried next run
without blocking the rest.

**#12 / #13 notifications**
- Windows are rolling — `(now, now + 2h]` for #13, `(now + 2h, now + 24h]` for #12 — so a missed run
  catches up, and a short-notice occurrence gets only the reminder.
- **Exactly once.** Each send claims a row (`INSERT … ON CONFLICT DO NOTHING`) in the same transaction
  that publishes the notification, so the claim and the send commit together. The group send re-checks
  the occurrence under the series row lock, so it serializes with a concurrent skip / end / materialize. Group claims are keyed by
  occurrence (`game_series_occurrence_notification_sent`), so a #12 sent before materialization isn't
  repeated after it; league reminders by game (`game_reminder_sent`). Both tables replace the unused
  PR 1 seeds in V1.
- **Every occurrence**, materialized or not. Unmaterialized dates come from expanding ACTIVE series;
  materialized games are found by their own row, so a game is still reminded after its series ends or
  after it's moved to another day. Cancelled / started games and skipped dates get nothing.
- **Audiences** (no actor — the system sends):

  | | before materialization | after |
  |---|---|---|
  | #12 | active members minus NO | YES responders ∪ game roster |
  | #13 (group) | YES + MAYBE + members who haven't answered | YES responders ∪ game roster |
  | #13 (league) | — | both rosters |

  WAITLIST gets #12 (they may still get in) but never #13.
- **GraphQL:** `GameSeriesOccurrenceUpcomingNotification`, `GameSeriesOccurrenceReminderNotification`
  (`series`, `occurrenceDate`, live `occurrence`, `game`) and `GameReminderNotification` (`game`). The
  `occurrence` link is the live `GameSeriesOccurrence` — current start, skip state, materialized game,
  RSVPs — so a later time change or skip shows correctly. `series` and `occurrence` are member-only
  (null for former members and non-member roster players); `game` is Cerbos-filtered and set when the
  occurrence was materialized at send time, so a non-member player can still reach their game.

**Seasons**
- `SeasonService.findSeasonIdsDueForCompletion` / `autoCompleteSeason` (principal-free). A league with
  an unparseable timezone is logged and skipped.
- Reopening (`setSeasonStatus(ACTIVE)`) a season whose `endDate` has passed returns the new
  `SeasonEndDatePassedError` — otherwise the next hourly run would quietly complete it again. Extend
  `endDate` with `updateSeason` first.
- Docs: `COMPLETED` is a label (drives `currentSeason` and filters), not a lock.

**Invitations**
- An invitation past `expiresAt` now **reads** as `EXPIRED` immediately; the sweep only persists it
  (`lastEventAt = expiresAt`). Cerbos already gates on `isExpired`, so nothing that's allowed changes.

**Other**
- `NotificationRecipients` moves from `league.listener` to `league.shared.service` (public) so the
  fan-out listener and the reminder services share it; gains `groupMembers`.
- Integration tests no longer auto-start the Quartz scheduler (jobs and triggers still register, so a
  bad cron fails startup); tests drive jobs / services directly.

## Breaking changes (nothing consumes the API yet)
- `RsvpWaitlistPromotedNotification.series` (#14, PR 11) is now nullable and member-only, like the new
  types. It was read unfiltered; for a former member, `series { upcomingOccurrences }` threw and the
  non-null `series` blanked their whole notifications feed.
- `SetSeasonStatusResult` gains `SeasonEndDatePassedError`.
- `Invitation.status` can read `EXPIRED` while the row is still stored as `SENT`.
- V1: `game_reminder_sent` reshaped to `(game_id PK, sent_at)`; `game_series_upcoming_sent` replaced by
  `game_series_occurrence_notification_sent`.

## Not in this PR
- Chat-sync reconciliation sweep (user decision); "occurrence cancelled" notice on a skip after #12
  (the live link shows it); re-notifying after a start-time change; quiet hours / preferences.
- `spring.quartz.overwrite-existing-jobs` stays false — changing a cron later needs that flag or a
  trigger rename (the JDBC store keeps the first-registered trigger).

## Tests
- Unit: five jobs (fixed clock, continue past failures), `SeasonServiceImpl` (due filter across
  UTC+14 / UTC−8, reopen guard, auto-complete re-check), `OccurrenceNotificationServiceImpl` (window
  edges, skip / end / materialize / cancel re-checks, every audience cell, claim short-circuit),
  `LeagueGameReminderServiceImpl`, converters, `findOccurrences`.
- Repository: both claim tables, invitation bulk expiry, `GameRepository` window finders.
- Controller: the three new notification types with live occurrence / game links; a series the
  viewer can't read resolves to null while the game link still resolves.
- Integration (`LeagueScheduledJobsIntegrationTest`): season completes once and blocks reopen until
  extended; invitation reads `EXPIRED` before the sweep and persists after; #12 / #13 audiences and
  once-only delivery for unmaterialized and materialized occurrences (including an ENDED series); league
  game reminder to both rosters; standing sweep recreates derived rows; all five triggers registered; a
  member who leaves the group still loads their feed (member-only links go null).
  Disabling the claim short-circuit turns both group scenarios red.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
