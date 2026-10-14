# PR 10 — Casual: OccurrenceRsvp + StandingRsvp + waitlist

Adds per-occurrence RSVPs with a capped waitlist, standing RSVPs, and post-materialization
withdrawal to casual Groups. Spec: `.claudedoc/0102-leagues/pr-10-progress.md` (§9 lists the
deviations taken during implementation; §8 the user-approved decisions).

## What this adds

**Occurrence RSVPs** (`OccurrenceRsvpService`, any group member, own row only)
- `upsertOccurrenceRsvp` (YES/NO/MAYBE + optional "+1" guest with YES), `removeOccurrenceRsvp`,
  `withdrawFromOccurrence`.
- **Cap and waitlist:** a member plus their guest is a party; a guest counts as a slot and the
  party is in or waitlisted together. The waitlist is FIFO by the time a row entered it
  (`waitlisted_at`, new column), not by first answer. Any slot opening drains the waitlist
  oldest-first while under the **current** cap, skipping parties that don't fit — so a lowered
  cap applies by attrition (nobody is demoted, and a held YES survives a re-tap; only a growing
  party is re-checked) and a raised cap, an un-skipped date, a dropout, a dropped guest, a
  standing change, or a departure all backfill. Promotions only run for occurrences that have not
  started. `WaitlistPromotedEvent` per promotion (PR 11's #14).
- **Writes close at the occurrence's start instant** and once the occurrence is materialized.
- **Remove** under a standing RSVP resets the row to the standing default (the sweep would recreate
  it anyway); otherwise the member becomes a non-responder (the #13 reminder audience).
- **Withdraw** (post-materialization, game still SCHEDULED and not started): YES/WAITLIST → NO,
  waitlist drained; on singles games the caller's party leaves the roster and promoted parties
  join it (as the system user — the caller isn't the game owner; guests get explicit attribution
  via a new core overload); on team games the caller leaves their team instance.

**Standing RSVPs** (`StandingRsvpService`)
- `upsertStandingRsvp` / `removeStandingRsvp`; derived onto the next 14 days as `STANDING_DERIVED`
  rows (a standing YES at cap waitlists). Explicit answers always win. A change **reconciles in
  place**: only rows whose derived answer changes move, so a `startsFromDate`-only edit never costs
  a held YES or a queue position; derived rows set aside by a skip date are dropped and re-derived
  on un-skip. `sweepForSeries` is principal-free for PR 12's nightly job.

**Series hooks** (`GameSeriesService`)
- Skip-dating tombstones the occurrence's RSVPs (no promotion); un-skipping restores them with
  their prior status and queue position, drains the waitlist, and applies standings. Skip-dating
  a materialized occurrence is rejected (`OccurrenceAlreadyMaterializedError` — cancel the game
  instead). Raising `maxParticipants` drains every future waitlist; `updateGameSeries` now takes
  the series row lock.

**Membership departure** (`removeGroupMember` / `leaveGroup`, same transaction)
- Drops the member's standing and every unresolved RSVP in the group's ACTIVE series (tombstoned
  included, so un-skip can't bring a departed YES back), promoting waitlists, and withdraws them
  from future SCHEDULED games.

**GraphQL** (`group/rsvp.graphqls`)
- `OccurrenceRsvp`, `StandingRsvp`, `RsvpAnswer` input enum, `GameSeriesOccurrence.rsvps` (frozen
  who's-coming list after materialization) / `myRsvp`, `GameSeries.myStandingRsvp`, five mutations
  with result unions and five new error types.

**Cerbos:** `rsvp` / `withdraw_rsvp` / `standing_rsvp` member-level verbs on `game_series.yaml`
(no separate `occurrence_rsvp` / `standing_rsvp` kinds — they would be identical group gates).

## PR 9 follow-ups folded in
- Unlocked auth read → row lock no longer version-checks: `SeriesAccess` reads the group id as a
  scalar projection before the `FOR UPDATE` read (materialization, skip dates, update, RSVPs).
- Skip-dating a materialized occurrence is an error.
- `createGameSeries` for SOFTBALL/SWIM now returns `GameDefaultsRequiredError` (unsupported sport),
  not a misleading sport mismatch; `createLeague` gets the same.
- `Game.sourceOccurrence` no longer loads the group per game and reports the game's own
  `startInstant` (as does `upcomingOccurrences` for materialized dates).

## Breaking changes (nothing consumes the API yet)
- V1 migration edited (`occurrence_rsvp.waitlisted_at` + CHECK, `promoted_guest_participant_id`,
  waitlist index re-keyed) — dev DBs must be recreated.
- `OccurrenceRsvpRepository.updateStandingDerivedFuture` removed; `markResolvedToGame` no longer
  bumps `updated_at` (bulk updates leave it to track when the member's answer last changed).
- `createGuestParticipant` gains an explicit-attribution overload (core).

## Deferred
- Post-materialization late-join (user decision: "materialize late" is the group norm; a
  follow-up can reuse the withdrawal machinery).
- Until PR 12 lands, the 14-day standing window does not roll forward (rows exist only for dates
  within 14 days of the last upsert / un-skip). Until PR 11 lands, a promoted member learns only
  via `myRsvp.status`.
- Guests placed on a team by an admin are not removed on a team-game withdrawal (no link to the RSVP).

## Testing
- Unit: `OccurrenceWaitlistTest` (cap/party math, FIFO by `waitlistedAt` then id, attrition,
  party-skip, departed skip, events), `OccurrenceRsvpServiceImplTest` (auth order, every
  rejection, transitions, remove-under-standing, withdrawal swap incl. system-user attribution,
  hooks, departure), `StandingRsvpServiceImplTest` (window, reconciliation diff, sweep order),
  `SeriesAccessTest`, `GameSeriesServiceImplTest` hook additions, `GameDefaultsTest`,
  core `GameParticipantServiceImplTest` attribution.
- Repository: waitlist CHECK, tombstone/untombstone scope, batch finders, ordered `@Lock` finder,
  `ON DELETE SET NULL` on the promoted guest.
- GraphQL controller tests for every union branch, the batch resolvers, and the schema-level
  `RsvpAnswer` restriction.
- `OccurrenceRsvpIntegrationTest` (real Cerbos, 8 scenarios): parties + FIFO + materialization
  promoting YES RSVPs and guests (PR 9's deferred criterion) + withdrawal swap incl. a promoted
  party with a guest; team series with the caller leaving their team; standing RSVP lifecycle;
  skip/un-skip with a cap raise and the materialized rejection; lowered-cap attrition; non-member +
  departure across a skipped date; departure withdrawing a frozen YES (with guest) from a future
  singles game and promoting into the roster as the system user; start-instant cutoff.
- Review + simplifier passes applied; `./gradlew test --rerun` green at the end.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
