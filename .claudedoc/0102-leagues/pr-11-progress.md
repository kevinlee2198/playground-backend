# PR 11 — Notification wiring: 17 templates, fan-out, chat sync, `reportGameIssue`

**Branch:** `0102-leagues/pr-11-notifications` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 11
**Requirements ref:** §4.12 (`reportGameIssue`), §6 (events), §8 (notification catalog), design §9.3, §9.4, §15.5
**Depends on:** PR 10 (merged as #144). All event producers PR 11 consumes exist on `main`.
**Status:** **Implementation complete** — steps A–H committed, `./gradlew test` green. PR description
draft: `pr-11-pr-description.md`. See §9 for deviations.

> **Plan review incorporated.** Every §PR-11 claim in the implementation plan was verified against
> `main`. The section was written against APIs that do not exist, and the corrections reshape the PR:
> **(1)** there is no `NotificationType` enum and no `NotificationService.send(...)` — notifications are
> created by publishing `CreateNotificationRequest` through `NotificationPublisher`, the enum is
> `NotificationTemplate`, and GraphQL exposes **one object type per template** behind
> `interface Notification` (§1.1). Each new template therefore costs an enum value, a GraphQL type, a
> DTO, a converter case, a type-resolver case and field resolvers (§2.2–§2.4).
> **(2)** there is no `ChatRoomMemberService`; member mutations live on `ChatRoomService` and every one
> of them requires a principal, a Cerbos check, **mutual follows** (add) or the caller's own membership
> row (remove / role change) — unusable for system sync. Two principal-free sync methods are added,
> following the existing `createLeagueChatRoom` precedent (§2.6).
> **(3)** the design's `LeagueChatRoomSyncListener` cannot live in the `notification` module: league
> already depends on `notification :: domain/service/dto`, so a notification-side listener typed on a
> league event is a Modulith cycle. **Both listeners live in `league.listener`** (§2.5, §2.6). The
> `LeagueChatRoomLookup` / `GroupChatRoomLookup` interfaces stay as the listener's read path.
> **(4)** league cannot construct a `CreateNotificationRequest` today — `notification.service.dto` is
> not a named interface. It gains `@NamedInterface("service.dto")` (explicit name: a bare annotation
> would be `notification :: dto`, which already names `notification.controller.dto`) (§2.1).
> **(5)** the plan's rate-limit `@Configuration` is moot — `LeagueRateLimiter` already holds all five
> buckets as a `BucketKind` enum and every operation already enforces one (§1.5). Nothing to add.
> **(6)** `InvitationService` / `InviteLinkService` publish **no events at all** (send, accept, decline,
> redeem) — the four events requirements §6 lists are created here (§2.7).
> **(7)** `reportGameIssue` has no GraphQL mutation, no auth check, and "game scorekeeper" is not a
> concept (`Game` has OWNER / EDITOR `GameMember`s). The mutation is added and OWNER + EDITOR members
> stand in for the scorekeeper (§2.8; user decision §8).
> **(8)** requirements §8 rows 5 and 6 are each two templates (league + group variants): **17 rows,
> 19 enum values**, of which #12 / #13 are deferred to PR 12 (user decision §8) — **17 enum values land
> here.**
> **(9)** `GameResultDisputedEvent`'s javadoc promises a fan-out that requirements §8 does not list.
> No dispute notification is built; the javadoc is corrected (§7).
> **(10)** `GraphQLConfig`'s `Notification` type resolver falls through to `null` for the two
> follow-request DTOs (pre-existing bug). Fixed in passing while the same switch gains 17 cases (§2.4).

> **Design review incorporated** (3 blockers, 8 should-fixes, 6 nits — all resolved below). Material
> outcomes: **(B1)** `season` and `game` links are **nullable** — `SeasonServiceImpl.deleteSeason` is a
> hard delete and core `deleteGame` has no league guard (the scheduling admin is the game's OWNER), so a
> non-null link would blank the recipient's whole `notifications` page via `NotificationEdge.node!`
> (§2.3); **(B2)** `game` links resolve through the Cerbos-filtered `gameService.getGames(...)` exactly
> like `GameStartedNotification.game` does (the spec had misdescribed that resolver as unfiltered);
> league aggregates resolve unfiltered following `GameContextLeagueContributor` (§2.4); **(B3)** the
> notification-module DTOs cannot import league enums (cycle) — `SeasonStatus` / `GameIssueConcernType`
> payloads are carried as `String`, dates as `Instant` / `LocalDate` (§2.4); **(S1)** manual chat
> moderation on league rooms (`removeChatRoomMember`, re-add, `leaveChatRoom`) is **kept**, per
> requirements Q11 ("remove-and-re-add" is the mute mechanism) — the reviewer's suggested rejection is
> overturned and the divergence is recorded (§3.3, §7); **(S2)** the chat-sync listener **re-reads
> current membership** before acting so out-of-order async deliveries converge (§2.6, §3.3); **(S4)**
> `@Valid` on the `@Argument` with the correct Bean Validation precedent (§2.8); **(S5–S7)** test setups
> corrected: the controller test slices both notification controllers, the existing
> `GameIssueReportServiceImplTest` is rewritten, the #15 integration test needs a game EDITOR who is not
> a league admin (§6). Verified correct by the reviewer: every event shape and publish-site line, the
> named-interface mechanics, listener semantics (no republish config), chat-room constraints, all
> recipient repository methods, `getGameStrict` Cerbos read, test-class shapes.

---

## 1. What already exists (DO NOT recreate)

### 1.1 Notification pipeline (`notification` module)

- `NotificationTemplate` (`notification/domain`): `GAME_STARTED, NEW_FOLLOWER, GAME_INVITATION_RECEIVED,
  FOLLOW_REQUEST_RECEIVED, FOLLOW_REQUEST_APPROVED`. No fields. Stored as `notification.template TEXT`
  (no CHECK constraint — **no Flyway change for new values**).
- `Notification` entity: `user` (recipient, `@ManyToOne`), `template`, `tokenMap` (`jsonb`
  `Map<String, Object>`), `isRead`. No actor column, no related-entity columns — ids live in `tokenMap`.
- **Create path:** `NotificationPublisher.publish(CreateNotificationRequest)` /
  `publish(List<CreateNotificationRequest>)` (`notification/service`, exported) →
  `CreateNotificationApplicationEvent` → `NotificationEventListener.onCreateNotification`
  (`@ApplicationModuleListener`) saves rows and pushes `NotificationEvent` over WebSocket after commit.
- `CreateNotificationRequest` (`notification/service/dto`, **not exported**): builder with
  `template(NotificationTemplate)`, `recipientId(Long)`, `tokenMap(Map<String, Object>)`.
- **Existing cross-module pattern:** producers publish their own event; a notification-module listener
  (`CoreEventNotificationListener`, `UserEventNotificationListener`) maps it to requests. That pattern
  cannot be used here (cycle, see review note 3) — the league listener calls `NotificationPublisher`
  directly, which is the same call those listeners make.
- **GraphQL:** `interface Notification implements Node { id, isRead, createdDate }` in
  `graphql/user.graphqls:200`; one object type per template (`NewFollowerNotification { follower: User! }`
  etc.). `Query.notifications`, `Mutation.readNotifications`, `Subscription.notificationEvents` are
  template-agnostic — **no changes**.
- **Per-template plumbing (four places):**
  1. `notification/controller/dto/<X>NotificationGraphQLDto extends NotificationGraphQLDto` — ids only.
  2. `notification/controller/converter/NotificationToNotificationGraphQLDto` — exhaustive `switch` on
     the template reading `tokenMap` values as `((Number) v).longValue()`.
  3. `configuration/graphql/GraphQLConfig` `"Notification"` type resolver — `switch` on DTO class.
  4. `@BatchMapping(typeName = "<X>Notification", field = "...")` resolvers
     (`notification/controller/NotificationController` for existing types).
- `NotificationIntegrationTest`, `FollowRequestIntegrationTest` show the async assertion style
  (`Awaitility`); `AbstractIntegrationTest.cleanup()` drains `event_publication` before truncation
  (commit `28284f1`), so late listeners cannot leak across tests.

### 1.2 Chat rooms (`notification` module)

- `ChatRoom` is `SINGLE_TABLE` on `room_type`; `LeagueChatRoom("LEAGUE", league_id)`,
  `CasualGroupChatRoom("CASUAL_GROUP", group_id)`. `ChatRoomMember(chatRoom, user, role)`, unique on
  `(chat_room_id, user_id)`. `ChatRoomRole { OWNER, ADMIN, MEMBER }` (`common/shared`).
- `ChatRoomService.createLeagueChatRoom(leagueId, creatorUserId)` / `createCasualGroupChatRoom(...)`:
  **principal-free, no Cerbos**, javadoc says authorization is enforced at the league layer. Seeds the
  creator as `ADMIN` via private `createChatRoomMember(chatRoom, role, userId)` — no system message, no
  chat event. Called from `LeagueServiceImpl.createLeague` / `GroupServiceImpl.createGroup`.
- `addChatRoomMember(chatRoomId, userId, principal)`: Cerbos `ADD` + **`followService.areMutualFollows`**
  + idempotent + always `MEMBER` + `SystemChatMessage(MEMBER_JOINED)` +
  `chatEventPublisher.publishAfterCommit(ChatRoomMemberAddedEvent, ChatMessageSentEvent)`.
- `removeChatRoomMember(...)`: Cerbos `REMOVE` + **requires the principal's own membership row** +
  admin-on-admin guard + `MEMBER_LEFT` system message + `ChatRoomMemberRemovedEvent` +
  `ChatMessageSentEvent`.
- `updateChatRoomMemberRole(...)`: Cerbos per transition, OWNER transfer semantics, **no events**.
- `league/shared/api/LeagueChatRoomLookup.getChatRoomId(long leagueId)` (impl `LeagueServiceImpl`) and
  `GroupChatRoomLookup.getChatRoomId(long groupId)` (impl `GroupServiceImpl`), both
  `@Transactional(readOnly = true)`, return `null` when the aggregate is missing.

### 1.3 League events PR 11 consumes (all exist; records; published with plain `publishEvent` inside the
service transaction, delivered after commit by `@ApplicationModuleListener`)

| Event | Fields | Publisher |
|---|---|---|
| `LeagueMembershipChangedEvent` | `leagueId, List<MembershipAdded(userId, LeagueRole)> added, List<Long> removedUserIds, List<RoleChange(userId, LeagueRole newRole)> roleChanges` | `LeagueServiceImpl.createLeague:144` (creator ADMIN); `LeagueMembershipServiceImpl` `createOrReactivate:91`, `removeMember:133`, `leaveLeague:149`, `changeRole:199` |
| `GroupMembershipChangedEvent` | shape-identical with `GroupRole` | `GroupServiceImpl.createGroup:136`; `GroupMembershipServiceImpl` `createOrReactivate:94`, `removeGroupMember:136`, `leaveGroup:153`, `changeRole:207` |
| `SeasonStatusChangedEvent` | `seasonId, leagueId, previousStatus, newStatus, changedById` | `SeasonServiceImpl.setSeasonStatus:134` |
| `GameScheduledEvent` | `gameId, leagueId, seasonId, scheduledById` | `LeagueScheduleServiceImpl.createScheduledGame:181` (REQUIRES_NEW; team instances with rosters already exist) |
| `GameRescheduledEvent` | `gameId, leagueId, oldStartDate, newStartDate, rescheduledById` | `rescheduleGame:228` |
| `GameCancelledEvent` | `gameId, leagueId, cancelledById` | `cancelGame:248` |
| `GameForfeitedEvent` | `gameId, leagueId, winnerTeamInstanceId, forfeitedById` | `forfeitGame:291` |
| `GameResultReportedEvent` | `gameId, gameResultId, leagueId, reportedById` | `GameResultServiceImpl.doReport:188` |
| `GameResultConfirmedEvent` | `gameId, gameResultId, leagueId, confirmedById` | `confirm:224` |
| `WaitlistPromotedEvent` | `seriesId, localOccurrenceDate, userId, gameId?` | `OccurrenceWaitlist.promoteUpToCap:92`, once per promoted row |
| `GameIssueReportedEvent` | `gameId, reporterUserId, concernType, note` | `GameIssueReportServiceImpl.reportGameIssue:33` (reshaped in §2.8) |

Group-materialized games publish **no** schedule event (PR 9 decision) — #8/#9/#10 are league-only,
as the plan notes. `GameResultDisputedEvent` is **not** consumed (§7).

### 1.4 Recipient-resolution primitives that exist

- `TeamInstanceRepository.findUserIdsByGameId(gameId): Set<Long>` (roster user ids across the game's
  team instances); `findByGame_IdIn(Collection<Long>)` returning `TeamInstance(sourceTeamId, ...)`.
- `IndividualParticipantRepository.findUserIdsByGameId(gameId): Set<Long>` (league games are team
  games, but the helper unions both so group games stay correct if a future event covers them).
- `LeagueTeamRepository.findByIdIn(Collection<Long>)` → `LeagueTeam.captainUserId` (nullable).
- `LeagueMembershipRepository`: only `Window` variants exist for by-league finders; `List` variants
  are added in §2.9.
- `GroupMembershipRepository.findByGroupIdAndDepartedAtIsNull(groupId): List<GroupMembership>` exists;
  a by-role `List` variant is added in §2.9.
- `GameMemberRepository.findByGameId(gameId, ...)` is `Window`-only; a `List` variant is added in §2.9.
- `GameService.getGameStrict(Long id, PlaygroundPrincipal)` (core, exported) — visibility-checked read.
- `Game` entity carries `leagueId`, `groupId`, `seasonId` (nullable scalars).

### 1.5 Rate limiting — nothing to add

`LeagueRateLimiter.tryConsumeOrThrow(bucketKey, tokens)` with `BucketKind` enum:
`sendInvitations` 10/h, `resendInvitation` 3/h, `createInviteLink` 10/h, `reportGameIssue` 3/24h,
`disputeGameResult` 1/24h. All five call sites exist and enforce in the **service** (design §13 says
"controller layer" — the code deviated in PR 4/7 and this spec follows the code). `RateLimitException(message, retryAfterNanos)` →
`RateLimitError.from(e)` with `retryAfterSeconds`. The only change in this PR is the `reportGameIssue`
key (§2.8).

### 1.6 Module declarations

- `league/package-info.java` allows `notification :: domain`, `notification :: service`,
  `notification :: dto`, plus `core :: repository`, `core :: service`, `core :: domain`, `user :: *`.
  League exports no named interface and nothing depends on it.
- `notification/package-info.java` does **not** allow `league` and must not (cycle).
- `notification.service` and `notification.controller.dto` are bare `@NamedInterface` (names
  `service`, `dto`). `core.service.dto.event` shows the explicit-name form `@NamedInterface("service.dto.event")`.

### 1.7 Invitation / invite-link flows

- `InvitationServiceImpl.sendInvitations` persists one `Invitation` per unique recipient
  (`inviteeUserId` **or** `email`, `invitedById`, `ownerType`, `ownerId`, `role`). `acceptInvitation`
  calls the membership facade then sets `ACCEPTED` + `acceptedByUserId`. `declineInvitation` sets
  `DECLINED`. `resendInvitation` / `revokeInvitation` exist. No events anywhere.
- `InviteLinkServiceImpl.redeemInviteLink(token, principal)`: already-redeemed → early return
  `RedeemInviteLinkResult(link, alreadyMember=true)` **before** any side effect; otherwise decrement,
  save `InviteLinkRedemption`, call the membership facade, return `(link, false)`. `InviteLink` has
  `createdById`, `ownerType`, `ownerId`, `role`.

---

## 2. What PR 11 adds

### 2.1 Module wiring

- `notification/service/dto/package-info.java`: `@NamedInterface("service.dto")`.
- `league/package-info.java`: add `"notification :: service.dto"` to `allowedDependencies`.
- New package `league/listener/` (two `@Component` listeners + one package-private helper, §2.5–§2.6).
- New package `league/controller/` is **not** created — the notification field resolvers go in
  `league/shared/controller/LeagueNotificationController.java` (shared because the types span
  competition, casual and invite domains).

### 2.2 `NotificationTemplate` — 17 new values

```
INVITATION_RECEIVED, INVITATION_ACCEPTED, INVITATION_DECLINED, INVITE_LINK_REDEEMED,
LEAGUE_MEMBER_ADDED, GROUP_MEMBER_ADDED, LEAGUE_MEMBER_REMOVED, GROUP_MEMBER_REMOVED,
SEASON_STATUS_CHANGED,
GAME_SCHEDULED, GAME_RESCHEDULED, GAME_CANCELLED, GAME_FORFEITED,
RSVP_WAITLIST_PROMOTED, GAME_ISSUE_REPORTED, GAME_RESULT_REPORTED, GAME_RESULT_CONFIRMED
```

`GAME_SERIES_OCCURRENCE_UPCOMING` (#12) and `PRE_GAME_REMINDER` (#13) land with their publisher in PR 12.

### 2.3 GraphQL types — `src/main/resources/graphql/league/notification.graphqls` (new file)

Every type: `implements Notification & Node`, carries `id: ID!`, `isRead: Boolean!`,
`createdDate: DateTime!`, then the typed links below. Token-map keys are listed because they are the
persisted contract the converter reads.

| Type | Fields beyond the interface | tokenMap keys |
|---|---|---|
| `InvitationReceivedNotification` | `invitation: Invitation`, `inviter: User!` | `invitationId, inviterId` |
| `InvitationAcceptedNotification` | `invitation: Invitation`, `acceptedBy: User!` | `invitationId, accepterId` |
| `InvitationDeclinedNotification` | `invitation: Invitation`, `declinedBy: User!` | `invitationId, declinerId` |
| `InviteLinkRedeemedNotification` | `inviteLink: InviteLink`, `redeemedBy: User!` | `inviteLinkId, redeemerId` |
| `LeagueMemberAddedNotification` | `league: League!`, `addedBy: User` | `leagueId, actorId?` |
| `GroupMemberAddedNotification` | `group: Group!`, `addedBy: User` | `groupId, actorId?` |
| `LeagueMemberRemovedNotification` | `league: League!`, `removedBy: User` | `leagueId, actorId?` |
| `GroupMemberRemovedNotification` | `group: Group!`, `removedBy: User` | `groupId, actorId?` |
| `SeasonStatusChangedNotification` | `season: Season`, `previousStatus: SeasonStatus!`, `newStatus: SeasonStatus!` | `seasonId, previousStatus, newStatus` |
| `GameScheduledNotification` | `game: Game` | `gameId` |
| `GameRescheduledNotification` | `game: Game`, `previousStartDate: DateTime!` | `gameId, previousStartDate` (ISO-8601 string) |
| `GameCancelledNotification` | `game: Game` | `gameId` |
| `GameForfeitedNotification` | `game: Game` | `gameId` |
| `RsvpWaitlistPromotedNotification` | `series: GameSeries!`, `occurrenceDate: Date!`, `game: Game` | `seriesId, occurrenceDate (ISO date string), gameId?` |
| `GameIssueReportedNotification` | `game: Game`, `reporter: User!`, `concernType: GameIssueConcernType!`, `note: String` | `gameId, reporterId, concernType, note?` |
| `GameResultReportedNotification` | `game: Game`, `reporter: User!` | `gameId, reporterId` |
| `GameResultConfirmedNotification` | `game: Game`, `confirmedBy: User!` | `gameId, confirmerId` |

Nullability rule: **a link is nullable when its target can be hard-deleted or Cerbos-filtered after the
row was written; otherwise non-null.**
- `League!` / `Group!` / `GameSeries!`: archive-only aggregates, never deleted, resolved unfiltered (§2.4).
- `Season`: `SeasonServiceImpl.deleteSeason` is a **hard delete** → nullable.
- `Game`: core `GameServiceImpl.deleteGame` has no league/group guard and the scheduling admin is the
  game's `GameMember(OWNER)` (seeded by `gameService.createGame`), so a league game can be deleted; and
  the resolver is Cerbos-filtered (§2.4), so a removed member of a PRIVATE league gets `null` → nullable.
  A `null` in a non-null field would propagate through `NotificationEdge.node: Notification!` and blank
  the recipient's whole page. (Pre-existing: `GameStartedNotification.game: Game!` has the same latent
  bug — out of scope, noted in the PR description.)
- `Invitation` / `InviteLink`: nullable, matching `GameInvitationReceivedNotification.invitation`.
- Actor links on #5/#6 are nullable: a creator-seeded or system-driven membership change has no actor.
- `SeasonStatus`, `GameIssueConcernType`, `Date`, `DateTime` reuse existing scalars/enums
  (`GameIssueConcernType` is new, §2.8). Enum values are stored as their `name()` string in `tokenMap`.
- No `totalCount`, no new connections, no new queries — the existing `notifications` connection
  returns these through the interface.

### 2.4 DTOs, converter, type resolver

- 17 `notification/controller/dto/<X>NotificationGraphQLDto` classes, same style as
  `GameInvitationReceivedNotificationGraphQLDto`: `Long` ids, plus six scalar payload fields on four
  DTOs. **These DTOs live in the notification module and must not import league types** (cycle →
  `ModularityTests.verifyModularity` fails), so: `SeasonStatusChanged.previousStatus/newStatus` and
  `GameIssueReported.concernType` are `String` (graphql-java serialises a `String` equal to the enum
  constant name for an enum-typed field); `GameRescheduled.previousStartDate` is `Instant`;
  `RsvpWaitlistPromoted.occurrenceDate` is `LocalDate` (the `Date` scalar coerces `LocalDate`);
  `GameIssueReported.note` is `String`.
- `NotificationToNotificationGraphQLDto`: 17 new `case` arms. A private `longOrNull(tokenMap, key)`
  helper replaces the repeated `(Number) ... longValue()` dance **for the new arms only** (existing arms
  untouched — surgical). `Instant` / `LocalDate` are parsed from their ISO strings.
- `GraphQLConfig` `"Notification"` resolver: 17 new arms **plus** the two missing
  `FollowRequest*NotificationGraphQLDto` arms (pre-existing bug; recorded in the PR description).
- Field resolvers: `league/shared/controller/LeagueNotificationController.java`, all `@BatchMapping`,
  keyed by DTO, `HashMap` + loop (values can be null). Two resolution models, deliberately:
  - **`game` links are Cerbos-filtered**, exactly like the existing `NotificationController.game`
    resolver for `GameStartedNotification`: `gameService.getGames(gameIds, scrollable, principal,
    blockedUserContext)` (runs `planResources("read")`) + `GameGraphQLDtoFactory.createMap`. A game the
    recipient can no longer read resolves to `null` (hence nullable, §2.3).
  - **League aggregates are read unfiltered** (`League`, `Group`, `Season`, `GameSeries`, `Invitation`,
    `InviteLink`), following `GameContextLeagueContributor` (`leagueService.findAllByIds`,
    `seasonRepository.findAllById`, no Cerbos): these are the recipient's own notifications about
    aggregates they are or were a member of. A removed member still sees the league they were removed
    from in their "you were removed" notification — intended. Collaborators: `LeagueService.findAllByIds`,
    `GroupService.findAllByIds`, `SeasonRepository`, `GameSeriesRepository`, `InvitationRepository`,
    `InviteLinkRepository` + their existing `*ToGraphQLDto` converters.
  - `User` links via the static `BatchUserResolver.resolveBatch` (`league/competition/controller`).

### 2.5 `LeagueNotificationFanoutListener` (`league/listener/`)

`@Component`, constructor `@Autowired`, `private static final Logger log`. One
`@ApplicationModuleListener public void on(<Event> event)` per event in §1.3 plus the four invitation
events from §2.7 — **15 handlers**. Each handler:

1. Calls `NotificationRecipients` (package-private helper, §2.5.1) for the recipient set.
2. Removes the actor id (`actorUserId` / `*ById` / `reporterUserId`) when non-null.
3. Builds one `CreateNotificationRequest` per recipient with the §2.3 `tokenMap` and calls
   `notificationPublisher.publish(List)`. An empty recipient list publishes nothing (no call).
4. `log.debug` with the aggregate / game id and recipient count (the records carry no event id).

Handler → recipients (after actor removal):

| Handler | Recipients |
|---|---|
| `InvitationSentEvent` | `inviteeUserId` if non-null, else none (email-only invitee, §7) |
| `InvitationAcceptedEvent` / `InvitationDeclinedEvent` | `invitedById` |
| `InviteLinkRedeemedEvent` | `createdById` |
| `LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` | `added[*].userId` → `*_MEMBER_ADDED`; `removedUserIds` → `*_MEMBER_REMOVED`; `roleChanges` → nothing (§8 has no role-change notification) |
| `SeasonStatusChangedEvent` | active league members |
| `GameScheduledEvent` / `GameRescheduledEvent` / `GameCancelledEvent` | game rosters |
| `GameForfeitedEvent` | game rosters ∪ captains of the game's teams |
| `WaitlistPromotedEvent` | `userId` (no actor on the event; promotion is never self-caused) |
| `GameIssueReportedEvent` | admins of the owning aggregate (`leagueId` → league ADMINs; else `groupId` → group ADMINs; neither → none) ∪ game OWNER/EDITOR members |
| `GameResultReportedEvent` | captains of the game's teams (reporter removed by rule 2 — this *is* "opposing captain" when the reporter is a captain, and **both** captains whenever the reporter is not one of them: `game_result.yaml` grants `report` to `league_member` as well as `league_admin` / `team_captain_for_game`) |
| `GameResultConfirmedEvent` | game rosters ∪ active league ADMINs |

#### 2.5.1 `NotificationRecipients` (package-private, `league/listener/`)

Pure recipient math over repositories; every method returns a `Set<Long>` (dedup by construction).
- `gameRosters(gameId)` = `teamInstanceRepository.findUserIdsByGameId` ∪
  `individualParticipantRepository.findUserIdsByGameId`.
- `gameCaptains(gameId)` = `teamInstanceRepository.findByGame_IdIn(Set.of(gameId))` → non-null
  `sourceTeamId`s → `leagueTeamRepository.findByIdIn` → non-null `captainUserId`s.
- `leagueMembers(leagueId)`, `leagueAdmins(leagueId)`, `groupAdmins(groupId)` via the §2.9 finders.
- `gameManagers(gameId)` = `gameMemberRepository.findByGameId(gameId)` user ids (OWNER + EDITOR).

No principal, no Cerbos: the listener runs as the system after commit and only computes ids;
visibility of the linked entities is not a concern for "you were notified" rows (same stance as
`core.GameNotificationListener`).

### 2.6 Chat sync

#### `ChatRoomService` — two new internal methods (`notification` module)

```java
/** Internal (league/group membership sync). No Cerbos; authorization was enforced by the owning aggregate. */
ChatRoomMember syncMember(Long chatRoomId, Long userId, ChatRoomRole role);
/** Internal. No-op when the user is not a member. */
void removeSyncedMember(Long chatRoomId, Long userId);
```

`syncMember`: load the room (`chatRoomRepository.findById` → `ResourceNotFoundException` if missing;
reject anything that is not a `LeagueChatRoom` / `CasualGroupChatRoom` with `IllegalArgumentException`
— the existing analogue is `DirectMessageNotAllowedException`, but that name would mislead here);
`findByChatRoomIdAndUserId` → if present and role differs, set role and save (no
message, no event — mirrors `updateChatRoomMemberRole`); if present and same role, return as-is; if
absent, save `ChatRoomMember(role)`, save `SystemChatMessage(MEMBER_JOINED)`, publish
`ChatRoomMemberAddedEvent` + `ChatMessageSentEvent` after commit (same as `addChatRoomMember` minus the
auth/follow checks). `removeSyncedMember`: if present, delete + `MEMBER_LEFT` message +
`ChatRoomMemberRemovedEvent` + `ChatMessageSentEvent`; if absent, return. Both `@Transactional`. The
existing private `createMemberSystemMessage` and event construction are extracted into private helpers
shared with the manual paths **only where the extraction is a pure move** (no behavior change to
`addChatRoomMember` / `removeChatRoomMember`).

#### `LeagueChatRoomSyncListener` (`league/listener/`)

Two `@ApplicationModuleListener` handlers (`LeagueMembershipChangedEvent`, `GroupMembershipChangedEvent`):

1. `chatRoomId = lookup.getChatRoomId(aggregateId)`; if `null`, `log.warn` and return (aggregate gone
   between commit and delivery — nothing to sync).
2. For every user id in `added` ∪ `removedUserIds` ∪ `roleChanges`, **re-read the current membership**
   (`findByLeagueIdAndUserIdAndDepartedAtIsNull` / `findByGroupIdAndUserIdAndDepartedAtIsNull`) and
   mirror *that*, not the event's payload:
   - active membership exists → `syncMember(chatRoomId, userId, toChatRole(membership.getRole()))`;
   - no active membership → `removeSyncedMember(chatRoomId, userId)`.
   The event is only the trigger; the DB is the source of truth. Async deliveries have no ordering
   guarantee, so a remove-then-re-add pair whose deliveries land reversed still converges to the final
   state (design review S2). The fan-out listener (§2.5) deliberately does **not** do this — §3.1.

`toChatRole`: `ADMIN → ChatRoomRole.ADMIN`, `MEMBER → ChatRoomRole.MEMBER`. League-owned rooms never
use `OWNER` (requirements §3.3, §3.9). The creator seeded by `createLeagueChatRoom` as ADMIN is
re-delivered in `createLeague`'s event as `added=[creator ADMIN]` → `syncMember` finds the row with the
same role → no-op. No ordering is assumed between the two listeners on the same event; each has its own
`event_publication` row and transaction.

### 2.7 Invitation events (`league/shared/event/`, new records) + publish sites

```java
record InvitationSentEvent(Long invitationId, OwnerType ownerType, Long ownerId, Long inviteeUserId /*nullable*/, Long invitedById)
record InvitationAcceptedEvent(Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long acceptedByUserId)
record InvitationDeclinedEvent(Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long declinedByUserId)
record InviteLinkRedeemedEvent(Long inviteLinkId, OwnerType ownerType, Long ownerId, Long createdById, Long redeemedByUserId)
```

- `InvitationServiceImpl` gains an `ApplicationEventPublisher` constructor dependency. `sendInvitations`
  publishes one `InvitationSentEvent` per persisted invitation (after the save loop; **not** for skipped
  duplicates and **not** on `resendInvitation` — requirements #1 is "received", resend is a reminder
  with no in-app row). `acceptInvitation` / `declineInvitation` publish after `save`.
- `InviteLinkServiceImpl.redeemInviteLink` publishes `InviteLinkRedeemedEvent` only on the
  `alreadyMember=false` path (the early-return no-op publishes nothing — requirements Q4).
- `revokeInvitation`, `resendInvitation`, `createInviteLink`, `revokeInviteLink` publish nothing (no §8
  row; `InvitationRevokedEvent` / `InviteLinkCreatedEvent` / `InviteLinkRevokedEvent` from requirements
  §6 are **not** created — no consumer, PR 8/9/10 drop precedent).

### 2.8 `reportGameIssue` mutation + service hardening

**Schema** — `src/main/resources/graphql/league/game-issue.graphqls` (new):

```graphql
enum GameIssueConcernType { INCORRECT_SCORE, INCORRECT_SCHEDULE, INCORRECT_ROSTER, CONDUCT, OTHER }
input ReportGameIssueInput { gameId: ID!, concernType: GameIssueConcernType!, note: String }
type ReportGameIssueResponse { gameId: ID! }
union ReportGameIssueResult = ReportGameIssueResponse | GameNotFoundError | RateLimitError
extend type Mutation { reportGameIssue(input: ReportGameIssueInput!): ReportGameIssueResult! }
```

`note` is validated with `@Size(max = 1000)` on the input DTO field and `@Argument @Valid` on the
controller parameter (Bean Validation precedent: `ReadNotificationsInputGraphQLDto` `@Size(max = 50)` +
`GameController` `@Argument @Valid`; without `@Valid` the annotation never fires).

**Java:**
- `GameIssueConcernType` enum in `league/shared/domain`; `ReportGameIssueRequest` changes
  `String concernType` → `GameIssueConcernType concernType`. No controller calls the service yet; the
  existing `GameIssueReportServiceImplTest` constructs the impl, the request and calls
  `reportGameIssue(request, 42L)` — **it is rewritten** for the new constructor, enum and principal.
  `GameIssueReportedEvent` becomes
  `(Long gameId, Long leagueId /*nullable*/, Long groupId /*nullable*/, Long reporterUserId, GameIssueConcernType concernType, String note)`.
- `GameIssueReportService.reportGameIssue(ReportGameIssueRequest, PlaygroundPrincipal)` (principal
  replaces the bare `Long reporterId`; `getGameStrict` needs it):
  1. `Game game = gameService.getGameStrict(gameId, principal)` → core `ResourceNotFoundException` when
     the game is missing **or** not readable by the caller (Cerbos READ inside `getGame`). The controller
     maps **that** exception to `GameNotFoundError` (`common.controller.dto.error.GameNotFoundError(message, gameId)`).
     Note the existing league controllers catch the league-side `GameNotFoundException`
     (`GameResultController`) — different exception; do not copy that catch.
  2. `rateLimiter.tryConsumeOrThrow("reportGameIssue:" + principal.id(), 1)` — **per reporter**, as
     design §13 specifies (was per game+reporter).
  3. Publish `GameIssueReportedEvent(game.getId(), game.getLeagueId(), game.getGroupId(), principal.id(), concernType, note)`.
  No Cerbos policy: any user who can read the game may report (requirements Q2: admins follow the normal
  flow). No persistence (unchanged — the notification *is* the record in v1).
- `GameIssueController` (`league/shared/controller/`) + `ReportGameIssueInputGraphQLDtoToReportGameIssueRequest`
  converter + `ReportGameIssueResponse` DTO, `@PreAuthorize("isAuthenticated()")`, catches
  `ResourceNotFoundException` → `GameNotFoundError`, `RateLimitException` → `RateLimitError.from(e)`.

### 2.9 Repository additions (derived queries only)

- `LeagueMembershipRepository`: `List<LeagueMembership> findByLeagueIdAndDepartedAtIsNull(Long leagueId)`;
  `List<LeagueMembership> findByLeagueIdAndRoleAndDepartedAtIsNull(Long leagueId, LeagueRole role)`.
- `GroupMembershipRepository`: `List<GroupMembership> findByGroupIdAndRoleAndDepartedAtIsNull(Long groupId, GroupRole role)`.
- `GameMemberRepository` (core): `List<GameMember> findByGameId(Long gameId)` — overload of the existing
  `Window` finder.

### 2.10 Membership events gain an actor

`LeagueMembershipChangedEvent` / `GroupMembershipChangedEvent` gain a trailing
`Long actorUserId` (nullable). Publish sites set it: `createLeague` / `createGroup` → creator id;
`createOrReactivate(…, addedById)` → the `addedById` it already receives (invitation accept and link
redeem pass the inviter / link creator — the new member is **not** the actor, so #5 is delivered on
accept; `addMember` passes the admin); `removeMember` / `removeGroupMember` → principal; `leaveLeague` /
`leaveGroup` → principal (== removed user → #6 suppressed by the actor rule); `changeRole` → principal.
Existing tests asserting on these records are updated for the extra field.

---

## 3. Critical correctness rules

### 3.1 Actor exclusion is the only suppression rule
Every handler removes exactly one id (the actor) and nothing else. No "is the recipient still a
member" re-check: the event is the fact. Specifically #6 is delivered to a user who was just removed —
that is the point of the notification.

### 3.2 Listeners are after-commit, async, REQUIRES_NEW, and idempotent per delivery
`@ApplicationModuleListener` with the JPA publication registry: a failing handler leaves an incomplete
`event_publication` row; Modulith does not auto-retry in this project's configuration (no
`spring.modulith.republish-outstanding-events-on-restart`). Handlers therefore **never throw for
missing data** — a `null` chat room id, an empty roster, a deleted game → `log.warn` / empty result and
return. Only infrastructure failures (DB down) propagate.

### 3.3 Chat sync mirrors current membership; manual moderation is an accepted divergence
`syncMember` sets the role to the *current membership's* role regardless of the chat row's current
role (§2.6 step 2). Role changes have no competing writer: `promote` / `demote` / `transfer` on
`chat_room.yaml` are OWNER-only and league rooms have no OWNER.

**Add / remove / leave do have competing writers, by design.** `chat_room.yaml` grants `add` and
`remove` to room ADMINs and `leave` to any member, and `ChatRoomServiceImpl` rejects only
`DirectMessageChatRoom` on those paths. Requirements Q11 relies on exactly this: "chat moderation
inherits from `notification` (`removeChatRoomMember`, `updateChatRoomMemberRole`); no mute concept —
use remove-and-re-add." So a league ADMIN may remove (mute) a league member from the room, re-add them,
and a member may leave the room while staying in the league. The design review suggested rejecting
these on league rooms; **overturned** to honour Q11. Consequence: the chat room is
"membership-driven baseline + manual moderation overrides", and the next membership event for that user
(promote / demote / re-add) re-applies the baseline via `syncMember`. Recorded in §7.

### 3.3.1 Membership-state re-read is scoped to the sync listener
The sync listener consults the DB because it maintains a *mirror*; the fan-out listener (§3.1) does
not, because it reports a *fact that happened*. Do not "harmonise" the two.

### 3.4 No principal in listeners
Neither listener takes or fabricates a `PlaygroundPrincipal`. `ChatRoomService.syncMember` /
`removeSyncedMember` are principal-free by contract (javadoc states authorization was enforced upstream).
The system principal (`SecurityUtil.getSystemUser()`) is **not** used — the chat methods do not need
Cerbos and recipient math is repository-only.

### 3.5 Token maps are the persisted contract
Keys in §2.3 are read back by the converter forever. Values are `Long` ids, enum `name()` strings, or
ISO strings — never entity references, never nested maps.

### 3.6 No Flyway, no Cerbos
`notification.template` has no CHECK constraint. `reportGameIssue` relies on the game read check,
not a policy. Confirmed: zero migration or policy edits in this PR.

---

## 4. Flows

### 4.1 Invitation accept → chat member + two notifications
`acceptInvitation` (tx A): facade `createOrReactivate(leagueId, invitee, role, invitedById)` publishes
`LeagueMembershipChangedEvent(added=[invitee], actor=invitedById)`; the service then publishes
`InvitationAcceptedEvent`. After commit: chat-sync listener → `syncMember(room, invitee, MEMBER)`;
fan-out listener → `LEAGUE_MEMBER_ADDED` to invitee (actor is the inviter, so not suppressed) and
`INVITATION_ACCEPTED` to inviter.

### 4.2 Promote to admin
`changeRole` publishes `roleChanges=[(user, ADMIN)], actor=principal`. Chat sync → `syncMember(room,
user, ADMIN)` updates the row. Fan-out → nothing (no §8 row for role changes).

### 4.3 Report result → #16
`doReport` publishes `GameResultReportedEvent(gameId, …, reportedById)`. Fan-out: `gameCaptains(gameId)`
minus reporter → `GAME_RESULT_REPORTED` with `{gameId, reporterId}`.

### 4.4 Confirm result → #17
`gameRosters ∪ leagueAdmins` minus confirmer → `GAME_RESULT_CONFIRMED` with `{gameId, confirmerId}`.

### 4.5 `reportGameIssue` → #15
Controller → service (`getGameStrict`, rate limit, publish). Fan-out: (`leagueAdmins(leagueId)` or
`groupAdmins(groupId)`) ∪ `gameManagers(gameId)` minus reporter → `GAME_ISSUE_REPORTED` with
`{gameId, reporterId, concernType, note?}`.

### 4.6 Waitlist promotion → #14
`WaitlistPromotedEvent(seriesId, date, userId, gameId?)` → `RSVP_WAITLIST_PROMOTED` to `userId` with
`{seriesId, occurrenceDate, gameId?}`.

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Commit | Content |
|---|---|---|
| **A** | `docs(leagues): PR 11 spec` | this file |
| **B** | `feat(notification): export service.dto; ChatRoomService sync methods` | §2.1 named interface, §2.6 service methods + unit tests (`ChatRoomServiceImplTest` additions) |
| **C** | `feat(leagues): invitation events + membership actor` | §2.7 records + publish sites, §2.10 actor field, §2.9 finders, existing unit-test updates, repository tests for the new finders |
| **D** | `feat(leagues): reportGameIssue mutation + GameIssueConcernType` | §2.8 schema, enum, service hardening, controller, converter, **rewrite** `GameIssueReportServiceImplTest`, new `GameIssueControllerGraphQlTest` |
| **E** | `feat(notification): 17 league NotificationTemplates + GraphQL types` | §2.2–§2.4: enum, schema file, DTOs, converter arms (+ helper), type-resolver arms (+ follow-request fix), `LeagueNotificationController` batch resolvers, converter unit test, `LeagueNotificationControllerGraphQlTest` |
| **F** | `feat(leagues): LeagueNotificationFanoutListener + NotificationRecipients` | §2.5 + `NotificationRecipientsTest`, `LeagueNotificationFanoutListenerTest` |
| **G** | `feat(leagues): LeagueChatRoomSyncListener` | §2.6 listener + `LeagueChatRoomSyncListenerTest` |
| **H** | `test(leagues): PR 11 integration tests + finalize spec` | `LeagueNotificationIntegrationTest`, `LeagueChatSyncIntegrationTest`, §9 of this doc, PR description draft |

`ModularityTests.verifyModularity` (`src/test/java/com/wilton/playground/ModularityTests.java`) runs in
every step from B on.

---

## 6. Testing

**Unit (Mockito, `openMocks` + manual construction, `@Nested`):**
- `NotificationRecipientsTest` — rosters union, captains via source team (null captain / null
  sourceTeamId skipped), league members/admins, group admins, game managers, dedup.
- `LeagueNotificationFanoutListenerTest` — per handler: correct template, correct `tokenMap`, actor
  removed, empty recipients ⇒ no publish, nullable fields (`gameId` on #14, `actorId` on #5/#6,
  `note` on #15) handled; invitation-sent to email-only invitee publishes nothing.
- `LeagueChatRoomSyncListenerTest` — role mapping, null chat-room id ⇒ warn + no calls, membership
  re-read drives the call (event says `added` but membership is departed ⇒ `removeSyncedMember`; event
  says `removed` but an active membership exists ⇒ `syncMember`), roleChanges ⇒ `syncMember` with the
  DB role.
- `ChatRoomServiceImplTest` additions — `syncMember` create / same-role no-op / role update (no events
  on update) / non-league room rejected; `removeSyncedMember` present / absent.
- `GameIssueReportServiceImplTest` (**rewritten**) — missing / unreadable game ⇒
  `ResourceNotFoundException` before the rate limit is consumed; rate-limit key per reporter; event shape
  incl. `leagueId` / `groupId` passthrough.
- `NotificationToNotificationGraphQLDtoTest` additions — one case per new template incl. nullable keys.
- Existing tests touched by §2.10 (`LeagueMembershipServiceImplTest`, `GroupMembershipServiceImplTest`,
  `LeagueServiceImplTest`, `GroupServiceImplTest`) assert the actor.

**Repository (`@DataJpaTest`):** the three new `List` finders.

**GraphQL controller (`@GraphQlTest`):**
- `GameIssueControllerGraphQlTest` — success, `GameNotFoundError`, `RateLimitError`, unauthenticated.
- `LeagueNotificationControllerGraphQlTest` — `@GraphQlTest({NotificationController.class,
  LeagueNotificationController.class})` (the `notifications` query lives on `NotificationController`),
  mirroring `NotificationControllerGraphQlTest`'s `@MockitoBean` set plus the league collaborators;
  `NotificationService` stubbed to return `Notification` entities with the right `template` /
  `tokenMap`. Asserts each new type's fields resolve via the batch mappings, nullable links resolve to
  `null`, enum-typed fields serialise from the `String` payload.

**Integration (`@SpringBootTest`, real Cerbos, Awaitility):**
- `LeagueChatSyncIntegrationTest`: create league → invite → accept ⇒ `chat_room_member(MEMBER)` row;
  promote ⇒ role ADMIN; demote ⇒ MEMBER; `removeLeagueMember` ⇒ row gone; `leaveLeague` ⇒ row gone;
  group mirror for add + remove.
- `LeagueNotificationIntegrationTest`: #2 inviter notified on accept and #5 invitee notified;
  #16 only the opposing captain (reporter is a captain) and both captains (admin reports);
  #17 rosters ∪ admins, deduped, confirmer excluded; #15 via the new mutation reaches league admins +
  a game EDITOR who is **not** a league admin (a league-scheduled game's only `GameMember` is the
  scheduling admin as OWNER, so the test adds a non-admin editor through core's game-member mutation
  before reporting), not the reporter; #14 on a waitlist promotion; #6 on remove but **not** on leave;
  `notifications` query returns the typed rows with resolved links.
- Both integration classes assert `event_publication` has no incomplete rows at the end of each
  scenario: `AbstractIntegrationTest.cleanup()` drains for at most 5 s and then truncates anyway, so a
  throwing handler would otherwise pass silently at a 5 s cost.

**Acceptance (plan §PR 11, restated against real APIs):**
- [x] create League → invite → accept ⇒ `ChatRoomMember` row with role matching the membership.
- [x] promote/demote ⇒ `ChatRoomMember.role` updated (eventually, after-commit listener).
- [x] notification delivery verified via `notification` table assertions through the GraphQL
  `notifications` query (no email in scope).

---

## 7. Deferred / out of scope (recorded for the next round)

- **Email for email-only invitees (plan Gap 7).** `EmailTemplate` stays empty; no frontend base-URL
  property exists. An email-only `Invitation` produces no notification at all in v1 — the invitee learns
  via the shared link. Follow-up: `EmailTemplate.LEAGUE_INVITATION`, Thymeleaf templates,
  `playground.frontend.base-url`, publish `SendEmailRequest` from the `InvitationSentEvent` handler.
- **#12 `GAME_SERIES_OCCURRENCE_UPCOMING`, #13 `PRE_GAME_REMINDER`** — templates + types + publisher
  land together in PR 12.
- **Dispute notification** — not in requirements §8. `GameResultDisputedEvent` javadoc is corrected to
  "no v1 consumer".
- **Role-change notification** (promote/demote) — not in §8; `roleChanges` only drives chat sync.
- **`InvitationRevokedEvent`, `InviteLinkCreatedEvent`, `InviteLinkRevokedEvent`** (requirements §6) —
  not created; no consumer.
- **Reconciliation sweep for failed chat sync** (design §5.2) — PR 12 Quartz candidate; not here.
- **Manual chat moderation on league/group rooms diverging from membership** (§3.3) — accepted per
  requirements Q11; a moderator-removed member is re-added by the next membership event for that user.
  Any stronger guarantee ("room == membership always") is a product change, not a bug.
- **`GameStartedNotification.game: Game!`** (pre-existing) carries the same non-null hazard §2.3
  describes; not touched here.
- **Notification preferences / opt-out** — global, out of v1.

### 7.1 Requirement amendments this spec implies (record in requirements.md with the docs commit)
- §4.12: `GameIssueConcernType` values fixed as `INCORRECT_SCORE, INCORRECT_SCHEDULE, INCORRECT_ROSTER,
  CONDUCT, OTHER`; result union `ReportGameIssueResponse | GameNotFoundError | RateLimitError`.
- §8 #15: "Game scorekeeper" = game `OWNER` + `EDITOR` members.
- §8 #16: "opposing team's captain" = all captains of the game's teams minus the reporter.
- §8: universal rule — the actor of an event never receives the notification it caused.
- §8 #1: email channel deferred (see §7).
- §6: membership-changed events carry `actorUserId`; invitation events are the four in §2.7.

---

## 8. Decisions (user-approved 2026-10-14; nothing open)

1. **#15 wired fully** — mutation added; scorekeeper = game OWNER + EDITOR members.
2. **#1 in-app only** — email deferred to a follow-up.
3. **#12 / #13 deferred to PR 12.**
4. **One GraphQL object type per template** (existing convention; most correct typing) over a generic
   `LeagueNotification` or grouped shapes.
5. **Both listeners in `league.listener`** (dependency direction forces it; design §9.3 placement
   overturned).
6. **Follow-request type-resolver bug fixed in passing** (same switch).
7. **Actor-exclusion rule** applied uniformly; membership events gain `actorUserId`.
8. **Manual chat moderation on league rooms stays allowed** (requirements Q11); design-review S1's
   rejection overturned. Sync listener re-reads membership state (S2) so deliveries converge.
9. **`season` / `game` links nullable** (hard-deletable / Cerbos-filtered); `game` resolved through the
   filtered `gameService.getGames`, league aggregates unfiltered.

---

## 9. Implementation notes — deviations from the spec

Progress (commits on `0102-leagues/pr-11-notifications`): A `d9b0feb` spec · B `a62b9fa` service.dto
export + ChatRoomService sync methods · C `8a3b792` invitation events + membership actor + finders ·
D `80bc25d` reportGameIssue · E `75093cf` 17 templates + GraphQL types + LeagueNotificationController ·
F `09cb027` fan-out listener + NotificationRecipients · G `13b2f83` chat sync listener ·
H integration tests + requirements amendments (§7.1) + PR description.

1. **Unreadable game in `reportGameIssue` (step D).** §2.8 assumed `getGameStrict` throws
   `ResourceNotFoundException` for an unreadable game. It does not: the Cerbos READ check inside
   `getGame` throws `AccessDeniedException`. The controller maps **both** to `GameNotFoundError` so a
   caller cannot probe for private games; the service javadoc documents both exceptions.
2. **No dedicated repository tests for two finders (step C).**
   `GroupMembershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull` and
   `GameMemberRepository.findByGameId(Long)` have no `@DataJpaTest` of their own. Derived-query names
   are validated when any `@DataJpaTest` context starts (it did, green), and step H's integration tests
   exercise both. `LeagueMembershipRepository`'s two list finders do have tests.
3. **Mutation check on `@Valid` (step D).** Removing `@Valid` from `reportGameIssue` turns the
   1000-character note test red, confirming the test guards the annotation rather than passing on an
   unrelated GraphQL error.
4. **One publish per membership event (step F).** A membership event carrying both `added` and
   `removedUserIds` produces one `notificationPublisher.publish(List)` call with both templates' rows,
   rather than one call per template. No behavior difference; keeps "one publish per handler".
5. **Integration tests wait for the publication drain instead of a notification count (step H).**
   §6 implied `awaitNotificationCount`. The tests instead wait until `event_publication` has no
   incomplete rows (FAILED included) and then assert. This proves a listener didn't throw, and it makes
   "X was *not* notified" assertions meaningful because nothing is still in flight. Mutation check:
   disabling actor removal turns 3 of the 6 notification scenarios red.
6. **Extra integration coverage (step H).** #8 (`GameScheduled` reaches both rosters, not the
   scheduling admin) and the group variant of #5 were asserted in passing. #7, #9–#11 and #3 / #4 are
   unit-tested only.
7. **Stale javadoc corrected.** `LeagueChatRoomLookup` / `GroupChatRoomLookup` said "used by the
   notification module … lands in PR 11". They now name `LeagueChatRoomSyncListener` as the consumer.
