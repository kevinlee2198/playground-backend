# B7 database review (d3507e4d..10aa7947)

Verdict: APPROVE WITH CHANGES (0 Critical, 0 High, 1 Medium, 3 Low). Reasoning is EXPLAIN-style; nothing was run.

## 1. V1 invitation index (V1__initial_schema.sql:1610)
`invitation_owner_status_idx (owner_type, owner_id, status, id)` is correct for:
- status listing (owner eq, status eq, `ORDER BY id DESC` keyset `id < :last`): backward index scan, no sort, stops after LIMIT. Good.
- SENT + `expires_at > now`: same scan; `expires_at` is a residual filter on heap rows. Rows past expiry that the hourly sweep has not yet flipped are the only waste, so the filter is bounded. Do NOT add `expires_at` to the key (it is a range, and would sit after id, so it is unusable for ordering). A partial `WHERE status='SENT'` index is not worthwhile: the existing unique partial indexes `invitation_pending_email_uidx` and `invitation_pending_user_uidx` already cover SENT per owner.
- Dropping `invitation_owner_idx` regresses nothing: grep shows it was never relied on by existing methods. `findByOwnerTypeAndOwnerIdAndEmailAndStatus` and `...InviteeUserIdAndStatus` are served by the partial unique indexes (SENT) or by the new index prefix (owner_type, owner_id) for other statuses. `findByToken*` uses the token UNIQUE index. The sweep `expireOverdue` (status=SENT and expires_at < now) uses `invitation_expiry_sweep_idx`. The only remaining reference to the old name is in .claudedoc design files.

### Finding M1 (Medium) - `status: null` owner-only listing cannot be index-ordered (InvitationRepository.findByOwnerTypeAndOwnerId, used in InvitationServiceImpl.listForOwner)
Predicate is (owner_type, owner_id) with `ORDER BY id DESC`. With `status` as the 3rd key column the index cannot deliver id order across statuses, so the plan is: index scan on the (owner_type, owner_id) prefix, then a top-N heapsort over ALL the owner's invitations (every page re-sorts; keyset `id < :last` is applied as a filter, not a seek). The old `(owner_type, owner_id)` index had the same shape (also needed a sort), so this is not a regression, but the keyset promise is not fully realized. Cost is O(invitations per owner), which is small for a league/group today. Fix, only if owners may accumulate thousands of invitations: add `CREATE INDEX invitation_owner_id_idx ON invitation(owner_type, owner_id, id);` alongside the new index. Otherwise accept and note it as a known limit.

## 2. invite_link listing (InviteLinkRepository.scrollForOwner)
SQL: `select ... from invite_link where owner_type=? and owner_id=? [and revoked_at is null and (expires_at is null or expires_at > ?) and (uses_remaining is null or uses_remaining > 0)] [and id < ?] order by id desc limit n+1`.
Index: `invite_link_owner_idx (owner_type, owner_id)` (V1:1634) drives the scan; the OR predicates are heap-side filters (an OR over different columns is not indexable anyway, and it should not be). Then a sort on id.

### Finding L1 (Low) - V1:1634
Make the index `invite_link(owner_type, owner_id, id)` so `ORDER BY id DESC` and the keyset seek come straight from the index (same pattern as above). The filters stay residual. Links per owner are few, so this is cheap and optional. Fix: `CREATE INDEX invite_link_owner_idx ON invite_link(owner_type, owner_id, id);`. A partial index is not needed.

## 3. Other new repository methods
- `SeasonRepository.findByIdAndLeagueId`, `GameSeriesRepository.findByIdAndGroupId`: PK lookup plus a filter on one row. Fine.
- `LeagueTeamRepository.findInLeague`: `lt join season s on s.id = lt.season_id where lt.id=? and s.league_id=?` is PK on league_team, then PK on season. Fine, no N+1.
- Season/GameSeries window scrolls (pre-existing, same pattern): `season_league_idx (league_id)` and `game_series_group_idx (group_id)` need a sort by id. Finding L2 (Low): `(league_id, id)` / `(group_id, id)` would give ordered keyset seeks; not required at current scale. `league_team_season_idx (season_id)` with `archived_at is null` is the same story.
- Invitation/invite-link listings: single query each, no per-row lazy loads visible in the repositories. I did not verify that DTO mapping avoids per-row association loads; check that in the service tests.
- Keyset correctness: sort is on the unique `id`, so there are no tie problems.
- Nothing full-scans: every listing is anchored by an owner/parent equality index.

## 4. Recurrence (Finding L3, Low)
`game_series.rrule TEXT NOT NULL` (V1:1516) and the entity column is un-lengthed, so there is no column-size risk from the structured input. The structured form has no DB-level bound. Make sure the input is capped (`byDay` size and count) in RruleValidator so a pathological request cannot create a huge string. The grep found no explicit length cap there. No DDL change is needed.

## 5. Other
- No new constraints or nullability changes. The `invitation_recipient_exactly_one` CHECK and the SENT partial unique indexes still back the app-level duplicate checks. `invite_link_uses_consistent` is unchanged.
- Locking: `findByGroupIdAndStatusOrderByIdAsc` and `findByIdForUpdate` are pre-existing and use consistent id ordering. The new code adds no locks. `decrementUsesRemaining` is an atomic conditional UPDATE. Fine.
- Convention: V1 edited in place, no V2. Consistent with the repo convention.
