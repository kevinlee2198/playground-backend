# League read authorization through Cerbos

Follow-up to PR 13. Branch `0102-leagues/league-read-cerbos`.

## Problem

Requirements §4.17 / design §12.x: an UNLISTED league is readable by **active members + admins of the owning
org**; a PUBLIC league by anyone. `league.yaml` encodes exactly that, but three GraphQL read paths don't go
through it:

| Path | Today | Leak |
|---|---|---|
| `league(idOrSlug)` | `LeagueServiceImpl.isVisibleTo` — PUBLIC, or **any logged-in user** | any user reads any UNLISTED league (and `members`, `seasons`, … below it) |
| `Organization.leagues` | `findByOrganizationIdAndStatus` — no visibility filter | anyone, **even anonymous**, lists UNLISTED leagues |
| `Game.league` / `Game.season` | `findAllByIds` / `findAllById` — no check | a PUBLIC game in an UNLISTED league names its league / season |

The iCal feed (PR 13) already uses Cerbos, so a stranger refused the feed could read the same league via GraphQL.

## Fix

1. `LeaguePermissionContext.leagueResource(League)` — the one league resource builder (leagueId, organizationId,
   leagueVisibility). `IcalFeedServiceImpl` switches to it.
2. `league(idOrSlug)` → live Cerbos `read` (same shape as `GroupServiceImpl.resolveByIdOrSlug`); not allowed →
   `null`. `isVisibleTo` deleted.
3. `Game.league` / `Game.season` → `LeagueService.findReadableByIds(ids, principal)` (Cerbos `read` per distinct
   league); unreadable → `null` (field is nullable). `Game.season` is gated by the game's league.
4. `Organization.leagues` → SQL filter `visibility = PUBLIC OR id IN viewer's leagues OR viewer is org admin`.
   **Not Cerbos:** post-filtering a keyset page with Cerbos breaks pagination (a fully-filtered page has no end
   cursor), and the derived-role expressions (`string(R.attr.leagueId) in P.attr.leagueRoles`) aren't
   translatable by `JpaQueryPlanAdapter`. The filter uses the same memoised principal attributes Cerbos receives
   (`LeaguePrincipalAttributes`), mirrors `league.yaml`'s read rule, and an integration test pins the parity.

5. **Notification links** (found in review). PR 11 resolved `LeagueMemberAdded/RemovedNotification.league`,
   `GroupMemberAdded/RemovedNotification.group` and `SeasonStatusChangedNotification.season` unfiltered so a removed
   member "still sees the league they were removed from" — but the link is the live node, so they kept reading
   its whole subtree (`members`, `players`, `teams`, `seasons`, `standings`). **Decision (user, 2026-10-17): name +
   gated link.** The links are now nullable and Cerbos-filtered (season via its league, like `Game.season`); new
   `leagueName: String!` / `groupName: String!` always resolve so the notification still says what it is about.

6. **WebSocket principal staleness** (found in review). `PlaygroundPrincipal`'s memoised attributes
   (`leagueRoles`, `groupRoles`, `orgAdminIds`) assumed a per-request principal, but over WebSocket one principal
   is stored at `connection_init` and was reused for every operation and every subscription event — a member
   removed mid-session kept reading the league over WS and got the live link pushed (`series` / `occurrence`
   too). Now `AuthenticationGraphQlInterceptor` gives each WS operation a `withEmptyAttributes()` copy, and
   `SubscriptionEventPrincipalInstrumentation` clears that copy's attributes at each subscription event.
   The copy also gets its own `SecurityContext` (written into the Reactor context): every message on a webmvc
   WS session restores the one `SecurityContext` captured at the handshake, so mutating it in place made the
   latest operation's principal what `@AuthenticationPrincipal` saw in every open subscription.

Out of scope: `resolveInvite` intentionally previews to the token holder; `Invitation` / `InviteLink` carry only
the owner's id. `LeagueMembership.league`, `Season.league`, `LeaguePlayer.league` stay unchecked — reachable only
from a parent the viewer could already read.

## Tests

- Unit: `LeagueServiceImpl` resolve (allowed / denied / not found), `findReadableByIds`.
- Integration: UNLISTED league → stranger `null`, anonymous `null`, member and org admin see it;
  `Organization.leagues` → anonymous + stranger PUBLIC only, member sees PUBLIC + their UNLISTED, org admin all;
  PUBLIC game in an UNLISTED league → stranger gets `league: null, season: null`, member gets both.
- Notifications: slice test — former member gets null `league` / `group` / `season` with names intact;
  integration — member removed from an UNLISTED league: both their added and removed notifications have
  `league: null` and the league's name.
- WebSocket: same connection, member removed → a WS `league` query returns `null`; a live
  `LeagueMemberRemovedNotification` push has `league: null` even after an earlier push loaded the member's roles;
  after a second WS operation on the connection, a push's `league.organization.leagues` (`@AuthenticationPrincipal`)
  drops the UNLISTED league the member was removed from.
