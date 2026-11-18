# A2b-2 plan review — design seat (API / module boundaries / events / authorization / product fit)

**Plan:** `plan-A2b2.md` · **Backend:** `main` @ `9a354b5d` · **Client:** `main` @ `6c2f291` · **Reviewer seat:** `design` (+ `graphql-best-practice`, `springboot-patterns`, `cerbos-patterns` as criteria) · **Mode:** read-only, no test runs. Locking, SQL plans and race mechanics belong to the database reviewer. Where a locking choice has a design consequence, it is noted here.

Prefixes as in the plan: `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `W:` = client repo root.

## Summary

The plan is sound and can go to implementation after one plan edit. Its spine holds:
- **One silent cancel, owned by core.** It is an internal, ungated `GameLifecycleService` method that shares `cancelGame`'s state change and pushes to `gameEvents` without the application event. Precedent: `finalizeForConfirmedResult`.
- **The archive drives it from the league side.** The ids come from a scalar query after the league flush. Nothing new crosses a Modulith edge: `league` already depends on `core :: service` and `core :: repository`.
- **Members are told once, after commit,** through the existing fan-out listener. A rollback tells nobody.
- **The preview is a nullable, admin-only `League` field.** It reuses the `archive` action, so Cerbos is unchanged.

I re-derived every consumer of the cancel path. The only consumers of `GameCancelledEvent` are the league fan-out and the `gameEvents` sink and converter. There are no caches, no search index, no externalisation and no entity listeners other than auditing. So what subscribers and feeds see after an archive is exactly what they see after a hand cancel. The one difference is the intended one: no `GAME_CANCELLED` notification.

The client claim "schema sync only, unmodified client keeps working" is true. The client has no league pages at all, no call to any archive mutation, and a generic fallback for every unknown notification type.

**Before Task 2 starts:** the PD-1 switch point is not one place. Flipping it as written would double-count the preview and leave three SDL docs wrong (DS-I1).

No Critical findings. 1 Important, 9 Minor.

Spot-checks run (read-only, on `main`):
- **Consumers of the cancel event.**
  - `grep -rn "GameCancelledEvent" src/main/java` hits only the core event, publisher, converter and DTO, `GraphQLConfig.java:219-220` and `LeagueNotificationFanoutListener.java:179` ✓ (F4).
  - Listener classes in `src/main`: 9 files, none taking `GameSubscriptionEvent` or `Object` ✓.
  - `@Cacheable` / `@CacheEvict` / `CacheManager`: none. `Externalized`: none. `@DomainEvents` / `AbstractAggregateRoot`: none. The only `@EntityListeners` is auditing (`J:common/domain/AbstractAuditingEntity.java:15`) ✓.
- **The iCal feed is uncached.** It sends `CacheControl.noStore()` (`J:league/ical/controller/IcalFeedController.java:57`) and reads live rows (`IcalFeedServiceImpl.java:155-156, 300-323`) ✓ (F6).
- **Who calls `archiveLeague`.** No client code calls `archiveLeague` / `archiveGroup` / `archiveOrganization` (grep over `W:src W:__tests__ W:tests`) ✓.
- **Client notifications.** The client renders 5 core types. Everything else gets `FALLBACK_CONTENT`: `templateKey: null`, `href: null`, text "You have a new notification" (`W:src/components/notification/notification-item.tsx:32-36, 84-93`; `W:src/lib/types/notification.ts:65-80`; `W:messages/en.json:878-880`) ✓ (F20).
- **The client has no league UI.** No `currentSeason`, `seasons` or `standings` reference in `W:src`, and no league route under `W:src/app/[locale]/` ✓. So completing seasons (PD-3) changes nothing a user can see in today's client.
- **Templates are referenced only where the plan says.** `NotificationTemplate` appears only in the converter, the fan-out listener, the reminder jobs and the core and user listeners. No test enumerates `NotificationTemplate.values()` ✓ (F13–F14).
- **No constructor cycle from the new dependencies.** Nothing in core injects `LeagueService` / `GroupService`. `GameLifecycleServiceImpl`'s graph reaches league only through `GameResultFinalizationHook` (repositories and `GameOutcomeService`) and `LeaguePrincipalAttributeContributor` (repositories). So `LeagueServiceImpl` / `GroupServiceImpl → GameLifecycleService` adds no cycle. A cycle would surface at context start in Task 3's RED anyway.

---

## Critical

None.

---

## Important

### DS-I1 — PD-1's switch point is not one place: flipping it double-counts the preview and leaves three docs wrong
- **Plan:**
  - D1 "PD-1 switch point: the constant `GameResultRepository.UPCOMING_WITHOUT_RESULT` … Removing its `not exists` term cancels those games too" (line 66).
  - PO-A2b2-7 "Cancel it too: delete one condition" (line 276).
  - D6 `resultsAwaitingConfirmation` "includes future reported games (PD-1)" (line 209).
  - Task 2's SQL (lines 452-454).
  - Self-review "each with its switch point" (line 929).
- **Evidence:**
  - Task 2's count query puts the constant in the `upcomingToCancel` filter. Separately, `awaitingConfirmation` counts `r.confirmed_at is null and g.game_status in ('SCHEDULED','IN_PROGRESS','COMPLETE')`, with no start-date term (plan lines 452-454).
  - With the `not exists` term deleted, a future SCHEDULED game with an unconfirmed row matches **both** filters. The admin's summary would then say "1 upcoming game will be cancelled" and also "1 result is waiting for confirmation" for the same game.
  - Three SDL docs hard-code PD-1's current answer and would become false:
    - `upcomingGamesToCancel` "with no reported result" (line 190);
    - the `archiveLeague` doc "upcoming games with a reported result are left as they are" (line 507);
    - `LeagueArchivedNotification`'s type doc "its upcoming games were cancelled" (line 148). That last one is also slightly false today, under PD-1.
  - The constant's name and Javadoc ("no result reported (PD-1)") would also no longer describe it.
  - Test fallout is real but expected: Task 3's `reportInFlight_onAnUpcomingGame_…gameStaysScheduled`, the `books()` assertions on `upcomingReported`, and Task 2's fixture C.
- **Why it matters:**
  - The brief asks for each default to be "a single, named switch point … flipped without replanning". The product owner is likely to answer PD-1, because the product text says future games are "Cancelled" with no exception (`a2-product-recommendations.md:115`).
  - An implementer who follows the plan's one-line instruction ships a preview that over-reports and docs that contradict behaviour.
- **Change (smallest):**
  1. **Split the constant by role.** `UPCOMING = "g.game_status = 'SCHEDULED' and g.start_date > :now"` and `ARCHIVE_CANCELS = UPCOMING + " and not exists (…)"`. The PD-1 flip is then `ARCHIVE_CANCELS = UPCOMING`. Name it for what it selects, not for PD-1's current answer.
  2. **Define `awaitingConfirmation` as** "an unconfirmed row on a reportable status **and not (`ARCHIVE_CANCELS`)**". The buckets then stay disjoint under either answer, and the preview needs no edit on a flip.
  3. **List the flip set in PO-A2b2-7's "Where" cell:** the constant, the three SDL sentences, and the four tests named above. Better still, write the SDL sentences so they do not restate PD-1. For example, `upcomingGamesToCancel` "SCHEDULED games starting after now that archiving cancels", with the PD-1 exception stated once, in `archiveLeague`'s doc.
  4. **Add one Task 2 test.** `countArchivePreview_bucketsAreDisjoint`: no game id is counted in both `upcomingToCancel` and `awaitingConfirmation`. Assert it on fixture C, so the property survives a flip.

---

## Minor

### DS-M1 — Name the preview's count fields `…Count`; the plan's own Later 1 needs the bare names for connections
- **Plan:** D6 `upcomingGamesToCancel: Int!`, `resultsAwaitingConfirmation: Int!`, `pastGamesWithoutResult: Int!`, `activeSeasons: Int!` (lines 189-198). Later 1 plans "three `GameConnection` fields on `LeagueArchivePreview`" because "the connections are additive" (line 898). D7 and D5 use `cancelledGameCount`.
- **Evidence:** the natural names for Later 1's connections are exactly the names these `Int`s take. `activeSeasons` reads as a list. The two other new count fields in this PR use the `…Count` suffix (`ArchiveLeagueResponse.cancelledGameCount`, `LeagueArchivedNotification.cancelledGameCount`).
- **Why it matters:** "adding them later breaks nothing" is true only if Later 1 accepts second-best names such as `upcomingGamesToCancelConnection`. Nothing consumes the API yet (`graphql-best-practice` SKILL "No breaking-change anxiety"), so a later rename is cheap. But the names cost nothing to get right now.
- **Change:** use `gamesToCancelCount`, `unconfirmedResultCount`, `unreportedPastGameCount`, `activeSeasonCount` (or any consistent `…Count` set), in the SDL, the records and the tests. Leave the bare nouns for Later 1's connections.

### DS-M2 — State plainly that members will see "You have a new notification", with no link and no count, until league UI exists
- **Plan:** the Goal says "Every member gets one 'this league was archived' notification. It says how many upcoming games were cancelled" (lines 9-10). PO-A2b2-5 says the same. The W-A2b-2 section and Later 2 defer rendering.
- **Evidence:** the fallback content has `href: null` and generic copy (`W:src/components/notification/notification-item.tsx:32-36, 88-90`). The client has no league route to link to (spot-check above).
- **Why it matters:**
  - Deferring is right: there is nothing to link to, and every league notification is generic today. `GAME_CANCELLED` was too, so going from N generic notifications to one is no regression.
  - But the product-owner-facing text promises copy that no user will see. The product's stated benefit of option B, "tells members why the chat went quiet" (`a2-product-recommendations.md:143`), is not delivered in this PR.
- **Change:** in the Goal and PO-A2b2-5, add "In today's app it appears as the generic 'You have a new notification', with no link; its wording ships with the league screens (Later 2)." Put the same line in the PR's client-visible table (line 260 already half says it).

### DS-M3 — PD-2's "one line" for adding organization admins is not one line
- **Plan:** D5 "To add org admins, union in their ids" (line 174); PO-A2b2-8 "one line in the listener" (line 277).
- **Evidence:** `NotificationRecipients` has `leagueMembers`, `leagueAdmins`, `groupMembers`, `groupAdmins`, `gameRosters`, `gameCaptains` and `gameManagers`, but no org-admin query (`J:league/shared/service/NotificationRecipients.java:52-104`). The event carries no `organizationId` (`J:league/competition/event/LeagueArchivedEvent.java:3`).
- **Change:** say "Include the archiver: pass `null` as the actor (one line). Add organization admins: a new `NotificationRecipients.organizationAdminsOfLeague(leagueId)` (league → org lookup + `OrganizationAdminRepository`), its test, and a union in the handler."

### DS-M4 — The preview silently omits a reported-but-unconfirmed result on an owner-finalized game
- **Plan:** D6's "A game can fall in none of the buckets" list (line 212) and the `resultsAwaitingConfirmation` definition (line 209).
- **Evidence:**
  - Core `finalizeGameResults` moves COMPLETE → FINALIZED with no league check (`J:core/service/impl/GameLifecycleServiceImpl.java:117-128`; `J:common/shared/GameStatus.java:31-36`). No `GameFinalizationHook` runs on finalize: the interface has only `beforeUnfinalize` (`J:core/service/GameFinalizationHook.java`). So a COMPLETE game with an unconfirmed report can become FINALIZED and keep its unconfirmed row.
  - `canConfirm` excludes FINALIZED (`J:league/competition/service/GameResultStateRules.java:21-23`), so it is not "awaiting". It has a row, so it is not "without result" either. It never counts in standings (`GameResultRepository.java:25-40`).
- **Why it matters:** the product summary's purpose is "won't count in the final standings unless you confirm them first" (`a2-product-recommendations.md:106`). This result won't count, and the admin is not told. The admin can recover it only by unfinalizing, which clears nothing here, and then confirming.
- **Change:** add it to line 212's list explicitly. Extend Q2 to cover it, so the product owner decides whether it belongs in "waiting for confirmation". Recommendation: count it there, since an admin can unfinalize and confirm. Add a fixture row (FINALIZED −1d, unconfirmed row) to Task 2.

### DS-M5 — Docs that the change makes stale but the plan does not touch
- **`GameCancelledEvent` Javadoc.** It says "Pushed on `gameEvents` and consumed as an application event by the league notification fan-out" (`J:core/service/dto/event/GameCancelledEvent.java:5-8`). After Task 1, an archive's cancels are pushed only. Add: "An owner archive's cancels are pushed without the application event (`GameEventPublisher.pushAfterCommit`), so they notify nobody per game."
- **`GameEventPublisher.publishAfterCommit` Javadoc** (`J:core/service/GameEventPublisher.java:11-16`). Say it is `publishEvent` + `pushAfterCommit`.
- **`SeasonStatus.COMPLETED` doc.** It says "An admin can reopen it with `setSeasonStatus(ACTIVE)` while `endDate` is unset or not yet passed" (`G:league/season.graphqls:13-17`). That is false for an archive-completed season, which is refused since A2b-1. Task 4's added clause should also say "(not once the League is archived)".
- **`archivedBy` doc** "Null for a system-driven archive" (plan line 156). No system-driven archive exists: `archiveLeague` always has a principal (`LeagueServiceImpl.java:225-242`). `BatchUserResolver` returns null when the viewer cannot read that user (`J:league/competition/controller/BatchUserResolver.java:38-52`). Write "Null when you can no longer see that user."
- **Numbering.** The new SDL type should follow the file's numbering (`"""#6 — …"""`, `G:league/notification.graphqls:83`), with the next free number, or say why not.

### DS-M6 — `pushAfterCommit` naming against the publisher's existing vocabulary
- **Plan:** D2 and Task 1 add `GameEventPublisher.pushAfterCommit` (lines 78, 393).
- **Evidence:** in this interface, `publish(event)` already means "emit to the sink now", and `publishAfterCommit` means "application event + sink after commit" (`J:core/service/GameEventPublisher.java:9-16`; `GameEventPublisherImpl.java:32-49`). A third verb ("push") for the sink makes the vocabulary three-way.
- **Change (optional):** `publishToSubscribersAfterCommit`, or keep `pushAfterCommit` and have its Javadoc say "the after-commit half of `publishAfterCommit`; the same sink as `publish`". It is not worth a fix round. Decide at Task 1's review.

### DS-M7 — `cancelForOwnerArchive` is a public, unauthorised cancel on core's exposed `service` interface
- **Evidence:** `core :: service` is a `@NamedInterface` (`J:core/service/package-info.java:1`). `league` may depend on it (`J:league/package-info.java:3-25`). The precedent methods `finalizeForConfirmedResult` / `unfinalizeForVoidedResult` are equally open and guarded only by Javadoc (`J:core/service/GameLifecycleService.java:16-30`).
- **Why it matters:** this is the first such method that can change many games at once. Today only `league` sees `core :: service`, so the exposure equals the precedent's.
- **Change:** none to the design. Keep the ready-gate grep (line 834). Have the Javadoc name the one legitimate precondition: "the caller holds the owner row lock and has authorised `archive` on the owner". Later 3 already carries "gate core entry points only".

### DS-M8 — The archive notification's copy target is ambiguous: its count is league-wide
- **Plan:** D5 `cancelledGameCount` "league-wide. 0 when there were none" (line 158). Review Focus 9.
- **Evidence:** recipients are every current member (`NotificationRecipients.java:75-79`). A member on no cancelled game still reads "N upcoming games were cancelled".
- **Change:** none to the schema; the field doc already says "league-wide". Add a note to Later 2 that the copy should read as league-wide ("N upcoming games in <league> were cancelled"), not "your N games". Then the count is right for every recipient.

### DS-M9 — Task 3 is three checkpoints' worth of review
- **Plan:** Task 3 contains:
  - the service and controller signature change, the SDL doc, and the DTO;
  - the `books()` fixture and 9 integration tests;
  - 6 race rows and 2 harness constants;
  - the F21c fixture move;
  - 5 mutation checks.
- **Why it matters:** the house rule is implementer → simplifier → reviewer per task (`CLAUDE.md`). A reviewer facing behaviour, API and the lock races at once tends to skim the races, which are the stop gate.
- **Change (optional):** split into T3a, the sweep: service, controller, SDL, the `books()` tests and F21c. Then T3b, the race rows of R4, run on T3a's code. T3b's RED is "T3a reverted", as for A2b-1's DS-I3. If kept whole, say in Task 3's header that the reviewer reviews the race rows first.

---

## Checked and found sound

**GraphQL shape**
- **Field, not query (D6).** "Null unless allowed" matches `League.chatRoom` ("Null when the viewer is not a member") and `viewerMembership` (`G:league/league.graphqls:78-84, 122-126`). A query would need its own union for the same information. Nullable is right: a null in a non-null field would blank the whole League.
- **`ArchiveLeagueResponse.cancelledGameCount: Int!`** is additive on a response type (`G:league/league.graphqls:245-247`). The union `ArchiveLeagueResult` is unchanged (`:327-330`), and 0 on an idempotent second call is documented.
  - Not counting completed seasons is right. `league.currentSeason` on the same response already shows it.
  - Review Focus 8: no.
- **`LeagueArchivedNotification`.** It mirrors `LeagueMemberRemovedNotification` (`G:league/notification.graphqls:83-92`): `league` is nullable and Cerbos-filtered, `leagueName: String!` is unfiltered, and the actor link is nullable. `archivedBy` fits `addedBy` / `removedBy`. `cancelledGameCount` resolves from the DTO getter with no extra mapping. All three links batch through the existing helpers (`J:league/shared/controller/LeagueNotificationController.java:506-536, 562-564`), so there is no N+1.
- **Conventions enforced by tests.**
  - `LeagueArchivedNotification.league` needs a `LEAGUE_GROUP_OWNER_FIELDS` entry (`T:configuration/graphql/SchemaConventionsTest.java:70-94, 191-210`).
  - The resolver case is pinned by `everyImplementerOfAnExplicitlyResolvedTypeIsReturnedForSomeDto` (`:876`). The plan's DTO name `LeagueArchivedNotificationGraphQLDto` meets its `<Type>GraphQLDto` rule (`:144`).
  - `LeagueArchivePreview` has no League-typed field, so it needs no entry. It does not end in `Result` (`:452`).
  - No mutation is added, so `everyMutationMappingCarriesPreAuthorize` is unaffected.

**Who can see what**
- **The preview's audience** is `league` `archive`, which is `league_admin`: a league ADMIN or an org admin (`P:league.yaml:51-57`; `P:derived_roles_league.yaml:24-37`).
  - Anonymous viewers get null with no Cerbos call, as for `viewerIsAdmin` (`LeagueController.java:387-407`; `LeagueServiceImpl.java:320-322`).
  - A non-admin cannot tell "not allowed" from "archived", because both are null. Status is public on `League` anyway.
- **The counts leak nothing.** They include PRIVATE league games, which `game_league_admin` may read (`P:game.yaml:37-48`; `P:derived_roles_game.yaml:67-79`).
- **The notification's league-wide count goes to members only.** Members can already read the league's schedule.

**The archive mutation**
- **Answer order is unchanged** (`LeagueServiceImpl.java:226-233`; `LeagueController.java:212-221`). An unreadable league gets `LeagueNotFoundError`. A reader without the role gets `InsufficientLeagueRoleError`. An already-archived league returns at once, now with count 0 and no sweep, seasons or event.
  - A lock timeout or a lost race on a concurrent archive gives a top-level error with nothing committed. It is documented in the SDL text (plan line 507) and carried as O-A2b2-5 / Later 6.

**Module boundaries**
- **No new Modulith edge.** `league → core :: service` and `core :: repository` are already allowed (`J:league/package-info.java:3-25`). Both are `@NamedInterface`s (`J:core/service/package-info.java:1`, `J:core/repository/package-info.java:1`). `core` gains no dependency.
- **The split is right.** Core decides what core can see (status and start under the lock). League decides what only league knows (the result row, PD-1). Precedent: `GameResultServiceImpl` → `GameLifecycleService.finalizeForConfirmedResult` (`J:league/competition/service/impl/GameResultServiceImpl.java:92, 111`).
- **Rejecting the "flag on `GameCancelledEvent`" alternative is right.** It would put the suppression in another module and write N publication rows.

**The silent cancel (R2)**
- **The cancel path has two consumers, and the sweep keeps the right one.** `publishAfterCommit` is `publishEvent` + after-commit sink push (`J:core/service/impl/GameEventPublisherImpl.java:40-49`). The application event's only consumer is `LeagueNotificationFanoutListener.on(GameCancelledEvent)` (`J:league/listener/LeagueNotificationFanoutListener.java:177-190`). The sink's consumer is `gameEvents` (`J:core/controller/GameSubscriptionController.java:63-76`). Splitting off the sink half keeps live pages identical and drops only the notification.
- **The state change is identical to `cancelGame`'s:** the FSM `next(CANCEL)` + `save` with auditing (`GameLifecycleServiceImpl.java:190-191`). `Game` has `@DynamicUpdate` and no `@Version` (`J:core/domain/Game.java:33-44`), so the sweep's UPDATEs cannot fail an optimistic check.
  - `cancelGame` touches no game invitations, chat, reminders or hooks, so the sweep skipping them loses nothing.
- **Reminders poll live status.** `findDueGameIds` and `remind` both require SCHEDULED (`J:league/competition/service/impl/LeagueGameReminderServiceImpl.java:45-65`), so a swept game drops out by itself.

**The notification (R7)**
- **Every registration point the plan lists exists, and there is no other.**
  - The enum (`J:notification/domain/NotificationTemplate.java`).
  - The exhaustive converter switch (`J:notification/controller/converter/NotificationToNotificationGraphQLDto.java:38-240`), with the `longOrNull` helper at `:244`.
  - The resolver switch, which falls through silently via `case null, default` (`J:configuration/graphql/GraphQLConfig.java:279-335`).
  - The SDL, the batch mappings, the conventions entry and the listener handler.
- **There is no per-template storage, preference or i18n.** The column is `TEXT`. The only preference is the global `notificationsEnabled` (`J:user/domain/UserPreferences.java:44`), and it is not consulted when a notification is written. That is existing behaviour, so the new type behaves like every other.
- **After-commit delivery.** `LeagueArchivedEvent` is published in the transaction (`LeagueServiceImpl.java:242`). Handlers are `@ApplicationModuleListener` (`LeagueNotificationFanoutListener.java:59-…`; `LeagueChatRoomSyncListener.java:99-107`). Delivery saves and pushes in its own transaction (`J:notification/service/impl/NotificationEventListener.java:31-42`). A rolled-back archive writes no publication row, so nobody is told. The swept games' sink pushes are `afterCommit` synchronizations, so they are skipped on rollback too.
- **Recipients are active memberships minus the actor** (`NotificationRecipients.java:75-79`; `LeagueNotificationFanoutListener.java:303-320`), as PD-2 states.

**Product fit, row by row** (`a2-product-recommendations.md:111-121, 104-109, 142-145`)
- **Future games: cancelled, players told, shown cancelled in feeds.** Matches, via option B and Task 3's feed test. The exception is PD-1, which is flagged as a controller default.
- **Past never reported: left.** Matches.
- **Unconfirmed: frozen, not counted.** Matches, and the standings query needs no change (`J:league/competition/repository/GameResultRepository.java:25-40`).
- **Confirmed and forfeits: final.** Matches.
- **Chat: unchanged.** Matches.
- **Group series: product said "no change".** Task 7 goes further, on the product owner's unsigned lean, and is droppable.
- **Before archiving: warn, don't block.** Delivered as backend data only. Links to items are deferred with a reason.
- **What the plan adds beyond the product text:** season completion (PD-3, from the brief), the cancelled count (controller detail), and `activeSeasons`. All three are labelled.
- **PD-3's switch point is one call,** plus the docs Task 4 itself adds.

**Client: "schema sync only" is true.**
- The archive mutations are never called.
- Unknown `__typename`s fall back safely, because the `Notification` type has a string catch-all (`W:src/lib/types/notification.ts:65-80`).
- `GameCancelledEvent` is already handled on game pages (`W:src/hooks/use-game-subscription.ts:69`; `W:src/lib/types/game-event.ts:51-53, 121`).
- The contract tests build from `HEAD:schema.graphqls` and only validate the client's own documents (`W:__tests__/helpers/schema-contract.ts:7-12`), so added types cannot fail them.

**Tests the plan rewrites on purpose**
- **F21a** (`T:integration/LeagueScheduledJobsIntegrationTest.java:170-195`). The SQL reset to ACTIVE keeps A2b-1's archived-league job skip pinned.
- **F21b** (`T:integration/ArchivedCompetitionFreezeIntegrationTest.java:371-384`). It asks for ACTIVE on a season with no `endDate` (`T:integration/LeagueTestFixtures.java:54-64`), so with A2b-1's gate reverted the reopen would succeed and the test still bites.
- **F21c.** It moves to a past game, so CANCELLED cannot make the flags false for the wrong reason.
- **F25, verified.** The persona journey's confirmed game is FINALIZED and its hand-cancelled game is CANCELLED, both untouched by the sweep. The test does not read `currentSeason` after the archive (`T:integration/LeaguePersonaJourneyIntegrationTest.java:119-210`).

**Task 7 is droppable.** Nothing in Tasks 1–6 references it. Its only shared artefact is Task 1's method, whose Javadoc is owner-generic. Task 8's counts state both variants.

**Could not verify:** whether open-in-view shares one `EntityManager` across mutation fields (Review Focus 4 / O-A2b2-4). That one is the database reviewer's.

---

## Answers to the plan's design Review Focus

7. **Field vs query.** A field. Counts-only now is the right cut, but name them `…Count` (DS-M1).
8. **Count completed seasons in the response?** No.
9. **`archivedBy`, and a league-wide count on a per-member notification.** `archivedBy` is right. The league-wide count is fine with league-wide copy (DS-M8).
10. **`cancelForOwnerArchive`.** The name, `MANDATORY` and no authorization are right, with precedent. `pushAfterCommit` works; there is an optional rename (DS-M6).

---

## Questions for the product owner (missed by the plan)

1. **People still on a cancelled game's roster who are no longer members.** Someone who left the league keeps their place on future game rosters: leaving clears captaincy, not rosters (`J:league/competition/service/impl/LeagueMembershipServiceImpl.java:168-184`). Today a hand-cancel tells them. After an archive they hear nothing, because only current members get the archive notice. *Recommendation:* accept. They chose to leave, and for an invite-only league they could no longer open the game anyway.

2. **Upcoming games that already have a reported result (PD-1).** Under the default they stay "upcoming" in an archived league. They keep showing as a normal event in calendars, keep sending "starts in 2 hours", and can never be confirmed. The product text cancels every future game, for exactly this reason (`a2-product-recommendations.md:135`). *Recommendation:* cancel them too. The early report never counted and stays visible on the cancelled game. After DS-I1 the flip is one constant.

3. **A game being played at the moment of archive.** It stays "in progress". Nobody can report its result afterwards, and the summary counts it among "games played but never reported". *Recommendation:* accept. The summary is the warning, and the admin can wait for the game to finish before archiving.

4. **Group archive (Task 7) needs an explicit yes before merge.** The product write-up leaned no: those games belong to the members who opened them (`a2-product-recommendations.md:144`). With Task 7, members who said "I'm in" lose the game with no word to anyone (Q1). *Recommendation:* ship Task 7 only with a yes. If yes, schedule the "group archived" notification (Later 12) right after, so the cancellation is not silent for long.
