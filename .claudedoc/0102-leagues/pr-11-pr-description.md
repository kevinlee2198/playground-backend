# PR 11 — Notification wiring: 17 templates, fan-out, chat sync, `reportGameIssue`

Wires the leagues module into notifications and chat: 17 in-app notification types, a fan-out
listener for every league event, league/group chat rooms that mirror membership, and the
`reportGameIssue` mutation. Spec: `.claudedoc/0102-leagues/pr-11-progress.md` (§8 lists the
user-approved decisions, §9 the deviations taken during implementation).

## What this adds

**Notifications** (requirements §8, #12 / #13 deferred to PR 12)
- 17 `NotificationTemplate` values, each with its own GraphQL type behind `interface Notification`
  (`graphql/league/notification.graphqls`), DTO, converter arm and type-resolver arm. Links resolve
  in `LeagueNotificationController` (`@BatchMapping`). `game` links go through the Cerbos-filtered
  `gameService.getGames`, so they are null when the viewer can no longer read the game. League
  aggregates resolve unfiltered: a removed member still sees the league in their "you were removed"
  notification. `Game` / `Season` / `Invitation` / `InviteLink` links are nullable because those rows
  can be deleted or filtered out. A null in a non-null link would blank the viewer's whole page.
- `league.listener.LeagueNotificationFanoutListener`: 15 `@ApplicationModuleListener` handlers. Each
  resolves recipients with `NotificationRecipients` (repository-only), removes the event's actor and
  publishes through `NotificationPublisher`. **The actor never receives the notification they
  caused.** That is the only suppression rule.

**Chat sync**
- `league.listener.LeagueChatRoomSyncListener` mirrors league / group membership onto the backing
  chat room (`ADMIN → ADMIN`, `MEMBER → MEMBER`). The event only names the users it touched. Each
  user's chat row is set from their **current** membership, so async deliveries that arrive out of
  order still converge on the right state.
- `ChatRoomService.syncMember` / `removeSyncedMember`: principal-free internal methods (no Cerbos, no
  mutual-follow check). They follow the `createLeagueChatRoom` precedent. Manual moderation of league
  rooms (remove / re-add, leave) is still allowed, per requirements Q11. The next membership event for
  that user restores the membership-driven state.

**Events**
- New: `InvitationSentEvent` (direct-add invitees only produce a notification),
  `InvitationAcceptedEvent`, `InvitationDeclinedEvent`, `InviteLinkRedeemedEvent` (not on a repeat
  redemption).
- `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` gain `actorUserId`.
- `GameIssueReportedEvent` reshaped to `(gameId, leagueId?, groupId?, reporterUserId, concernType, note?)`.

**`reportGameIssue`** (`graphql/league/game-issue.graphqls`)
- `GameIssueConcernType` enum and the `ReportGameIssueResponse | GameNotFoundError | RateLimitError`
  union. `note` has a 1000-character cap through `@Valid`.
- Any user who can read the game may report. A missing **or unreadable** game returns
  `GameNotFoundError`, so a caller can't probe for private games. The rate limit is now 3 per reporter
  per 24 h (it was keyed per game + reporter).
- Recipients: league ADMINs (league game) or group ADMINs (group game), plus the game's OWNER /
  EDITOR members.

**Module wiring:** `notification.service.dto` is now `@NamedInterface("service.dto")`. Both listeners
live in `league`, because a `notification`-side listener typed on league events would create a
Modulith cycle.

## Fixed in passing
- The `GraphQLConfig` `Notification` type resolver returned `null` for both follow-request
  notification DTOs.
- `GameResultDisputedEvent` javadoc promised a fan-out that requirements §8 doesn't list. It now says
  there is no v1 consumer.

## Breaking changes (nothing consumes the API yet)
- `GameIssueReportService.reportGameIssue` takes a `PlaygroundPrincipal` and a `GameIssueConcernType`.
- Membership-changed event records gain a trailing field.
- No Flyway or Cerbos policy changes. `notification.template` has no CHECK constraint.

## Deferred
- Email for email-only invitees (#1 is in-app only for now).
- #12 `GAME_SERIES_OCCURRENCE_UPCOMING`, #13 `PRE_GAME_REMINDER` (PR 12, with their publisher).
- A reconciliation sweep for failed chat syncs (PR 12 Quartz candidate).
- Pre-existing: `GameStartedNotification.game: Game!` has the same non-null hazard the new types
  avoid. Not touched here.

## Testing
- Unit: `NotificationRecipientsTest`, `LeagueNotificationFanoutListenerTest` (every handler: template,
  token map, actor removal, empty recipients publishes nothing, nullable keys),
  `LeagueChatRoomSyncListenerTest` (role mapping, DB re-read beats the event payload, missing room),
  `ChatRoomServiceImplTest` sync additions, `GameIssueReportServiceImplTest` (rewritten),
  `NotificationToNotificationGraphQLDtoTest`, and the existing service tests updated for the actor.
- Repository: the two `LeagueMembershipRepository` list finders.
- GraphQL controller: `GameIssueControllerGraphQlTest`, `LeagueNotificationControllerGraphQlTest` (every
  new type's links, null links, enum fields serialised from strings), and the follow-request
  type-resolver fix.
- Integration (real Cerbos): `LeagueChatSyncIntegrationTest` covers invite → accept → promote →
  demote → remove, leave, and group add / remove, all checked against `chat_room_member`.
  `LeagueNotificationIntegrationTest` covers:
  - invite accept: #1 / #5 to the invitee, #2 to the inviter;
  - #6 on remove but not on leave;
  - #8 to rosters only;
  - #16: only the opposing captain when a captain reports, both captains when the admin reports;
  - #17: rosters ∪ admins, deduplicated, without the confirmer;
  - #15 to league admins and a non-admin game editor, not the reporter;
  - #14 on waitlist promotion.

  Each scenario reads results through the `notifications` query with resolved links and asserts no
  event publication is left incomplete. Disabling the actor-removal line turns three of these red.
- `./gradlew test` green.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
