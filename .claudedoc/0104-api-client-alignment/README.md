# 0104 — API / client alignment

| File | What |
| --- | --- |
| [design.md](design.md) | Ratified design (spec). §4 has PR sequencing, the policy table and the backend ready gate. |
| [plan-backend-B1-B3.md](plan-backend-B1-B3.md) | B1 `viewerGameRole` hotfix · B2 security/read path · B3 error-union convention (23 tasks) |
| [plan-backend-B4-B6.md](plan-backend-B4-B6.md) | B5 league admins + core `cancelGame` · B4 result integrity (N1) · B6 `viewerCan` · B6a read-only chat · B6b remove `canMessage` (29 tasks) |
| [plan-backend-B7-B8.md](plan-backend-B7-B8.md) | B7 league/group surface · B8 calendar feeds (17 tasks) |
| [W:.claudedoc/0104-api-client-alignment/implementation.md](../../../playground-web-client/.claudedoc/0104-api-client-alignment/implementation.md) | C0 client drift + N10 · C1 schema sync · C2 typed errors · C3 `viewerCan` (17 tasks) |

## Order

```
P0  (merge branch 0102-leagues/league-read-cerbos + the WebSocket principal fix)
C0  (client; no backend dependency — can ship now)
B1 ──deploy──▶ C1
B2 ─▶ B3 ──deploy──▶ C2
       B3 ─▶ B5 ─▶ B4 ─▶ B6 ──deploy──▶ C3 ──deploy──▶ B6b
                          B6 ─▶ B6a
       B3 ─▶ B7 ─▶ B8           (parallel with B5/B6)
C4+ league/group UI: separate plan, after rewriting W:.claudedoc/0097-leagues against this API
```

## Cross-plan review (2026-10-21)

Checked: every SDL element the client plan consumes exists, with the same name, in the backend PR it waits for; client "deployed first" gates match backend order; shared backend interfaces (`LeagueService.readableLeagueIds`, `LeaguePermissionContext.isAllowedMany` / `requireReadable`, `AuthorizationError`, `InvalidInputException`, `SchemaConventionsTest`) match between producer and consumer plans.

Fixed during the review:
- B4–B6 assumed a different `requireReadableLeagueGame` signature than B3.4 ships; aligned to B3.4.
- No plan owned C2 read-first for `rescheduleGame` / `forfeitGame`; added Task B4.12a.
- B2.8's N9 fixtures used `sendInvitations` by email, which B7 rejects; they now insert directly.
- design.md: `manageEditors` = `game:add_editor` (owner only), `GameFinalizationHook.beforeUnfinalize(gameId, actorId)`, C10 regeneration per PR, P0 includes the unmerged league-read branch.

Each plan ends with an "Open issues for the design" section; the ones needing a product-owner decision are listed in design.md §5 and in the session summary.
