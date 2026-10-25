# 0104 Backend B5 · B4 · B6 · B6a · B6b Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the backend half of 0104 PRs B5 (league-admin game role + core `cancelGame`), B4 (result integrity: confirm-finalizes, dispute/void/audit, outcome rename, standings), B6 (`viewerCan` capability objects for Game and ChatRoom), B6a (archived rooms read-only) and B6b (remove `canMessage`).

**Architecture:** Core owns the game FSM, the game row lock (`GameRepository.findWithLockById`), every `Game.gameStatus` write except league forfeit, and `gameEvents` publishing; the league module reaches core only through `core :: service` SPIs (`GameLeagueAccessLookup`, `GameFinalizationHook`) and the no-authz lifecycle methods it calls after its own Cerbos check. Capabilities are computed in services (core `GameCapabilityService`, league `GameResultService.leagueGameCapabilities`, notification `ChatRoomService.capabilitiesFor`) with one batched `PermissionService.hasPermission` call per principal per type, exposed through `@BatchMapping`s keyed by identity-equality `*GraphQLDto` classes.

**Tech Stack:** Java 25, Spring Boot 4.1, Spring GraphQL, Spring Modulith, Spring Data JPA/Hibernate, PostgreSQL 18 + PostGIS, Flyway (V1 edited in place), Cerbos 0.50 (PDP in Testcontainers), JUnit 5 + Mockito + AssertJ, Awaitility, Gradle.

**Spec:** `.claudedoc/0104-api-client-alignment/design.md` (ratified; §2 C1–C12, §3 I2/I4/I10/I11/N1/N2/N3, §3a, §4 incl. policy table and backend ready gate). The plan argues from the spec; executors read both. Line numbers below were checked against backend HEAD `6ffbf84f` on 2026-10-21 **before** B1–B3 land; B1–B3 edit some of the same files (`GameResultSchemaContributor`, `GameResultServiceImpl`, `LeagueServiceImpl`, `errors.graphqls`), so locate by method/type name when a range has moved.

## Global Constraints

- **Precondition (all PRs here): the batch-permission hotfix is on backend `main`.** `PermissionServiceImpl.hasPermission(PermissionPrincipal, List<PermissionActionsOnResource>)` (`J:common/security/service/impl/PermissionServiceImpl.java:73-106`) used to build the Cerbos principal with `initPrincipal` only (`:79`, `:126-129`), dropping `permissionPrincipal.getAttributes()`. Every derived role that reads `request.principal.attr.*` (`league_admin`, `league_member`, `team_captain_for_game`, `game_group_admin`, `game_league_admin`) then failed closed in batch calls (backend review #1). The standalone hotfix copies the attributes exactly as the single-resource overload does (`:45-48`). It ships ahead of B1. Before starting B5, confirm `git log main -- src/main/java/com/wilton/playground/common/security/service/impl/PermissionServiceImpl.java` shows it. Every capability/batch test in this plan runs through the real `PermissionServiceImpl` and Cerbos, never a mocked `PermissionService` (see B6.2/B6.3/B6.5).
- PR order: **B5 → B4 → B6 → (C3 deploys) → B6a / B6b**. B4 "depends on B3; N2b (B5) must ship before or with B4". B6 depends on B4 and B5. B6a depends on B6. B6b only after client C3 is deployed (design §4).
- Branches: `0104-api-client-alignment/b5-league-admin-core-cancel`, `0104-api-client-alignment/b4-result-integrity`, `0104-api-client-alignment/b6-viewer-can`, `0104-api-client-alignment/b6a-archived-chat-read-only`, `0104-api-client-alignment/b6b-remove-can-message`. Commit subjects follow the repo style `feat(core): …`, `feat(leagues): …`, `fix(leagues): …`, `test(…)`, `docs(…)`, and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Schema changes edit `src/main/resources/db/migration/V1__initial_schema.sql` in place; no V2 (backend `CLAUDE.md` "always add changes to the V1 flyway"). Every PR that edits V1 (B4, B6a) states in its description: **"Dev DB must be dropped and recreated before deploying this PR (V1 edited in place; Flyway checksum validation fails otherwise)."**
- New ids use per-table sequences: `CREATE SEQUENCE <t>_seq START WITH 1 INCREMENT BY 50 CACHE 50;` and `@SequenceGenerator(sequenceName = "<t>_seq", allocationSize = 50)` (design §3a impl-7; `jpa-patterns` "IDENTITY" text is stale).
- All actor/user ids are `Long` / `BIGINT` (`playground_user.id`), never the JWT `sub`.
- Unit tests: `MockitoAnnotations.openMocks(this)` + manual constructor injection + `@Nested` + AssertJ; never `@ExtendWith(MockitoExtension.class)` / `@InjectMocks`. Controller tests extend `common/graphql/AbstractGraphQlTest` with `@MockitoBean` (`@MockBean` does not exist in Spring Boot 4). Integration tests extend `integration/AbstractIntegrationTest` (real Cerbos policies). Repository tests extend `common/repository/AbstractDataJpaTest`.
- "Policy tests" = allow **and** deny integration cases in `AbstractIntegrationTest` subclasses for every new action and every new derived-role grant (C11a). Cerbos `_test.yaml` files are optional.
- Every new `@MutationMapping` carries `@PreAuthorize("isAuthenticated()")` (C1). Every new `*Result` union includes an `Error` member; league/core-new mutations include an `AuthorizationError` member (C1, `SchemaConventionsTest` from B3 enforces).
- C2 order on every mutation touched here: shape-only Bean Validation → load (+ lock) → read check (not-found and unreadable return the **same** `<X>NotFoundError` echoing only the input id) → action check (typed `AuthorizationError`) → lifecycle/state → target-dependent validation → write. Every mutation-path denial logs once at WARN: `log.warn("authz_denied principalId={} kind={} id={} action={} outcome={}", …)`; never log tokens or emails.
- Lock order is always **game → game_result → team_instance**; state checks are re-run after all locks are held (N1 Locking).
- Never call `applicationEventPublisher.publishEvent` for a record already passed to `gameEventPublisher.publishAfterCommit` (it already publishes the ApplicationEvent; `GameEventPublisherImpl.java:38-47`).
- Anonymous viewers are a **`null` principal** everywhere in new code (`@ContextValue(required = false)` yields null; B1–B3 dropped the `-1` anonymous-principal convention). New code never compares to `SecurityConstants.ANONYMOUS_USER_ID` and never builds `SecurityUtil.getAnonymousUser()`. Existing core paths that already substitute it internally (`GameServiceImpl.getGames`) are left as they are.
- Cerbos rules use `roles:` alone or `derivedRoles:` alone, never both. No `game_status != "FINALIZED"` term may be removed (N1 reuses that lock).
- `*ViewerCanGraphQLDto` classes keep identity equality (plain classes, no `equals`/`hashCode`, not records) (C3). Per-request memos live only in `principal.attributes()` via `PlaygroundPrincipal.getAttribute(key, loader)`; never in a bean field, a static, or `@RequestScope` (backend `CLAUDE.md`).
- Bean Validation bounds: `@Size(max = 1000)` on `CancelGameInput.reason`, `DisputeGameResultInput.note`; `@NotBlank @Size(max = 1000)` on `VoidGameResultInput.reason`, bound with `@Argument @Valid`; violations stay top-level `BAD_REQUEST` (C1).
- No `@Query` unless a derived query cannot express it; no `import *`; no inline FQNs; `@Autowired` on every bean constructor; SLF4J logger per class; `Collectors.toMap` never with nullable values (use a `HashMap` loop) — backend `CLAUDE.md`.
- Imports across modules only through `@NamedInterface` packages in the consumer's `package-info.java` `allowedDependencies`; `ModularityTests.verifyModularity` stays green.
- Copy pinned by the spec is used verbatim: SDL descriptions in design §3 I2 (GameViewerCan / league extension / ChatRoomViewerCan), I4 (`StandingRow`, `Season.standings`), I10 (`winnerTeamInstance`), I11 (dispute/void mutations, notifications), N1 (`ConfirmGameResultResponse.game`, contract text (b)–(f)), N3 (`cancelGame`, `CancelGameInput.reason`, `GameCancelledEvent`).

## Review Focus

1. **A league game finalized by its owner before anyone confirms** (core `finalizeGameResults` from COMPLETE with an unconfirmed `game_result` row). `confirmGameResult` must return `GameNotReportableError` (gameStatus FINALIZED), not an INTERNAL_ERROR from `CONFIRM_RESULT` rejecting FINALIZED. Test: `confirm_onOwnerFinalizedGame_returnsGameNotReportable` in B4 Task 7.
2. **`gameEvents` push after a score edit on a confirmed game.** `GameResult.winnerTeamInstance` is derived from live scores; a `@BatchMapping` keyed by the value-equal record `GameResultGraphQLDto` is served from the per-connection DataLoader cache on the next push, so the winner goes stale. Test: `gameEvents_winnerTeamInstance_followsOwnerScoreEditOnNextPush` in B4 Task 6 (requires the DTO change in that task).
3. **Concurrent writers on one game**: confirm vs `cancelGame`; void vs owner `unfinalizeGameResults`; owner `updateGame` vs confirm/cancel; reschedule vs cancel. Expected: no lost update (a full-row `updateGame` must never revert `game_status`), no deadlock, exactly one consistent terminal state. Tests: B5.3 `updateGameVsCancel_statusNotReverted`; B4.12 `confirmVsCancel…`, `voidVsOwnerUnfinalize…`, `updateGameVsConfirm_statusNotReverted`, `rescheduleVsCancel_statusNotReverted`.
4. **Chat room owner and DMs in `ChatRoom.viewerCan`.** Owner `leave` is false (service blocks it), every management flag is false on DMs (service throws `DirectMessageNotAllowedException`) and on League/CasualGroup rooms (N6). Tests: `chatViewerCan_ownerCannotLeave`, `chatViewerCan_directMessage_onlySendMessage` in B6 Task 5.
5. **Standings rows for archived teams and post-confirm manager edits that tie a game.** Archived team with ≥1 counting game appears; tied confirmed game is excluded and logged; 0-0 teams appear with `winPct = null`. Tests in B4 Task 11.

---

## Consumed from B1–B3 (assumed merged; names exactly as the design defines them)

| Name | Shape assumed here | Source |
| --- | --- | --- |
| `LeagueService.readableLeagueIds` | `Set<Long> readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal)`, `@Transactional(readOnly = true)`, memoised in `principal.attributes()` | B1 (minimal) / B2 (memoised) — I10 |
| `LeaguePermissionContext.isAllowedMany` | `Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> isAllowedMany(PlaygroundPrincipal principal, List<PermissionActionsOnResource> actionsOnResources)`. One `permissionService.hasPermission(buildPrincipal(principal), list)` call; an empty list returns an empty map with no call. Anonymous principals **are** sent to Cerbos (PUBLIC rules need it). The map is keyed by resource **instance**, so pass each resource once | B1.1 — I2 step 1 |
| `LeaguePermissionContext.requireReadable` | `void requireReadable(PlaygroundPrincipal principal, PermissionResource resource, Supplier<? extends RuntimeException> notFound)`. Checks READ; on deny logs `authz_denied … outcome=NOT_FOUND` and throws `notFound.get()` | B3.4 — I6 step 6 |
| `LeagueGameReadGate` | `@Component LeagueGameReadGate` at `J:league/competition/service/impl/LeagueGameReadGate.java` with `Game requireReadableLeagueGame(Long gameId, PlaygroundPrincipal principal)`. Steps: `gameService.getGame` with the enriched principal (empty or `AccessDeniedException` → `GameNotFoundException(gameId)`); a game with `leagueId == null` → `GameNotFoundException(gameId)`; then `requireReadable` on the `game_result` resource (→ `GameNotFoundException`). That is `game:read` AND `game_result:read`, and a non-league id is indistinguishable from a nonexistent one. B3.4 already uses it in `report` and `reportWithScore`. This plan uses it in B4.7–B4.9 and B4.12a and adds no second helper. Call order is always **lock first, then gate**: `gameRepository.findWithLockById(id)` locks the row and puts the entity in the persistence context, so the gate's `getGame` → `findById` returns the same managed instance | B3.4 — C2 |
| `LeagueTestFixtures` | `final class LeagueTestFixtures` at `src/test/java/com/wilton/playground/integration/LeagueTestFixtures.java`, built as `new LeagueTestFixtures(HttpGraphQlTester admin)`. Methods: `createOrganization(String)`, `createLeague(String orgId, String name, String visibility)`, `createSeason(String leagueId)`, `createTeam(String seasonId, String name)`, `scheduleGame(String leagueId, String seasonId, String homeTeamId, String awayTeamId, String visibility)`, `addMember(String leagueId, HttpGraphQlTester member, Long memberUserId)`, `leaguePlayerId(String leagueId, Long userId)`, `rosterAndCaptain(String teamId, String playerId, Long captainUserId)`, `removeMember(String leagueId, Long userId)`, `addOrgAdmin(String orgId, Long userId)`. All ids are `String` | B1.3 |
| `SchemaConventionsTest` | `src/test/java/com/wilton/playground/configuration/graphql/SchemaConventionsTest.java`, which extends `integration.AbstractIntegrationTest` (created B2.4, nested classes added in B3). Run with `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. B4–B8 add no entries to `PENDING_AUTHORIZATION_ERROR_MUTATIONS`; `voidGameResult` and `disputeGameResult` carry `InsufficientLeagueRoleError` | B2.4 / B3 |
| `LeagueService.administrableLeagueIds` | `Set<Long> administrableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal)` (`league:update`; anonymous → empty, no call). Not used here; listed so B6.3 does not re-derive admin-ness | B1.1 |
| Batch-permission hotfix | `PermissionServiceImpl.hasPermission(List)` forwards principal attributes (Global Constraints precondition) | standalone hotfix on `main` |
| `interface AuthorizationError implements Error`; all `Insufficient*RoleError` declare `implements Error & AuthorizationError` | `G:errors.graphqls` | B3 — I6 |
| `InvalidInputError` / `common.exception.InvalidInputException(String field, String code)` | Not thrown by anything in these PRs; listed because `SchemaConventionsTest` checks unions | B3 |
| `SchemaConventionsTest` checks | Fails on: a `*Result` union without an Error member; a non-allowlisted type ending in `Result`; a `league/`/`group/`/`invite/` mutation without an `AuthorizationError` member; an unresolvable union/interface; an explicit-resolver implementer never returned; a `@MutationMapping` without `@PreAuthorize` | B3 |
| C9 default type resolver | Name-based `ClassNameTypeResolver` (DTO simple name minus `GraphQLDto`): new union members and error DTOs need **no** registration if named `<SdlType>` or `<SdlType>GraphQLDto`. The explicit `GameEvent`, `Notification`, `ChatRoom` switches in `GraphQLConfig` still need a new `case` per implementer | B3 |
| Membership-filtered captains | `LeagueTeamRepository.findIdsWhereCaptain` joins active `league_membership`; `LeaguePrincipalAttributes.loadCaptainOfLeagueTeamIds` therefore excludes departed captains | B2 — I11 step 0 |
| Read-gated `Game.result` / `Game.outcome` / `Game.league` / `viewerLeagueRole` | B1/B2 rewrite these resolvers in `GameResultSchemaContributor`; B4 only renames/extends them | B1/B2 |
| P0 | `SubscriptionEventPrincipalInstrumentation` and `PlaygroundPrincipal.withEmptyAttributes()` merged | design §4 P0 |

## Open issues for the design

Each is a place where the design is ambiguous or contradicts the code. The plan's default is stated; the reviewer of the owning task confirms or overrides.

- **O1 — `GameLeagueAccessLookup.load(userId)` cannot coexist with `GameGroupAccessLookup.load(userId)`.** The design (N2b) has `LeaguePrincipalAttributeContributor` implement both; it already implements `GroupAccess load(Long)` (`LeaguePrincipalAttributeContributor.java:81-91`). A second `load(Long)` with a different return type does not compile. Plan: `Set<Long> loadAdminLeagueIds(Long userId)`.
- **O2 — `GameFinalizationHook.beforeUnfinalize(Long gameId)` has no actor**, yet the league hook must write an audit row with `actor_id BIGINT NOT NULL`. Plan: `void beforeUnfinalize(Long gameId, Long actorId)`.
- **O3 — `GameViewerCan.manageEditors` is documented as `game:update` "(editor management has no separate action)".** `P:game.yaml:62-70` has owner-only `add_editor`/`remove_editor`, used by `GameMemberServiceImpl.java:59,87`. `game:update` would show the control to editors and group/league admins, whose mutations then fail. Plan: `manageEditors = game:add_editor`, description `"""game:add_editor (owner only)."""`. C3 parity requires this.
- **O4 — `ConfirmGameResultResult` lacks `ScoreNotEnteredError`**, but N1 makes confirm reject a tie with `ScoreNotEnteredException`. Plan: add `ScoreNotEnteredError` to the union.
- **O5 — Confirm on a FINALIZED game.** The FSM rejects `CONFIRM_RESULT` from FINALIZED (N1), but an owner can finalize a COMPLETE league game holding an unconfirmed report, and confirm would then throw an unmapped `InvalidGameStatusTransitionException`. Plan: confirm and void run the state rules in `GameResultStateRules` first, and confirm on FINALIZED returns `GameNotReportableError`. Void on a confirmed row whose game is not FINALIZED (impossible after B4, possible only in pre-B4 data) also returns `GameNotReportableError`.
- **O6 — `GameResultGraphQLDto` is a record (value equality).** Under C3 the new score-derived `winnerTeamInstance` `@BatchMapping` would serve a cached winner on later `gameEvents` pushes. Plan: B4 turns it into a class with identity equality (accessor names unchanged).
- **O7 — Header rewrite (a) of `league/game-result.graphqls`** ("point to `GameViewerCan`") is listed under B4, but `GameViewerCan` and the removal of `viewerCanReportResult/ConfirmResult` ship in B6. Plan: B4 rewrites (b)–(f); B6 rewrites (a).
- **O8 — N3 places cancel in `GameServiceImpl`.** Every other lifecycle transition and the `GameEventPublisher` live in `GameLifecycleServiceImpl`. Plan: `GameLifecycleService.cancelGame`. The mutation field goes in `schema.graphqls` `type Mutation` next to `unfinalizeGameResults` (`:410`), where every core mutation is declared; its types go in `game.graphqls` per C12.
- **O9 — "Add the group occurrence/RSVP handler next to the `GameSeriesServiceImpl` cancel path (:361)"** does not say what the handler does to RSVPs. Plan: B5 only repoints the league notification handler, which keeps firing only for league games (`GameCancelledNotification` is documented "A league game you play in was cancelled", `G:league/notification.graphqls:137`). The group RSVP behaviour is left for a PO/design call and is **not** implemented.
- **O10 — `join` / `addParticipants` for team-participation games.** The design names `individual_participant` only. `P:individual_participant.yaml:32-43` lets any user `create` on PUBLIC games without a self check, so `addParticipants` cannot be derived from it. Plan: `join` = `individual-participant:create` (INDIVIDUAL games) or `team-instance:add_user` with an empty `team_member_ids` (TEAM games), both for the viewer. `addParticipants` = `team-instance:create` for both participation types (same manager role set: owner, editor, `game_group_admin`, `game_league_admin`).
- **O11 — `GameCapabilityService.capabilitiesFor(List<Game>, …)`.** The `@BatchMapping` receives `GameGraphQLDto`s and controllers must not call repositories. Plan: `capabilitiesFor(Collection<Long> gameIds, PlaygroundPrincipal)`, which loads the games itself. `GameViewerCanGraphQLDto` also carries `gameStatus` (Java-only), which the league flags need.
- **O12 — "after confirm, a participant's score edit is denied" is vacuous for team scores.** `P:team_instance.yaml` never grants `update` to participants, in any state. Plan: the parameterized SportType test asserts owner allowed / roster participant denied, and a second test exercises the real FINALIZED lock with a participant's per-player stat `create` (allowed before confirm, denied after).
- **O13 — `validateStatEntryModeForScoreUpdate` (`GameParticipantServiceImpl.java:897-907`) is a Java role copy** that admits only owner/editor when `statEntryMode = MANAGER_ONLY`, so league and group admins are denied there even though Cerbos allows them. League games default to `OPEN` (`Game.java:74`), so N1 works. Plan: no change (out of scope); flagged so the fix can be scheduled.
- **O14 — Archiving an Organization** publishes only `OrganizationArchivedEvent` (`OrganizationServiceImpl.java:141`), not one `LeagueArchivedEvent` per league. B6a therefore does not make chat read-only on org archive. Plan: no change; flagged.
- **O15 — Error type for read-only send (B6a)** is unnamed in the design. Plan: `type ChatRoomReadOnlyError implements Error { message: String!  chatRoomId: ID! }` in `SendChatMessageResult`.
- **O16 — League forfeit still writes `Game.gameStatus` in league code** (`LeagueScheduleServiceImpl.java:272-273`), contrary to N1's "league code never writes `Game.gameStatus`". The design keeps forfeit in league. Plan: forfeit only gains the game-row lock (B4 Task 2).
- **O17 — `GamePermissionPrincipals` call-site count.** The design says 32; HEAD has 19 `gamePermissionPrincipals.build(` calls plus the plain-principal game checks. B5 Task 2 audits by grep instead of by count.
- **O18 — resolved by PO decision Q3.** League and group admins may enter per-player stats. B5.2a adds both derived roles to every stat policy's owner/editor rule and makes the stat path send `game_group_id`/`game_league_id` with the enriched principal, so B6's `enterStats` is true for them. `delete` stays owner-only. Design N2 (`design.md:1019`) and §5 Q3 text are now stale; the design owner updates them.
- **O22 — dispute-note block rule scope.** The PO rule says the note is withheld when reporter and disputer are blocked either way. The plan applies it in a `note` field resolver against the **viewing recipient**'s bidirectional `BlockedUserContext`. For the reporter this is exactly the PO rule; it also hides the note from an admin recipient who is blocked with the disputer, which is stricter and keeps the stored row intact. `GameIssueReportedNotification.note` is left unchanged (out of scope; the review suggests the same rule).
- **O23 — SCORE_EDIT audit scope.** Only team-score edits (`updateTeamInstance` / `updateTeamInstances` metadata) on FINALIZED league games with a confirmed result row are audited. League games are team games, so individual-participant score sites (`GameParticipantServiceImpl.java:500,554`) are not hooked. Captains get no signal when a confirmed W/L flips, which the PO accepted.
- **O19 — `delete` false on CANCELLED/FORFEITED** (coordinator decision, client review #7) is stricter than `game:delete`, which still lets the owner delete a cancelled game through the mutation. That is allowed (C3 parity only requires true ⇒ success). The UI simply offers no Delete for terminal games.
- **O20 — `GameResultChangedEvent` is a new `GameEvent`** (backend review #4). The design lists no event for report/dispute, and league forfeit pushed nothing (round-2 R4). Plan: core `GameEventPublisher.publishResultChanged(gameId)` (B4.8a), called by report, re-report, dispute and forfeit. The client adds it to `KnownGameEvent` and treats it like a status event (replace `game`).
- **O21 — `game_result_audit.winner_team_instance_id` uses `ON DELETE SET NULL`** instead of the design's bare FK (backend review #6; B4.3).

---

## PR B5 — `game_league_admin` (N2b) + core `cancelGame` (N3)

**Branch:** `0104-api-client-alignment/b5-league-admin-core-cancel` · **Depends on:** B3 merged, client C0 deployed (N10 `GameStatus.CANCELLED`). · **Ships before B4.**

**File map**
- Create: `J:core/service/GameLeagueAccessLookup.java`, `J:core/exception/InsufficientGameRoleException.java`, `J:core/service/dto/event/GameCancelledEvent.java`, `J:core/controller/dto/event/GameCancelledEventGraphQLDto.java`, `J:core/controller/dto/error/InsufficientGameRoleError.java`, `J:core/controller/dto/CancelGameInputGraphQLDto.java`, `J:core/controller/dto/CancelGameResponseGraphQLDto.java`.
- Modify: `P:derived_roles_game.yaml`, `P:game.yaml`, `P:team_instance.yaml`, `P:individual_participant.yaml`, all ten `P:*_stats.yaml` (B5.2a), `J:statistic/service/impl/AbstractStatisticService.java` (B5.2a), `PlaygroundResourceAction.java`, `GamePermissionPrincipals.java`, `ResourceAttributeEnrichers.java`, `GameVisibilityAttributeMaps.java`, `GameServiceImpl.java`, `GameLifecycleService(Impl).java`, `GameParticipantServiceImpl.java`, `GameRepository.java`, `GameController.java`, `GameSubscriptionEvent.java`, `GameSubscriptionEventGraphQLDto.java`, `GameSubscriptionEventToGameSubscriptionEventGraphQLDto.java`, `GraphQLConfig.java`, `G:schema.graphqls`, `G:game.graphqls`, `G:errors.graphqls`, `G:league/schedule.graphqls`, `LeaguePrincipalAttributeContributor.java`, `LeagueRepository.java`, `LeagueNotificationFanoutListener.java`, `league/package-info.java`.
- Delete: league `cancelGame` path (controller method, service method, two DTOs, league `GameCancelledEvent`).

### Task B5.1: `GameLeagueAccessLookup` SPI and `leagueAdminIds` principal attribute

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameLeagueAccessLookup.java`
- Modify: `src/main/java/com/wilton/playground/core/security/GamePermissionPrincipals.java:27-69`
- Modify: `src/main/java/com/wilton/playground/league/security/LeaguePrincipalAttributeContributor.java:28-92`
- Modify: `src/main/java/com/wilton/playground/league/competition/repository/LeagueRepository.java` (add a derived finder)
- Test: `src/test/java/com/wilton/playground/core/security/GamePermissionPrincipalsTest.java`, `src/test/java/com/wilton/playground/league/security/LeaguePrincipalAttributeContributorTest.java`

**Interfaces:**
- Produces: `interface GameLeagueAccessLookup { Set<Long> loadAdminLeagueIds(Long userId); }` in `core.service` (O1). Javadoc mirrors `GameGroupAccessLookup`: "Leagues the user administers: active league ADMIN membership OR active admin of the league's organization (the `league_admin` derived role in `derived_roles_league.yaml`)".
- Produces: `GamePermissionPrincipals.LEAGUE_ADMIN_IDS = "leagueAdminIds"`; private memo key `"core.gameLeagueAccess"`; `build(...)` attaches `leagueAdminIds` as a list of **string** ids beside `groupAdminIds`.
- Produces: `List<League> LeagueRepository.findByOrganizationIdIn(Collection<Long> organizationIds)`.

- [ ] **Step 1: Write the failing tests**

```java
// GamePermissionPrincipalsTest (extend existing; mocks GameGroupAccessLookup + GameLeagueAccessLookup)
@Test void build_attachesLeagueAdminIdsAsStrings() {
    when(leagueLookup.loadAdminLeagueIds(7L)).thenReturn(Set.of(11L, 12L));
    PermissionPrincipal p = principals.build(principal(7L));
    assertThat(stringList(p.getAttributes().get("leagueAdminIds"))).containsExactlyInAnyOrder("11", "12");
}
@Test void build_memoisesLeagueAccessPerRequest() {
    PlaygroundPrincipal pp = principal(7L);
    principals.build(pp); principals.build(pp);
    verify(leagueLookup, times(1)).loadAdminLeagueIds(7L);
}
@Test void build_anonymous_skipsLeagueLookup() {
    // existing core contract: core callers pass SecurityUtil.getAnonymousUser() here (GamePermissionPrincipals.java:48); no new -1 handling is added
    principals.build(SecurityUtil.getAnonymousUser());
    verifyNoInteractions(leagueLookup);
}
// LeaguePrincipalAttributeContributorTest
@Test void loadAdminLeagueIds_unionsLeagueAdminMembershipsAndLeaguesOfAdministeredOrgs() {
    // memberships: league 1 ADMIN, league 2 MEMBER; org admin of org 9 owning leagues 3, 4
    assertThat(contributor.loadAdminLeagueIds(5L)).containsExactlyInAnyOrder(1L, 3L, 4L);
}
@Test void loadAdminLeagueIds_noOrgAdmin_skipsOrganizationQuery() { … verify(leagueRepository, never()).findByOrganizationIdIn(any()); }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.core.security.GamePermissionPrincipalsTest" --tests "com.wilton.playground.league.security.LeaguePrincipalAttributeContributorTest"`
Expected: compile failure (`GameLeagueAccessLookup` / `loadAdminLeagueIds` not defined).

- [ ] **Step 3: Implement.** Add the SPI. Add a constructor parameter to `GamePermissionPrincipals` and memoise exactly like `GROUP_ACCESS_ATTRIBUTE` (`:51-52`). In `LeaguePrincipalAttributeContributor implements LeaguePrincipalAttributes, GameGroupAccessLookup, GameLeagueAccessLookup`, compute the union from `loadLeagueRoles` (ADMIN entries) and `findByOrganizationIdIn(loadOrgAdminIds(userId))`, skipping the org query when the org set is empty. No archived filter, matching the `league_admin` derived role.

- [ ] **Step 4: Run the tests to verify they pass** (same command). Expected: PASS. Also run `./gradlew test --tests "com.wilton.playground.ModularityTests"`. Expected: PASS (the new SPI is in the existing `core :: service` named interface).

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core/service/GameLeagueAccessLookup.java src/main/java/com/wilton/playground/core/security/GamePermissionPrincipals.java src/main/java/com/wilton/playground/league/security/LeaguePrincipalAttributeContributor.java src/main/java/com/wilton/playground/league/competition/repository/LeagueRepository.java src/test/java/com/wilton/playground/core/security/GamePermissionPrincipalsTest.java src/test/java/com/wilton/playground/league/security/LeaguePrincipalAttributeContributorTest.java
git commit -m "feat(core): attach leagueAdminIds to the game permission principal via GameLeagueAccessLookup"
```

### Task B5.2: `game_league_admin` derived role, `game_league_id`, policies and both query-plan adapters

**Files:**
- Modify: `cerbos/policies/derived_roles_game.yaml:57-65` (append the new definition after `game_group_admin`)
- Modify: `cerbos/policies/game.yaml:37-47` (PRIVATE read), `:51-59` (update/start/end)
- Modify: `cerbos/policies/team_instance.yaml:27-35`, `cerbos/policies/individual_participant.yaml:24-29`
- Modify: `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java:55-72` (add `withGameLeague` beside `withGameGroup`)
- Modify: every `withGameGroup(` call site: `GameServiceImpl.java:189,391`, `GameLifecycleServiceImpl.java:137`, `GameParticipantServiceImpl.java:279,885,914`
- Modify: `src/main/java/com/wilton/playground/core/security/GameVisibilityAttributeMaps.java:88-93`, `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java:126-131`
- Modify: `src/test/java/com/wilton/playground/integration/LeagueTestFixtures.java` (B1.3's shared fixture; extend it, never a second fixture class)
- Test: `src/test/java/com/wilton/playground/core/security/GameVisibilityAttributeMapsTest.java`, `src/test/java/com/wilton/playground/integration/LeagueAdminGameAccessIntegrationTest.java` (new)

**Interfaces:**
- Consumes: B5.1 `leagueAdminIds`.
- Produces: `ResourceAttributeEnrichers.GAME_LEAGUE_ID = "game_league_id"`; `static ResourceAttributeEnricher withGameLeague(ResourceAttributeEnricher base, Long leagueId)`, which returns `base` unchanged when `leagueId == null` and otherwise adds the string-encoded id. `leagueId` always comes from the loaded `Game` row, never from input.
- Consumes (test support): B1.3 `LeagueTestFixtures`, used through its instance API (see the Consumed table).
- Produces (test support): three methods added to `LeagueTestFixtures`, used by every later integration task in this plan:
  - `String teamInstanceId(String gameId, String teamName)`
  - `void promoteToAdmin(String leagueId, Long userId)` (wraps `promoteToLeagueAdmin`)
  - `void reportWithScore(HttpGraphQlTester reporter, String gameId, String homeTiId, int home, String awayTiId, int away)` (BASKETBALL branch)

  The documents come from the private helpers in `LeagueGameResultIntegrationTest.java:386-510`, which that class keeps.
- Policy (verbatim shape, mirrors `game_group_admin`):

```yaml
    - name: game_league_admin
      parentRoles: ["user"]
      condition:
        match:
          all:
            of:
              - expr: has(request.principal.attr.leagueAdminIds)
              - expr: size(request.principal.attr.leagueAdminIds) > 0
              - expr: request.resource.attr.game_league_id in request.principal.attr.leagueAdminIds
```
Append `- game_league_admin` to the `derivedRoles` lists that contain `game_group_admin` in `game.yaml` (read rule and update/start/end rule), `team_instance.yaml:27-35`, `individual_participant.yaml:24-29`. No new rules, no `roles:` mixing, no FINALIZED term touched.
- Adapters: `"request.resource.attr.game_league_id"` → JPA `gamePath.get("leagueId").in(toLongIds(val))`, empty → `cb.disjunction()`; SQL `g.league_id IN (:p)`, empty → `FALSE`.

- [ ] **Step 1: Write the failing tests**

```java
// GameVisibilityAttributeMapsTest
@Test void forJpa_mapsGameLeagueId() { assertThat(GameVisibilityAttributeMaps.forJpa(r -> r)).containsKey("request.resource.attr.game_league_id"); }

// LeagueAdminGameAccessIntegrationTest extends AbstractIntegrationTest
@Test void orgAdminOfOwningOrg_startsLeagueGameTheyDidNotCreate() {
    // creator = league admin A (owner of the game); B = org admin of the owning org, not a league member
    // B: startGame(input:{id}) → __typename == "StartGameResponse", game.gameStatus == "IN_PROGRESS"
}
@Test void orgAdminOfOtherOrg_cannotStartLeagueGame() { /* top-level FORBIDDEN (legacy core mutation, C1) */ }
@Test void leagueCoAdmin_updatesTeamScore() {
    // co-admin C (league ADMIN membership, not creator): updateGameParticipant(input:{teamInstance:{id, metadata:{basketball:{score:42}}}})
    // → "UpdateGameParticipantResponse"
}
@Test void leagueMember_cannotUpdateTeamScore() { /* MEMBER role → FORBIDDEN */ }
@Test void leagueAdmin_seesPrivateLeagueGame_inGamesSearch_andSingleRead() {
    // PRIVATE league game created by A; B = org admin
    // B: games(input:{…}) edges contain the id (SQL adapter);
    //    game(id){ participants { edges { node { ... on TeamInstance { metadata { __typename } } } } } } resolves (JPA adapter via GameParticipantController.getSportTypes)
}
@Test void nonAdmin_planUnchanged_privateLeagueGameHidden() { /* stranger: games() excludes it; game(id) → null or FORBIDDEN as today */ }
@Test void userWithNoLeagues_gamesSearchStillWorks() { /* empty leagueAdminIds → no "Unknown attribute"; PUBLIC game listed */ }
@Test void orgAdminOfManyLeagues_principalAttributeScales() {
    // org with 50 leagues; org admin queries games() → 200 OK, no error
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.core.security.GameVisibilityAttributeMapsTest" --tests "com.wilton.playground.integration.LeagueAdminGameAccessIntegrationTest"`
Expected: FAIL. The org admin gets FORBIDDEN on startGame and the PRIVATE game is missing. After the policy change, but before the adapters, `games()` throws "Unknown attribute request.resource.attr.game_league_id" (`JpaQueryPlanAdapter.java:100`).

- [ ] **Step 3: Implement** the derived role, the policy appends, `withGameLeague` wrapped around every `withGameGroup(…)` call (outermost: `withGameLeague(withGameGroup(base, game.getGroupId()), game.getLeagueId())`), and both adapter mappings. Audit plain-principal game checks with `grep -rn "SecurityUtil\.\(canUserPerformAction\|convertPlaygroundUserToPermissionPrincipal\)" src/main/java/com/wilton/playground/core src/main/java/com/wilton/playground/statistic`. Any start/end/update/cancel/team-instance write that uses the plain principal switches to `gamePermissionPrincipals.build(principal)` (O17). List the audited sites in the PR description.

- [ ] **Step 4: Run the tests to verify they pass** (same command, plus `--tests "com.wilton.playground.integration.GameIntegrationTest" --tests "com.wilton.playground.integration.GameSeriesIntegrationTest" --tests "com.wilton.playground.integration.StatisticGameVisibilityIntegrationTest"`). Expected: PASS. Then validate the policies: `docker run --rm -v ./cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies`. Expected: exit 0.

- [ ] **Step 5: Commit**

```bash
git add cerbos/policies src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java src/main/java/com/wilton/playground/core src/test/java/com/wilton/playground/core/security/GameVisibilityAttributeMapsTest.java src/test/java/com/wilton/playground/integration/LeagueAdminGameAccessIntegrationTest.java src/test/java/com/wilton/playground/integration/LeagueTestFixtures.java
git commit -m "feat(core): game_league_admin derived role on game read/update/start/end and team writes"
```

### Task B5.2a: League and group admins enter per-player stats (PO decision Q3)

Product-owner decision (`recommendations-review.md` Q3): league and group admins may enter per-player stats with owner/editor-equivalent rights, meaning any player, any mode (SELF_REPORT included) and after FINALIZED. `delete` stays `game_owner` only, as today; editors cannot delete either. Adding the derived roles to the policies alone does nothing, because the stat permission path sends neither `game_group_id`/`game_league_id` nor the enriched principal.

**Files:**
- Modify: all ten `cerbos/policies/*_stats.yaml` (`baseball_batting`, `baseball_fielding`, `baseball_pitching`, `basketball`, `football_defensive`, `football_offensive`, `football_special_teams`, `pickleball`, `tennis`, `volleyball`). In the owner/editor `create`/`update` rule (`basketball_stats.yaml:16-23`, identical in every file), append `- game_group_admin` and `- game_league_admin` to `derivedRoles`. The OPEN / SELF_REPORT participant rules (`:25-52`, with their `game_status != "FINALIZED"` terms) and the owner-only `delete` rule (`:54-59`) are unchanged.
- Modify: `src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`:
  - `:154-224` (`convertSaveRequestsToEntities`): build `PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal)` once per call and use the `PermissionPrincipal` overload of `canUserPerformActionStrict` at `:215-216`
  - `:226-281` (`deleteStatistics`): same at `assertBatchPermitted` `:259-273`
  - `:283-292` (`statisticEnricher`): return `withGameLeague(withGameGroup(statisticContext(…), game.getGroupId()), game.getLeagueId())`
- Test: `src/test/java/com/wilton/playground/integration/AdminStatEntryIntegrationTest.java` (new), the existing per-sport `*StatsIntegrationTest` classes (regression)

**Interfaces:**
- Consumes: `GamePermissionPrincipals.build` (core, `statistic` already allows `core :: security`), `ResourceAttributeEnrichers.withGameGroup` / `withGameLeague` (B5.2), the batch-permission hotfix (the delete path is a batch call).
- Produces: the stat resource shape `withGameLeague(withGameGroup(ResourceAttributeEnrichers.statisticContext(owner, editors, participants, gameStatus, statEntryMode, targetUserId), groupId), leagueId)`, evaluated against `gamePermissionPrincipals.build(principal)`. All three enrichers live in `common`. Core cannot import `statistic`, so B6.1's `enterStats`/`enterOwnStats` compose the **identical** shape themselves, and the B6.2 parity tests pin the equality.
- No query-plan adapter change: stat `read` rules are `roles: [anonymous, user]` (`basketball_stats.yaml:9-14`), so the new derived roles never enter a stat read plan.

- [ ] **Step 1: Write the failing tests** (real Cerbos and the real batch path)

```java
@Test void leagueAdmin_createsAndUpdatesPlayerStat_onFinalizedLeagueGame() { /* org admin, not owner; basketball stats for a rostered player → success */ }
@Test void groupAdmin_createsPlayerStat_onFinalizedGroupGame() { }
@Test void leagueAdmin_selfReportGame_createsStatForOtherPlayer() { /* owner/editor-equivalent in SELF_REPORT */ }
@Test void plainLeagueMember_denied() { /* FORBIDDEN */ }
@Test void leagueAdmin_cannotDeleteStats() { /* delete stays game_owner only → FORBIDDEN */ }
@Test void groupAdmin_batchDelete_denied_ownerBatchDelete_allowed() { /* batch path regression */ }
```
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.AdminStatEntryIntegrationTest"`. Expected: FAIL (FORBIDDEN for admins).
- [ ] **Step 3:** Implement the policy appends, the enriched principal and the wrapped enricher.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.integration.BasketballStatsIntegrationTest" --tests "com.wilton.playground.integration.StatisticGameVisibilityIntegrationTest" --tests "com.wilton.playground.integration.VolleyballIntegrationTest"` and the Cerbos compile command from B5.4 Step 4. Expected: PASS / exit 0.
- [ ] **Step 5:** `git commit -m "feat(stats): league and group admins may enter per-player stats"`

### Task B5.3: Core `cancelGame` with `GameCancelledEvent` on `gameEvents`; delete the league path

**Files:**
- Modify: `cerbos/policies/game.yaml` — new rule after update/start/end: `actions: [cancel]`, `derivedRoles: [game_owner, game_editor, game_group_admin, game_league_admin]`
- Modify: `src/main/java/com/wilton/playground/common/security/service/dto/PlaygroundResourceAction.java:5-41` (add `CANCEL`)
- Modify: `src/main/java/com/wilton/playground/core/repository/GameRepository.java:19-55` (add the lock finder)
- Modify: `src/main/java/com/wilton/playground/core/service/GameService.java`, `.../impl/GameServiceImpl.java:174-199` (extract the read check), `:380-427` (`updateGame` takes the lock, backend review #3)
- Modify: `src/main/java/com/wilton/playground/core/domain/Game.java:39` (add `@DynamicUpdate`)
- Create: `src/test/java/com/wilton/playground/integration/GameRowLockGate.java` (test support, reused by B4.12)
- Modify: `src/main/java/com/wilton/playground/core/service/GameLifecycleService.java:7-15`, `.../impl/GameLifecycleServiceImpl.java`
- Create: `J:core/exception/InsufficientGameRoleException.java`, `J:core/service/dto/event/GameCancelledEvent.java`, `J:core/controller/dto/event/GameCancelledEventGraphQLDto.java`, `J:core/controller/dto/error/InsufficientGameRoleError.java`, `J:core/controller/dto/CancelGameInputGraphQLDto.java`, `J:core/controller/dto/CancelGameResponseGraphQLDto.java`
- Modify: `J:core/service/dto/event/GameSubscriptionEvent.java:5-14`, `J:core/controller/dto/event/GameSubscriptionEventGraphQLDto.java`, `J:core/controller/converter/GameSubscriptionEventToGameSubscriptionEventGraphQLDto.java:29-46`, `J:configuration/graphql/GraphQLConfig.java:200-224`, `J:core/controller/GameController.java:279-330`
- Modify: `G:schema.graphqls:410` (field), `G:game.graphqls` (types after `UnfinalizeGameResultsResponse` `:1127-1129`, union block `:1135-1141`, `GameCancelledEvent` after `:1227-1230`), `G:errors.graphqls:96-98` (`InsufficientGameRoleError` beside `InsufficientRoleError`)
- Delete from `G:league/schedule.graphqls`: field `:34-39`, `input CancelGameInput` `:83-85`, `type CancelGameResponse` `:104-106`, `union CancelGameResult` `:179-184`
- Delete: `LeagueScheduleController.cancelGame` (`:144-160`), `LeagueScheduleService.cancelGame` (`:46`), `LeagueScheduleServiceImpl.cancelGame` (`:234-251`), `league/competition/controller/dto/CancelGameInputGraphQLDto.java`, `.../CancelGameResponseGraphQLDto.java`, `league/competition/event/GameCancelledEvent.java`, and their cases in `LeagueScheduleServiceImplTest` / `LeagueScheduleControllerGraphQlTest`
- Modify: `J:league/listener/LeagueNotificationFanoutListener.java:5,175-184`, `J:league/package-info.java` (add `"core :: service.dto.event"`)
- Test: `src/test/java/com/wilton/playground/core/controller/GameControllerGraphQlTest.java`, `src/test/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImplTest.java`, `src/test/java/com/wilton/playground/core/controller/converter/GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest.java`, `src/test/java/com/wilton/playground/integration/CoreCancelGameIntegrationTest.java` (new), `src/test/java/com/wilton/playground/league/listener/LeagueNotificationFanoutListenerTest.java`

**Interfaces:**
- Produces: `@Lock(LockModeType.PESSIMISTIC_WRITE) Optional<Game> GameRepository.findWithLockById(Long id)` (Javadoc: "Lock order: game → game_result → team_instance").
- Produces: `updateGame` locks the row. It calls `gameRepository.findWithLockById(request.getId())` first (empty → `ResourceNotFoundException`, mapped as today), then the existing `getGameStrict` read check, which returns the same managed entity from the persistence context, then the `game:update` check. `Game` gains `@DynamicUpdate` (`org.hibernate.annotations.DynamicUpdate`), so a non-lifecycle write never re-sends `game_status`. Rule from here on, enforced by Phase 5 review: **every transaction that writes a `Game` row loads it through `findWithLockById` as its first statement.** The writers on HEAD are `updateGame`, the four lifecycle transitions, `cancelGame`, league `rescheduleGame` and `forfeitGame` (`grep -rn "gameRepository.save" src/main`). B5 covers `updateGame` and `cancelGame`; B4.2 and B4.12a cover the rest.
- Produces (test support): `final class GameRowLockGate implements AutoCloseable`, built as `new GameRowLockGate(PlatformTransactionManager, GameRepository, JdbcTemplate, Long gameId)`.
  - `void hold()`: on a background thread, opens a transaction, runs `findWithLockById`, and waits until released.
  - `void awaitWaiters(int n)`: Awaitility, 5s, on `select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'` ≥ n.
  - `void release()` / `close()`.
- Produces: `boolean GameService.isReadable(Game game, PlaygroundPrincipal principal)` — the read check of `getGame` (`GameServiceImpl.java:178-197`) as a non-throwing method (`SecurityUtil.canUserPerformAction`). A null principal is anonymous. `getGame` is reimplemented on it. It is used by `cancelGame`; league code reads through B3.4's `requireReadableLeagueGame`.
- Produces: `Game GameLifecycleService.cancelGame(Long gameId, String reason, PlaygroundPrincipal principal)`; throws `GameNotFoundException` (missing or unreadable), `InsufficientGameRoleException`, `InvalidGameStatusTransitionException`.
- Produces: `record GameCancelledEvent(Long gameId, Long leagueId, Long groupId, Long actorId, String reason, Instant occurredAt) implements GameSubscriptionEvent` (in `core.service.dto.event`); `record GameCancelledEventGraphQLDto(Long gameId, Instant occurredAt) implements GameSubscriptionEventGraphQLDto`.
- Produces: `class InsufficientGameRoleException extends RuntimeException { Long getGameId(); }`; `record InsufficientGameRoleError(String message, Long gameId)`; `record CancelGameInputGraphQLDto(Long gameId, @Size(max = 1000) String reason)`; `record CancelGameResponseGraphQLDto(GameGraphQLDto game)`.
- SDL (verbatim from N3):

```graphql
# G:schema.graphqls, type Mutation, after unfinalizeGameResults
"""Cancel a SCHEDULED game. Owner, editor, group admin (group games) or league admin (league games)."""
cancelGame(input: CancelGameInput!): CancelGameResult!

# G:game.graphqls
input CancelGameInput {
  gameId: ID!
  """Optional, at most 1000 characters."""
  reason: String
}
type CancelGameResponse { game: Game! }
union CancelGameResult = CancelGameResponse | GameNotFoundError | InvalidGameStatusTransitionError | InsufficientGameRoleError
"""The game was cancelled."""
type GameCancelledEvent implements GameEvent { game: Game!  occurredAt: DateTime! }

# G:errors.graphqls
type InsufficientGameRoleError implements Error & AuthorizationError { message: String!  gameId: ID! }
```

- [ ] **Step 1: Write the failing tests**

```java
// GameControllerGraphQlTest (@MockitoBean GameLifecycleService)
@Test void cancelGame_success_returnsCancelGameResponse() { … path("cancelGame.__typename") == "CancelGameResponse" }
@Test void cancelGame_gameNotFound_returnsGameNotFoundError() { when(…cancelGame(eq(5L), any(), any())).thenThrow(new GameNotFoundException(5L)); … gameId == "5" }
@Test void cancelGame_insufficientRole_returnsInsufficientGameRoleError() { … __typename == "InsufficientGameRoleError", gameId == "5" }
@Test void cancelGame_notScheduled_returnsInvalidGameStatusTransitionError() { … currentStatus == "IN_PROGRESS" }
@Test void cancelGame_reasonOver1000Chars_isTopLevelBadRequest() { … errors[0].extensions.classification == "BAD_REQUEST" }
@Test void cancelGame_anonymous_isTopLevelUnauthorized() { … classification == "UNAUTHORIZED" }

// GameLifecycleServiceImplTest
@Test void cancelGame_locksGameFirst() { lifecycle.cancelGame(1L, null, owner); InOrder o = inOrder(gameRepository, permissionService); o.verify(gameRepository).findWithLockById(1L); … }
@Test void cancelGame_publishesGameCancelledEventOnce() { verify(gameEventPublisher).publishAfterCommit(argThat(e -> e instanceof GameCancelledEvent c && c.reason().equals("rain"))); verifyNoMoreInteractions(gameEventPublisher); }

// GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest
@Test void convertsGameCancelledEvent() { assertThat(converter.convert(new GameCancelledEvent(1L, 2L, null, 3L, "r", T))).isEqualTo(new GameCancelledEventGraphQLDto(1L, T)); }

// CoreCancelGameIntegrationTest extends AbstractIntegrationTest
@Test void owner_cancelsCasualGame() { /* __typename CancelGameResponse, game.gameStatus CANCELLED */ }
@Test void groupAdmin_cancelsOccurrenceGame() { /* materialized group game, group admin (not owner) */ }
@Test void leagueAdmin_cancelsLeagueGame_andRostersGetGameCancelledNotification() { /* org admin; awaitNotificationCount(rosterMember, 1) with __typename GameCancelledNotification */ }
@Test void inProgressGame_returnsInvalidGameStatusTransition() { /* currentStatus IN_PROGRESS */ }
@Test void stranger_onReadablePublicGame_getsInsufficientGameRoleError() { /* gameId echoes input */ }
@Test void stranger_onPrivateGame_getsSameGameNotFoundErrorAsNonexistentId() {
    // compare full payloads: {__typename, message, gameId} for PRIVATE id vs Long.MAX_VALUE id — only gameId differs
}
@Test void anonymous_isTopLevelUnauthorized() { }
@Test void gameEventsSubscriber_receivesGameCancelledEvent() {
    // authenticatedWsTester(owner) subscribes gameEvents(gameId) { __typename occurredAt game { gameStatus } }
    // owner cancels → first event __typename == "GameCancelledEvent", game.gameStatus == "CANCELLED"
}
@Test void casualGameCancel_sendsNoLeagueNotification() { /* casual roster member: notifications stays empty after 1s (O9) */ }
@Test void updateGameVsCancel_statusNotReverted() throws Exception {
    // SCHEDULED casual game; gate.hold(); submit owner updateGame(description "x") and owner cancelGame on two threads;
    // gate.awaitWaiters(2); gate.release(); both return their success types
    // JDBC: game_status == 'CANCELLED' AND description == 'x'   (fails without the updateGame lock / @DynamicUpdate)
}

// GameServiceImplTest (existing, Mockito)
@Test void updateGame_locksBeforeReadCheck() { InOrder o = inOrder(gameRepository, permissionService); o.verify(gameRepository).findWithLockById(1L); o.verify(permissionService).hasPermission(any(), any(PermissionActionsOnResource.class)); }

// LeagueNotificationFanoutListenerTest
@Test void onCoreGameCancelled_leagueGame_notifiesRostersMinusActor() { }
@Test void onCoreGameCancelled_nonLeagueGame_publishesNothing() { }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.core.controller.GameControllerGraphQlTest" --tests "com.wilton.playground.core.service.impl.GameLifecycleServiceImplTest" --tests "com.wilton.playground.core.service.impl.GameServiceImplTest" --tests "com.wilton.playground.core.controller.converter.GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest" --tests "com.wilton.playground.integration.CoreCancelGameIntegrationTest" --tests "com.wilton.playground.league.listener.LeagueNotificationFanoutListenerTest"`
Expected: compile failure (`cancelGame`, `GameCancelledEvent` in core not defined).

- [ ] **Step 3: Implement `cancelGame`** in C2 order: `findWithLockById` → `GameNotFoundException` if empty → `isReadable` false → WARN log, `GameNotFoundException` → Cerbos `game:cancel` with `gamePermissionPrincipals.build(principal)` and the `withGameLeague(withGameGroup(gameOwnership…))` enricher → WARN log, `InsufficientGameRoleException` → `next(GameLifecycleEvent.CANCEL)` → save → **one** `gameEventPublisher.publishAfterCommit(new GameCancelledEvent(id, game.getLeagueId(), game.getGroupId(), principal.id(), reason, Instant.now()))`. Controller: `@PreAuthorize("isAuthenticated()") @MutationMapping Object cancelGame(@Argument @Valid CancelGameInputGraphQLDto input, @AuthenticationPrincipal …)`, mapping the three exceptions. Add `GameCancelledEvent` to both sealed `permits` lists, the converter switch and the `GameEvent` switch in `GraphQLConfig`. Delete the league path and its SDL. Repoint the fan-out handler to the core record: `if (event.leagueId() == null) return;`, actor = `event.actorId()`. Add `"core :: service.dto.event"` to the league `allowedDependencies`. Update `GameLifecycleServiceImplTest` setup to stub `findWithLockById` for cancel only (other transitions change in B4). Lock `updateGame` and add `@DynamicUpdate` as specified; create `GameRowLockGate`.

- [ ] **Step 4: Run the tests to verify they pass** (Step 2 command, plus `--tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.integration.LeaguePersonaJourneyIntegrationTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueScheduleServiceImplTest" --tests "com.wilton.playground.league.competition.controller.LeagueScheduleControllerGraphQlTest"`). Expected: PASS. `LeaguePersonaJourneyIntegrationTest.java:190` now hits core `cancelGame`. Also run `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS (`CancelGameResult` has Error and AuthorizationError members; mutation has `@PreAuthorize`).

- [ ] **Step 5: Commit**

```bash
git add -A cerbos/policies src/main src/test
git commit -m "feat(core): cancelGame moves to core with InsufficientGameRoleError and GameCancelledEvent on gameEvents"
```

### Task B5.4: B5 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test`. Expected: all pass, including `ModularityTests`, `SchemaConventionsTest` and the Cerbos-backed integration suites. Record total/passed.
- [ ] **Step 4:** `docker run --rm -v ./cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies`. Expected: exit 0.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): `grep -rn "System\.out\.print" src/main/ --include="*.java"` (no new hits); `grep -rn "e\.getMessage()" src/main/ --include="*.java"` (new hits only on domain exceptions, e.g. `InsufficientGameRoleException`; none on non-domain exceptions, I6 step 4); `grep -rn "password\s*=\s*\"\|sk-\|api_key" src/main/` (no new hits).
- [ ] **Step 6: Phase 5 diff review** (`git diff --stat main...`; checklist: no debug logs, typed errors mapped, `@Transactional` on new service methods, no V1 change in this PR, no wildcard imports). Paste the VERIFICATION REPORT into the PR description, plus the O17 audit list and the policy-table rows shipped (`derived_roles_game.yaml`, `game.yaml` incl. `cancel`/`CANCEL`, `team_instance.yaml`, `individual_participant.yaml`, and the PO-Q3 addition of `game_group_admin`/`game_league_admin` to every `*_stats.yaml` owner/editor rule). Mark ready only when the report says READY.

---

## PR B4 — Result integrity (N1, I11, I10 rename + winner, I4)

**Branch:** `0104-api-client-alignment/b4-result-integrity` · **Depends on:** B3 merged, B5 merged (or in the same release). · **Edits V1 → dev-DB reset note in the PR description.**

**File map**
- Core: `GameLifecycleEvent.java`, `GameStatus.java`, `GameLifecycleService(Impl).java`, `GameEventPublisher(Impl).java`, create `J:core/service/GameFinalizationHook.java`, `J:core/service/dto/event/GameResultChangedEvent.java`, `J:core/controller/dto/event/GameResultChangedEventGraphQLDto.java`.
- Core (PO Q4): create `J:core/service/GameScoreEditHook.java`; modify `GameOutcomeService(Impl).java`, `GameParticipantServiceImpl.java`. League: create `GameResultScoreEditAuditHook.java`.
- Execution order: B4.1 → B4.4, B4.6, B4.7, B4.5, B4.8, B4.8a, B4.9, B4.10, B4.10a, B4.11, B4.12a, B4.12, B4.13.
- League domain/repo: create `GameResultAudit.java`, `GameResultAuditAction.java`, `GameResultAuditRepository.java`, `GameOutcome.java` (moved from `J:common/shared/GameOutcome.java`), `GameOutcomes.java`, `J:league/competition/service/GameResultStateRules.java`, `J:league/competition/service/impl/GameResultFinalizationHook.java`, `J:league/competition/service/dto/ConfirmedGameResult.java`, `J:league/competition/event/GameResultVoidedEvent.java`, `J:league/exception/GameResultNotConfirmedException.java`, `J:league/competition/controller/dto/error/GameResultNotConfirmedError.java`, `VoidGameResultInputGraphQLDto.java`, `VoidGameResultResponseGraphQLDto.java`. Modify `GameResult.java`, `GameResultServiceImpl.java`, `GameResultService.java`, `GameResultController.java`, `GameResultSchemaContributor.java`, `GameResultGraphQLDto.java`, `ConfirmGameResultResponseGraphQLDto.java`, `DisputeGameResultResponseGraphQLDto.java`, `DisputeGameResultInputGraphQLDto.java`, `GameResultDisputedEvent.java`, `LeagueScheduleServiceImpl.java`, `StandingsServiceImpl.java`, `StandingsService.java`, `StandingRow.java`, `StandingRowGraphQLDto.java`, `SeasonController.java:241-247`, `LeagueNotificationFanoutListener.java`, `LeagueNotificationController.java`.
- Notification: `NotificationTemplate.java`, `NotificationToNotificationGraphQLDto.java`, create two `*NotificationGraphQLDto`s; `GraphQLConfig.java:270-326`.
- Schema/policy: `V1__initial_schema.sql:1641-1659`, `G:league/game-result.graphqls`, `G:league/season.graphqls:54-75`, `G:league/notification.graphqls` (after `:251-258`), `P:game_result.yaml:54-69`, `PlaygroundResourceAction.java`.

### Task B4.1: `CONFIRM_RESULT` FSM edge

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/shared/GameLifecycleEvent.java:3-10`, `src/main/java/com/wilton/playground/common/shared/GameStatus.java:5-64`
- Test: `src/test/java/com/wilton/playground/common/shared/GameStatusTest.java`

**Interfaces:**
- Produces: `GameLifecycleEvent.CONFIRM_RESULT`: SCHEDULED, IN_PROGRESS, COMPLETE → FINALIZED. FINALIZED, FORFEITED and CANCELLED throw `InvalidGameStatusTransitionException`.

- [ ] **Step 1: Write the failing test**

```java
@Nested class ConfirmResult {
    @ParameterizedTest @EnumSource(value = GameStatus.class, names = {"SCHEDULED", "IN_PROGRESS", "COMPLETE"})
    void confirmResult_finalizes(GameStatus from) { assertThat(from.next(GameLifecycleEvent.CONFIRM_RESULT)).isEqualTo(GameStatus.FINALIZED); }
    @ParameterizedTest @EnumSource(value = GameStatus.class, names = {"FINALIZED", "FORFEITED", "CANCELLED"})
    void confirmResult_rejected(GameStatus from) { assertThatThrownBy(() -> from.next(GameLifecycleEvent.CONFIRM_RESULT)).isInstanceOf(InvalidGameStatusTransitionException.class); }
}
@Test void finalize_stillCompleteOnly() { /* SCHEDULED/IN_PROGRESS.next(FINALIZE) throw — core finalize rule unchanged */ }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.common.shared.GameStatusTest"`. Expected: compile failure (`CONFIRM_RESULT` missing).
- [ ] **Step 3:** Add the enum value and the three `case CONFIRM_RESULT -> FINALIZED;` arms.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -am "feat(core): CONFIRM_RESULT lifecycle edge to FINALIZED"` (stage only the three files).

### Task B4.2: Game-row lock on every lifecycle transition

**Files:**
- Modify: `GameLifecycleServiceImpl.java` `startGame` `:80-98`, `endGame` `:100-124`, `finalizeGameResults` `:126-138`, `unfinalizeGameResults` `:140-152` (`findById` → `findWithLockById`)
- Modify: `src/main/java/com/wilton/playground/league/competition/service/impl/LeagueScheduleServiceImpl.java` `forfeitGame` `:253-292` (load through `gameRepository.findWithLockById`, keep the existing `gameResultRepository.findWithLockById` after it, O16)
- Test: `GameLifecycleServiceImplTest.java`, `LeagueScheduleServiceImplTest.java`

**Interfaces:**
- Consumes: `GameRepository.findWithLockById` (B5.3).

- [ ] **Step 1: Write the failing tests:** `startGame_loadsWithLock`, `endGame_loadsWithLock`, `finalizeGameResults_loadsWithLock`, `unfinalizeGameResults_loadsWithLock` (each `verify(gameRepository).findWithLockById(id); verify(gameRepository, never()).findById(any());`), and `forfeitGame_locksGameBeforeResult` (`InOrder`: `gameRepository.findWithLockById` then `gameResultRepository.findWithLockById`).
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.core.service.impl.GameLifecycleServiceImplTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueScheduleServiceImplTest"`. Expected: FAIL (`findById` is called).
- [ ] **Step 3:** Switch the loads. Forfeit loads through `gameRepository.findWithLockById`; B4.12a replaces its `requireLeagueGame` not-league check with the read gate. `updateGame` and `cancelGame` already lock (B5.3). Check: `grep -rn "gameRepository.save" src/main/java` and confirm each enclosing method's first game load is `findWithLockById`. `rescheduleGame` is converted in B4.12a; list the result in the PR.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(core): take the game row lock first in every lifecycle transition"`

### Task B4.3: `game_result_audit` table, entity and append-only repository; drop dead dispute columns

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql:1641-1659`: remove `disputed_by_id`, `disputed_at`, `dispute_note` (`:1648-1650`) and `game_result_not_both_confirmed_and_disputed` (`:1656-1657`); insert the DDL below after `:1659`.
- Modify: `src/main/java/com/wilton/playground/league/competition/domain/GameResult.java:50-57,114-136` (drop the three fields and accessors)
- Create: `J:league/competition/domain/GameResultAudit.java`, `J:league/competition/domain/GameResultAuditAction.java`, `J:league/competition/repository/GameResultAuditRepository.java`
- Test: `src/test/java/com/wilton/playground/league/competition/repository/GameResultAuditRepositoryTest.java` (new, extends `AbstractDataJpaTest`)

**Interfaces:**
- DDL (I11 step 5, with two deliberate changes: `'SCORE_EDIT'` in the action CHECK (PO Q4), and `winner_team_instance_id … ON DELETE SET NULL`). The design's bare FK would make `deleteGame` fail on any voided game, because JPA `CascadeType.REMOVE` on `Game.teamInstances` (`Game.java:98`) deletes `team_instance` rows before the `game` row cascades the audit rows (backend review #6). The JSONB snapshot keeps the id.

```sql
CREATE SEQUENCE game_result_audit_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE TABLE game_result_audit (
    id                      BIGINT PRIMARY KEY DEFAULT nextval('game_result_audit_seq'),
    game_id                 BIGINT NOT NULL REFERENCES game(id) ON DELETE CASCADE,
    action                  TEXT NOT NULL,
    actor_id                BIGINT NOT NULL REFERENCES playground_user(id),
    reason                  TEXT,
    winner_team_instance_id BIGINT REFERENCES team_instance(id) ON DELETE SET NULL,
    snapshot                JSONB NOT NULL,
    created_date            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by              BIGINT,
    last_modified_by        BIGINT,
    CONSTRAINT game_result_audit_action_chk CHECK (action IN ('DISPUTE','VOID','UNFINALIZE','SCORE_EDIT')),
    CONSTRAINT game_result_audit_reason_chk CHECK (action <> 'VOID' OR reason IS NOT NULL)
);
CREATE INDEX game_result_audit_game_idx ON game_result_audit (game_id, created_date);
CREATE INDEX game_result_audit_winner_idx ON game_result_audit (winner_team_instance_id) WHERE winner_team_instance_id IS NOT NULL;
```
- Produces: `enum GameResultAuditAction { DISPUTE, VOID, UNFINALIZE, SCORE_EDIT }` (`SCORE_EDIT`: PO decision Q4, written by B4.10a).
- Produces: `GameResultAudit extends AbstractAuditingEntity<Long>`. Sequence id per the convention; `@Enumerated(EnumType.STRING) action`; `@JdbcTypeCode(SqlTypes.JSON) Map<String, Object> snapshot` (precedent `League.java:91`); getters only; `protected` no-arg constructor; `static GameResultAudit of(Long gameId, GameResultAuditAction action, Long actorId, String reason, Long winnerTeamInstanceId, Map<String, Object> snapshot)`.
- Produces: `interface GameResultAuditRepository extends Repository<GameResultAudit, Long> { GameResultAudit save(GameResultAudit audit); }` (append-only; tests read through JDBC).
- Produces: `static Map<String, Object> GameResultAudit.snapshotOf(GameResult row, Long winnerTeamInstanceId)` with keys `reportedById`, `reportedAt` (ISO string), `confirmedById`, `confirmedAt` (ISO or absent), `forfeitWinnerTeamInstanceId` (absent when null), `winnerTeamInstanceId` (absent when null). Build it with a `HashMap` (nullable values).

- [ ] **Step 1: Write the failing tests**

```java
@Test void save_persistsVoidRowWithSnapshot() { /* save VOID with reason "wrong score"; JDBC: action='VOID', reason='wrong score', snapshot->>'reportedById' = '<id>' */ }
@Test void save_voidWithoutReason_violatesCheck() { assertThatThrownBy(() -> { repo.save(of(g, VOID, u, null, null, snap)); em.flush(); }).isInstanceOf(DataIntegrityViolationException.class); }
@Test void deletingTeamInstance_nullsAuditWinner() { /* save audit with winner = ti; delete ti; flush; JDBC winner_team_instance_id IS NULL, row kept */ }
@Test void gameResult_hasNoDisputeColumns() { /* JDBC information_schema.columns for game_result has no disputed_by_id / disputed_at / dispute_note */ }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.league.competition.repository.GameResultAuditRepositoryTest"`. Expected: compile failure.
- [ ] **Step 3:** Apply the DDL, entity, enum and repository; remove the dead fields; fix compile errors in tests that referenced `setDisputed*` (none expected; `grep -rn "Disputed\(ById\|At\)\|DisputeNote" src/` must be empty).
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.league.competition.repository.GameResultRepositoryTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): game_result_audit table (V1) and drop dead dispute columns"`

### Task B4.4: Core `GameFinalizationHook` SPI and the no-authz lifecycle methods

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameFinalizationHook.java`
- Modify: `GameLifecycleService.java`, `GameLifecycleServiceImpl.java:41-53` (constructor), `:115-127` (`unfinalizeGameResults`), plus two new methods
- Test: `GameLifecycleServiceImplTest.java`

**Interfaces:**
- Produces: `interface GameFinalizationHook { void beforeUnfinalize(Long gameId, Long actorId); }` in `core.service` (O2). Javadoc: synchronous, runs inside the unfinalize transaction, after the game lock; a thrown exception rolls the unfinalize back. Why a typed SPI and not a listener: N1 "Unfinalize clear".
- Produces: `GameLifecycleServiceImpl` constructor gains `List<GameFinalizationHook> finalizationHooks` (zero or more; no default bean).
- Produces: `Game finalizeForConfirmedResult(Long gameId)`: `findWithLockById` → `next(CONFIRM_RESULT)` → save → `publishAfterCommit(new GameResultsFinalizedEvent(gameId, Instant.now()))`.
- Produces: `Game unfinalizeForVoidedResult(Long gameId, Long actorId)`: `findWithLockById` → hooks → `next(UNFINALIZE)` → save → `publishAfterCommit(new GameResultsUnfinalizedEvent(gameId, Instant.now()))`.
- Both are `@Transactional` (REQUIRED), make **no** Cerbos call, and carry the Javadoc "Call only after the league module has authorised `game_result:confirm` / `game_result:void`; no controller exposes this."
- `unfinalizeGameResults` invokes the hooks with `principal.id()` after its Cerbos check and before the transition.

- [ ] **Step 1: Write the failing tests**

```java
@Test void finalizeForConfirmedResult_movesScheduledToFinalized_withoutCerbos() { /* game SCHEDULED; result FINALIZED; verifyNoInteractions(permissionService); publishAfterCommit(GameResultsFinalizedEvent) once */ }
@Test void unfinalizeForVoidedResult_runsHooksThenUnfinalizes_withoutCerbos() { InOrder o = inOrder(gameRepository, hookA, hookB); o.verify(gameRepository).findWithLockById(1L); o.verify(hookA).beforeUnfinalize(1L, 9L); o.verify(hookB).beforeUnfinalize(1L, 9L); /* status COMPLETE; publish once */ }
@Test void unfinalizeGameResults_invokesHooksWithPrincipalId() { verify(hookA).beforeUnfinalize(1L, owner.id()); }
@Test void unfinalizeGameResults_hookThrows_propagatesAndDoesNotSaveOrPublish() { doThrow(new IllegalStateException()).when(hookA).beforeUnfinalize(any(), any()); /* thrown; verify(gameRepository, never()).save(any()); verifyNoInteractions(gameEventPublisher) */ }
@Test void noHooks_unfinalizeStillWorks() { /* constructor with List.of() */ }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.core.service.impl.GameLifecycleServiceImplTest"`. Expected: compile failure.
- [ ] **Step 3:** Implement as specified.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.ModularityTests"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(core): GameFinalizationHook SPI and no-authz finalize/unfinalize for league results"`

### Task B4.5: League hook clears confirmation on unfinalize, with an audit row

**Files:**
- Create: `src/main/java/com/wilton/playground/league/competition/service/impl/GameResultFinalizationHook.java` (`@Component implements GameFinalizationHook`)
- Test: `src/test/java/com/wilton/playground/integration/GameResultUnfinalizeIntegrationTest.java` (new), `src/test/java/com/wilton/playground/integration/GameFinalizationHookRollbackIntegrationTest.java` (new, `@Import` of a test hook)

**Interfaces:**
- Consumes: `GameResultRepository.findWithLockById` (`:22-23`), `GameResultAuditRepository.save`, `GameOutcomeService.getGameWinner`.
- Behaviour: `beforeUnfinalize(gameId, actorId)`: `findWithLockById(gameId)`. If the row is present **and** `confirmedAt != null` and the game is not FORFEITED: save audit `UNFINALIZE` (actor, `snapshotOf(row, winner)`), then set `confirmedById = null` and `confirmedAt = null`. Otherwise no-op.

- [ ] **Step 1: Write the failing tests**

```java
// GameResultUnfinalizeIntegrationTest (uses LeagueTestFixtures)
@Test void unfinalize_confirmedLeagueGame_returnsResultToAwaitingConfirm_andWritesAudit() {
    // report (home captain) → confirm (away captain) → owner unfinalizeGameResults
    // game.gameStatus == "COMPLETE", game.outcome == "REPORTED_AWAITING_CONFIRM", result.confirmedAt == null
    // JDBC: one game_result_audit row action='UNFINALIZE', actor_id = owner id
}
@Test void unfinalize_casualGame_unchanged() { /* casual game COMPLETE→FINALIZED→unfinalize: COMPLETE, zero audit rows */ }

// GameFinalizationHookRollbackIntegrationTest
@TestConfiguration static class FailingHook {
    static final Set<Long> FAIL_FOR = ConcurrentHashMap.newKeySet();
    @Bean GameFinalizationHook failingHook() { return (gameId, actorId) -> { if (FAIL_FOR.contains(gameId)) throw new IllegalStateException("hook failure"); }; }
}
@Test void failingHook_rollsBackUnfinalize_andConfirmationSurvives() {
    // confirmed league game; FAIL_FOR.add(gameId); owner unfinalizeGameResults → top-level INTERNAL_ERROR
    // game still FINALIZED, confirmed_at NOT NULL, zero UNFINALIZE audit rows
}
```

**Execution order:** run this task **after B4.7**. Its fixtures need confirm to finalize the game. The task numbers are identifiers; execute B4.1 → B4.4, B4.6, B4.7, B4.5, B4.8, B4.8a, B4.9, B4.10, B4.10a, B4.11, B4.12a, B4.12, B4.13.

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameResultUnfinalizeIntegrationTest" --tests "com.wilton.playground.integration.GameFinalizationHookRollbackIntegrationTest"`. Expected: FAIL (`confirmedAt` still set, outcome CONFIRMED after unfinalize).
- [ ] **Step 3:** Implement the hook.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): unfinalize clears result confirmation with an UNFINALIZE audit row"`

### Task B4.6: I10: `GameOutcome.CONFIRMED`, move to league, derived `winnerTeamInstance`

**Files:**
- Move: `J:common/shared/GameOutcome.java` → `J:league/competition/domain/GameOutcome.java` (rename `CONFIRMED_WIN` → `CONFIRMED`; Javadoc = contract text (c)/(d))
- Create: `J:league/competition/domain/GameOutcomes.java`
- Modify: `J:league/competition/controller/GameResultSchemaContributor.java` `outcome` (`:103-143`), `forfeitWinnerTeamInstance` (`:270-290`) → `winnerTeamInstance`; fix the comment at `:138-139`
- Modify: `J:league/competition/controller/dto/GameResultGraphQLDto.java` (record → identity-equality class, O6)
- Modify: `G:league/game-result.graphqls:9-21` (`winnerTeamInstance`), `:55-78` (enum docs (c)(d)(e)), `:23-29` (`Game.result` doc (b))
- Test: `src/test/java/com/wilton/playground/league/competition/domain/GameOutcomesTest.java` (new), `GameResultSchemaContributorTest.java`, `LeagueGameResultIntegrationTest.java` (CONFIRMED_WIN/forfeitWinnerTeamInstance references)

**Interfaces:**
- Produces: `static GameOutcome GameOutcomes.derive(GameStatus status, GameResult resultOrNull, boolean winnerDerivable)`, a total mapping: FORFEITED→FORFEITED, CANCELLED→CANCELLED, no row→SCORE_ENTERED/NOT_REPORTED by `winnerDerivable`, unconfirmed→REPORTED_AWAITING_CONFIRM, confirmed→CONFIRMED. B2's read gate passes `resultOrNull = null` for unreadable leagues.
- Produces: `@BatchMapping(typeName = "GameResult", field = "winnerTeamInstance") Map<GameResultGraphQLDto, TeamInstanceGraphQLDto>`: forfeit column when present (rows of FORFEITED games), else `gameOutcomeService.getGameWinners(ids)` for the batch, then one `teamInstanceRepository.findAllById`. Use a `HashMap` loop (nullable values).
- Produces: `GameResultGraphQLDto` becomes a `final class` with the same accessor names (`id()`, `reportedById()`, `reportedAt()`, `confirmedById()`, `confirmedAt()`, `forfeitWinnerTeamInstanceId()`) and no `equals`/`hashCode`.
- SDL: replace `forfeitWinnerTeamInstance: TeamInstance` with the I10 `winnerTeamInstance` block verbatim; `CONFIRMED_WIN` → `CONFIRMED`.

- [ ] **Step 1: Write the failing tests**

```java
// GameOutcomesTest
@ParameterizedTest @EnumSource(GameStatus.class)
void derive_isTotal(GameStatus status) { for (GameResult r : rows()) for (boolean w : new boolean[]{true, false}) assertThat(GameOutcomes.derive(status, r, w)).isNotNull(); }
@Test void confirmedRow_isConfirmed() { assertThat(GameOutcomes.derive(GameStatus.FINALIZED, confirmed(), false)).isEqualTo(GameOutcome.CONFIRMED); }
@Test void forfeitedStatus_winsOverRow() { … FORFEITED }

// LeagueGameResultIntegrationTest (update + add)
@Test void confirmedResult_winnerTeamInstance_isDerivedFromScores() { /* 3-1 home → result.winnerTeamInstance.id == homeTi */ }
@Test void forfeit_winnerTeamInstance_isStoredForfeitWinner() { /* replaces forfeitWinnerTeamInstance assertion at :37-54 */ }
@Test void ownerEditsConfirmedGameToTie_winnerTeamInstanceNull() { }
@Test void gameEvents_winnerTeamInstance_followsOwnerScoreEditOnNextPush() {
    // home captain reports 3-1 (unconfirmed); ws subscriber selects game { result { winnerTeamInstance { id } } }
    // owner edits home score to 0 → push 1 → winnerTeamInstance.id == awayTi
    // owner edits home score to 5 → push 2 → winnerTeamInstance.id == homeTi (fails if the record-keyed DataLoader cache is hit, O6)
}
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.league.competition.domain.GameOutcomesTest" --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest" --tests "com.wilton.playground.league.competition.controller.GameResultSchemaContributorTest"`. Expected: compile failure / FAIL.
- [ ] **Step 3:** Implement; the `outcome` resolver delegates to `GameOutcomes.derive`.
- [ ] **Step 4:** Same command. Expected: PASS. The push test uses an **unconfirmed** report: the owner edits the score, and the winner must flip on the next `GameScoreUpdatedEvent`. It therefore does not depend on B4.7.
- [ ] **Step 5:** `git commit -m "feat(leagues): GameOutcome.CONFIRMED and score-derived GameResult.winnerTeamInstance"`

### Task B4.7: Confirming finalizes the game (N1) with C2 read-first and locks

**Files:**
- Create: `src/main/java/com/wilton/playground/league/competition/service/GameResultStateRules.java`, `J:league/competition/service/dto/ConfirmedGameResult.java`
- Modify: `GameResultService.java`, `GameResultServiceImpl.java` `confirm` (`:193-228`), `requireReportableStatus` (`:267-273`)
- Modify: `GameResultController.java:101-121`, `ConfirmGameResultResponseGraphQLDto.java`
- Modify: `G:league/game-result.graphqls:170-172` (`ConfirmGameResultResponse.game`), `:281-288` (+`ScoreNotEnteredError`, O4)
- Test: `GameResultServiceImplTest.java`, `GameResultControllerGraphQlTest.java`, `src/test/java/com/wilton/playground/integration/ConfirmFinalizesIntegrationTest.java` (new)

**Interfaces:**
- Consumes: `LeagueGameReadGate.requireReadableLeagueGame(Long, PlaygroundPrincipal)` (B3.4; already injected into `GameResultServiceImpl` by B3.4), `GameLifecycleService.finalizeForConfirmedResult` (B4.4), `GameRepository.findWithLockById`.
- Produces: `final class GameResultStateRules` (pure static; **B6 consumes**):
  - `boolean isReportableStatus(GameStatus s)`: true for SCHEDULED, IN_PROGRESS, COMPLETE
  - `boolean canConfirm(GameStatus s, GameResult row)`: reportable status AND row present AND `confirmedAt == null`
  - `boolean canDispute(GameStatus s, GameResult row)`: same as `canConfirm`
  - `boolean canVoid(GameStatus s, GameResult row)`: `s == FINALIZED` AND row present AND `confirmedAt != null` AND `forfeitWinnerTeamInstanceId == null`
  - `boolean canForfeit(GameStatus s, GameResult row)`: reportable status AND (row absent OR `confirmedAt == null`)
  - `boolean canReport(GameStatus s, GameResult row)`: reportable status AND row absent
- Produces: `record ConfirmedGameResult(GameResult result, Game game)`; `ConfirmedGameResult GameResultService.confirm(Long gameId, PlaygroundPrincipal principal)`.
- Produces: `record ConfirmGameResultResponseGraphQLDto(GameResultGraphQLDto result, GameGraphQLDto game)`.
- Order inside `confirm`: `gameRepository.findWithLockById` (missing → `GameNotFoundException`) → `requireReadableLeagueGame(gameId, principal)` (non-league, missing or unreadable → the same `GameNotFoundException`) → `game_result:confirm` (deny → WARN + `InsufficientLeagueRoleException`) → `gameResultRepository.findWithLockById` → **row checks before status** (backend review #9): no row → NotReported; `confirmedAt != null` → AlreadyConfirmed. A second confirm on the now-FINALIZED game therefore returns `GameResultAlreadyConfirmedError`. Then `!GameResultStateRules.isReportableStatus` (CANCELLED, FORFEITED, FINALIZED with an unconfirmed row, O5) → `GameNotReportableException` → self-confirm rule (`:215-217`) → `gameOutcomeService.getGameWinner(gameId)` empty → `ScoreNotEnteredException` → set `confirmedBy/At` → save → `finalizeForConfirmedResult(gameId)` → publish existing `GameResultConfirmedEvent` (league ApplicationEvent, not a `GameSubscriptionEvent`) → return both.
- `requireReportableStatus` also rejects FORFEITED (I11 step 3).
- SDL: `ConfirmGameResultResponse` per N1 (description verbatim); `Game.result` doc = contract (b); confirm mutation description gains "Moves the game to FINALIZED."

- [ ] **Step 1: Write the failing tests**

```java
// ConfirmFinalizesIntegrationTest
@ParameterizedTest @ValueSource(strings = {"SCHEDULED", "IN_PROGRESS", "COMPLETE"})
void confirm_movesLeagueGameToFinalized(String from) { /* drive game to `from` via start/end; report; confirm → game.gameStatus FINALIZED, game.outcome CONFIRMED */ }
@ParameterizedTest @EnumSource(SportType.class)
void afterConfirm_ownerScoreEditAllowed_participantDenied(SportType sport) {
    // league game of `sport`; confirmed; owner updateGameParticipant(teamInstance metadata score) → UpdateGameParticipantResponse
    // roster participant (non-captain member) same mutation → top-level FORBIDDEN   (O12)
}
@Test void afterConfirm_participantPerPlayerStatCreateDenied_ownerAllowed() { /* basketball: participant create stats OK before confirm; FORBIDDEN after; owner OK after */ }
@Test void leagueAdminNotOwner_correctsFinalizedScore() { /* B5 game_league_admin: org admin edits score after confirm → success */ }
@Test void confirm_secondConfirm_returnsAlreadyConfirmed() { /* confirm twice (admin second) → GameResultAlreadyConfirmedError, not GameNotReportableError */ }
@Test void confirm_onOwnerFinalizedGame_returnsGameNotReportable() { /* COMPLETE, report, owner finalizeGameResults, confirm → GameNotReportableError gameStatus FINALIZED (O5) */ }
@Test void confirm_tiedScores_returnsScoreNotEntered() { /* report 2-1, owner edits to 2-2, confirm → ScoreNotEnteredError (O4) */ }
@Test void confirm_strangerOnUnlistedLeague_getsGameNotFoundError_identicalToNonexistent() { }
@Test void confirm_responseCarriesFinalizedGame() { /* confirmGameResult { ... on ConfirmGameResultResponse { game { gameStatus outcome } } } */ }
@Test void gameEventsSubscriber_seesFinalizedWithConfirmedOutcome() { /* push __typename GameResultsFinalizedEvent, game.gameStatus FINALIZED, game.outcome CONFIRMED */ }

// GameResultServiceImplTest
@Test void confirm_locksGameBeforeResult() { InOrder: gameRepository.findWithLockById, gameResultRepository.findWithLockById }
@Test void confirm_readDenied_throwsGameNotFound_beforeConfirmCheck() { verify(permissionContext, never()).assertAllowed(any(), any(), eq(CONFIRM)); }
// GameResultControllerGraphQlTest
@Test void confirm_scoreNotEntered_mapsToScoreNotEnteredError() { }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.ConfirmFinalizesIntegrationTest" --tests "com.wilton.playground.league.competition.service.impl.GameResultServiceImplTest" --tests "com.wilton.playground.league.competition.controller.GameResultControllerGraphQlTest"`. Expected: FAIL (status stays SCHEDULED; no `game` on the response).
- [ ] **Step 3:** Implement as specified; update `confirmGameResult` in the controller to build both DTOs and map `ScoreNotEnteredException`.
- [ ] **Step 4:** Same command, plus the B4.5 and B4.6 test classes. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): confirming a result finalizes the game under the game-row lock"`

### Task B4.8: Dispute: unconfirmed-only, captain/admin-only, audited (I11 step 1, 3, 4)

**Files:**
- Modify: `cerbos/policies/game_result.yaml:60-69`: dispute → `derivedRoles: [team_captain_for_game, league_admin]` (remove `league_member`); rewrite the comment (no "hard-deletes", no "any league member")
- Modify: `GameResultServiceImpl.dispute` (`:230-253`), `GameResultService.dispute` (returns `Game`)
- Modify: `J:league/competition/event/GameResultDisputedEvent.java` → `(Long gameId, Long leagueId, Long disputedById, Long reportedById, String note)`
- Modify: `GameResultController.disputeGameResult` (`:123-139`), `DisputeGameResultResponseGraphQLDto` → `(GameGraphQLDto game)`, `DisputeGameResultInputGraphQLDto` → `(Long gameId, @Size(max = 1000) String note)` bound with `@Argument @Valid`
- Modify: `G:league/game-result.graphqls`: `disputeGameResult` description = I11 verbatim (contract (f)); `type DisputeGameResultResponse { game: Game! }`; union per I11 (adds `GameResultAlreadyConfirmedError`, `GameNotReportableError`); `GameResultAlreadyConfirmedError` doc without "To re-report, dispute first"
- Test: `LeagueGameResultIntegrationTest.java` (`disputeGameResult_hardDeletesAndAllowsReReport` `:183-237` rewritten), `src/test/java/com/wilton/playground/integration/GameResultDisputeVoidIntegrationTest.java` (new), `GameResultControllerGraphQlTest.java`

**Interfaces:**
- Consumes: `GameResultStateRules.canDispute`, `GameResultAudit.of/snapshotOf`.
- Order: lock game → `requireReadableLeagueGame` (`GameNotFoundException`) → `game_result:dispute` (`InsufficientLeagueRoleException`) → rate limiter (`:242-244`, unchanged) → lock row → no row → NotReported → confirmed → AlreadyConfirmed → `!GameResultStateRules.canDispute(status, row)` → `GameNotReportableException`. That covers CANCELLED, FORFEITED and an owner-FINALIZED game. The service calls `canDispute` itself, so the mutation and B6.3's `disputeResult` flag share one predicate (backend review #9) → audit `DISPUTE` (actor, `reason = note`, snapshot) → capture `reportedById` → delete → publish `GameResultDisputedEvent` → return the game.

- [ ] **Step 1: Write the failing tests**

```java
@Test void captain_disputesUnconfirmedReport_rowCleared_auditWritten_reReportWorks() { /* response game.result == null; audit action DISPUTE note stored; reportGameResult again → ReportGameResultResponse */ }
@Test void leagueAdmin_disputes() { }
@Test void plainLeagueMember_getsInsufficientLeagueRoleError() { /* policy deny case */ }
@Test void removedCaptain_getsInsufficientLeagueRoleError() { /* B2 membership-filtered captains */ }
@Test void confirmedResult_disputeReturnsAlreadyConfirmed_rowSurvives() { }
@Test void forfeitedGame_disputeReturnsGameNotReportable() { }
@Test void ownerFinalizedGame_unconfirmedReport_disputeReturnsGameNotReportable() { /* agrees with canDispute == false */ }
@Test void strangerOnUnlistedLeague_getsGameNotFoundError() { }
@Test void noteOver1000Chars_isTopLevelBadRequest() { }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameResultDisputeVoidIntegrationTest" --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest" --tests "com.wilton.playground.league.competition.controller.GameResultControllerGraphQlTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement policy, service, controller, SDL.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "fix(leagues): dispute is captain/admin-only, unconfirmed-only and audited"`

### Task B4.8a: `GameResultChangedEvent` on `gameEvents` for report, re-report, dispute and forfeit

Backend review #4: on HEAD a report pushes nothing. `reportWithScore` writes scores through `ParticipantMetadataServiceImpl.updateTeamAggregateScore` (`:378`), which publishes nothing, and `report` publishes only the league `GameResultReportedEvent` ApplicationEvent (`GameResultServiceImpl.java:188`), which is not a `GameSubscriptionEvent`. An open game page therefore never learns that `result`, `outcome` or `viewerCan` changed. Confirm already pushes `GameResultsFinalizedEvent` (B4.4/B4.7) and void pushes `GameResultsUnfinalizedEvent` (B4.9). This task covers the three result changes that move no `gameStatus`.

**Files:**
- Create: `J:core/service/dto/event/GameResultChangedEvent.java`, `J:core/controller/dto/event/GameResultChangedEventGraphQLDto.java`
- Modify: `J:core/service/GameEventPublisher.java`, `J:core/service/impl/GameEventPublisherImpl.java:38-47` (new method beside `publishAfterCommit`), `GameSubscriptionEvent.java` (permits), `GameSubscriptionEventGraphQLDto.java` (permits), `GameSubscriptionEventToGameSubscriptionEventGraphQLDto.java` (case), `J:configuration/graphql/GraphQLConfig.java` (`GameEvent` switch `:200-224`)
- Modify: `G:game.graphqls` (after `GameResultsUnfinalizedEvent` `:1227-1230`)
- Modify: `J:league/competition/service/impl/GameResultServiceImpl.java` (`doReport` after the save `:186-188`; `dispute` after the delete), `J:league/competition/service/impl/LeagueScheduleServiceImpl.java` (`forfeitGame` after the result save `:283-289`)
- Test: `GameEventPublisherImplTest.java`, `GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest.java`, `GameResultServiceImplTest.java`, `src/test/java/com/wilton/playground/integration/GameResultEventsSubscriptionIntegrationTest.java` (new)

**Interfaces:**
- Produces: `record GameResultChangedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent`; `record GameResultChangedEventGraphQLDto(Long gameId, Instant occurredAt) implements GameSubscriptionEventGraphQLDto`.
- Produces: `void GameEventPublisher.publishResultChanged(Long gameId)`, which builds the event with `Instant.now()` and calls `publishAfterCommit` once. It is a core method, so league code never constructs a core event. It needs `core :: service`, already allowed.
- Consumers: `GameResultServiceImpl.doReport` (report, `reportWithScore` and re-report all pass through it), `dispute`, and `LeagueScheduleServiceImpl.forfeitGame` (`:253-292`, after the result upsert; round-2 R4: forfeit moves the game to FORFEITED and today pushes nothing) call `gameEventPublisher.publishResultChanged(gameId)`. They do so in addition to their league ApplicationEvents, and forfeit keeps its existing `GameForfeitedEvent`.
- SDL (for the client plan):

```graphql
"""A league result was reported, re-reported, disputed or forfeited. Re-read Game.gameStatus, Game.result, Game.outcome and Game.viewerCan from `game` (a forfeit also moves gameStatus to FORFEITED)."""
type GameResultChangedEvent implements GameEvent { game: Game!  occurredAt: DateTime! }
```

- [ ] **Step 1: Write the failing tests**

```java
// GameEventPublisherImplTest
@Test void publishResultChanged_publishesOnceAfterCommit() { /* in a TransactionSynchronization test harness: one ApplicationEvent; sink receives after commit only */ }
// GameResultServiceImplTest
@Test void report_publishesResultChanged() { verify(gameEventPublisher).publishResultChanged(1L); }
@Test void dispute_publishesResultChanged() { }
@Test void confirm_doesNotPublishResultChanged() { verify(gameEventPublisher, never()).publishResultChanged(any()); }   // GameResultsFinalizedEvent covers it
// GameResultEventsSubscriptionIntegrationTest
@Test void opposingCaptainSubscriber_receivesGameResultChangedEvent_onReport_withOutcomeAwaitingConfirm() {
    // away-captain ws: gameEvents(gameId){ __typename game { outcome } } ; home captain reportGameResultWithScore
    // → __typename == "GameResultChangedEvent", game.outcome == "REPORTED_AWAITING_CONFIRM"
}
@Test void subscriber_receivesGameResultChangedEvent_onDispute_withResultNull() { }
@Test void subscriber_receivesGameResultChangedEvent_onForfeit_withStatusForfeited() {
    // ws gameEvents(gameId){ __typename game { gameStatus outcome } }; league admin forfeitGame
    // → __typename == "GameResultChangedEvent", game.gameStatus == "FORFEITED", game.outcome == "FORFEITED"
}
// LeagueScheduleServiceImplTest
@Test void forfeitGame_publishesResultChangedOnce() { verify(gameEventPublisher, times(1)).publishResultChanged(gameId); }
```
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.core.service.impl.GameEventPublisherImplTest" --tests "com.wilton.playground.core.controller.converter.GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest" --tests "com.wilton.playground.league.competition.service.impl.GameResultServiceImplTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueScheduleServiceImplTest" --tests "com.wilton.playground.integration.GameResultEventsSubscriptionIntegrationTest"`. Expected: compile failure.
- [ ] **Step 3:** Implement. `SchemaConventionsTest`'s explicit-resolver coverage requires the new `GameEvent` case.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(core): GameResultChangedEvent on gameEvents for result report, dispute and forfeit"`

### Task B4.9: `voidGameResult` (I11 step 2, 4; N1 void unfinalizes)

**Files:**
- Modify: `cerbos/policies/game_result.yaml` (new rule `actions: [void]`, `derivedRoles: [league_admin]`), `PlaygroundResourceAction.java` (`VOID`)
- Create: `J:league/exception/GameResultNotConfirmedException.java`, `J:league/competition/controller/dto/error/GameResultNotConfirmedError.java`, `J:league/competition/controller/dto/VoidGameResultInputGraphQLDto.java`, `.../VoidGameResultResponseGraphQLDto.java`, `J:league/competition/event/GameResultVoidedEvent.java`
- Modify: `GameResultService(Impl).java`, `GameResultController.java`
- Modify: `G:league/game-result.graphqls` (mutation, input, response, error, union, verbatim from I11)
- Test: `GameResultDisputeVoidIntegrationTest.java`, `GameResultControllerGraphQlTest.java`

**Interfaces:**
- Produces: `Game GameResultService.voidResult(Long gameId, String reason, PlaygroundPrincipal principal)`.
- Produces: `record GameResultVoidedEvent(Long gameId, Long leagueId, Long actorId, String reason, Long winnerTeamInstanceId, List<Long> sourceLeagueTeamIds)`.
- Produces: `record VoidGameResultInputGraphQLDto(Long gameId, @NotBlank @Size(max = 1000) String reason)`; `record VoidGameResultResponseGraphQLDto(GameGraphQLDto game)`; `record GameResultNotConfirmedError(String message, Long gameId)`.
- Order: lock game → `requireReadableLeagueGame` (`GameNotFoundException`) → `game_result:void` (`InsufficientLeagueRoleException`) → lock row → no row → NotReported → `confirmedAt == null` → NotConfirmed → `!canVoid` (FORFEITED or not FINALIZED) → `GameNotReportableException` → derive winner → audit `VOID` (reason, winner, snapshot) → `delete(row)` → `gameResultRepository.flush()` → `gameLifecycleService.unfinalizeForVoidedResult(gameId, principal.id())` → publish `GameResultVoidedEvent` → return the game.
- SDL (I11 verbatim): `voidGameResult(input: VoidGameResultInput!): VoidGameResultResult!`, `input VoidGameResultInput { gameId: ID!  reason: String! }`, `type VoidGameResultResponse { game: Game! }`, `type GameResultNotConfirmedError implements Error { message: String!  gameId: ID! }`, `union VoidGameResultResult = VoidGameResultResponse | GameNotFoundError | GameResultNotReportedError | GameResultNotConfirmedError | GameNotReportableError | InsufficientLeagueRoleError`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void leagueAdmin_voidsConfirmedResult_gameComplete_rowGone_auditVoidWithReason() { /* game.gameStatus COMPLETE, game.result null, outcome SCORE_ENTERED; audit VOID reason, winner_team_instance_id = home; zero UNFINALIZE rows */ }
@Test void captain_void_getsInsufficientLeagueRoleError() { /* policy deny */ }
@Test void unconfirmed_void_getsNotConfirmed() { }
@Test void noResult_void_getsNotReported() { }
@Test void forfeited_void_getsGameNotReportable() { }
@Test void strangerOnUnlistedLeague_void_getsGameNotFoundError() { }
@Test void blankReason_isTopLevelBadRequest() { }
@Test void gameEventsSubscriber_seesCompleteAfterVoid() { /* GameResultsUnfinalizedEvent, game.gameStatus COMPLETE */ }
@Test void anonymous_void_isTopLevelUnauthorized() { }
@Test void deleteGame_afterVoid_succeeds() { /* owner deleteGame on the voided (COMPLETE) game → DeleteGameResponse; audit rows gone with the game */ }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameResultDisputeVoidIntegrationTest" --tests "com.wilton.playground.league.competition.controller.GameResultControllerGraphQlTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): voidGameResult for league admins audits, clears and unfinalizes"`

### Task B4.10: Dispute and void notifications (I11 step 6)

**Files:**
- Modify: `J:notification/domain/NotificationTemplate.java` (+`GAME_RESULT_DISPUTED`, `GAME_RESULT_VOIDED`), `J:notification/controller/converter/NotificationToNotificationGraphQLDto.java` (two cases)
- Create: `J:notification/controller/dto/GameResultDisputedNotificationGraphQLDto.java`, `.../GameResultVoidedNotificationGraphQLDto.java` (mirror `GameResultConfirmedNotificationGraphQLDto`)
- Modify: `J:configuration/graphql/GraphQLConfig.java:270-326` (two `Notification` cases)
- Modify: `J:league/listener/LeagueNotificationFanoutListener.java` (two `@ApplicationModuleListener` handlers after `:249-260`), `J:league/shared/controller/LeagueNotificationController.java` (after `:437-455`: `game`, `disputedBy`, `voidedBy` batch mappings and the `note` resolver below)
- Modify: `G:league/notification.graphqls` after `:251-258`: both types, I11 verbatim except the `note` description, which becomes `"""The disputer's note (at most 1000 characters). Null when none was given, or when you and the disputer have blocked each other in either direction."""`
- Test: `LeagueNotificationFanoutListenerTest.java`, `NotificationToNotificationGraphQLDtoTest.java`, `LeagueNotificationIntegrationTest.java`

**Interfaces:**
- Token maps: disputed `{gameId, disputedById, note?}` (note only when non-null; the stored row always keeps it); voided `{gameId, voidedById, reason}`.
- Recipients: disputed → `{reportedById} ∪ recipients.leagueAdmins(leagueId)` minus the actor; voided → `recipients.gameCaptains(gameId)` minus the actor.
- Note gating (PO decision Q5: send the dispute, withhold the note across a block): `@BatchMapping(typeName = "GameResultDisputedNotification", field = "note") Map<GameResultDisputedNotificationGraphQLDto, String> note(List<…> sources, @ContextValue(required = false) BlockedUserContext blockedUserContext)` returns `null` when `BlockedUserContext.orEmpty(blockedUserContext).isBlocked(dto.getDisputedById())`. `BlockedUserContextImpl` is bidirectional (`findByBlockerIdOrBlockedId`), so this covers blocks in either direction. The DTO keeps the stored note (O22). Use a `HashMap` loop, since values are nullable.

- [ ] **Step 1: Write the failing tests:** `onDisputed_notifiesReporterAndLeagueAdmins_minusActor`, `onVoided_notifiesBothCaptains_minusActor`, converter round-trips for both templates (null note → `note == null`), and an integration test `notificationEventsSubscriber_receivesDisputedAndVoided_withResolvedTypename`: an `authenticatedWsTester(reporter)` on `notificationEvents` selects `__typename … on GameResultDisputedNotification { note disputedBy { id } }`, and the reporter gets `GameResultDisputedNotification`; the captain gets `GameResultVoidedNotification` with `reason`. Plus the block cases (`LeagueNotificationIntegrationTest`):

```java
@Test void dispute_reporterBlockedDisputer_notificationDelivered_noteNull() { /* reporter blocks away captain; dispute with note "wrong score" → reporter's notification exists, note == null, disputedBy resolves per existing user gating */ }
@Test void dispute_disputerBlockedReporter_noteNull() { /* reverse direction */ }
@Test void dispute_noBlock_noteDelivered() { /* note == "wrong score" */ }
@Test void dispute_adminRecipientNotBlocked_seesNote_whileBlockedReporterDoesNot() { }
```
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.league.listener.LeagueNotificationFanoutListenerTest" --tests "com.wilton.playground.notification.controller.converter.NotificationToNotificationGraphQLDtoTest" --tests "com.wilton.playground.integration.LeagueNotificationIntegrationTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement. `SchemaConventionsTest`'s implementer-coverage check now requires the two new `case`s.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): GameResultDisputed/Voided notifications; dispute note withheld across blocks"`

### Task B4.10a: Audit manager score edits on confirmed league games (PO decision Q4)

PO decision Q4: a manager's score edit on a FINALIZED league game that has a confirmed result writes a `SCORE_EDIT` audit row. No notification is sent; captains get no signal (accepted, O23). The only existing signal is `GameScoreUpdatedEvent(gameId, occurredAt, participantId, participationType)` (`J:core/service/dto/event/GameScoreUpdatedEvent.java`), published at `GameParticipantServiceImpl.java:385,439`. It carries no actor and no before/after scores, while `actor_id` and `snapshot` are NOT NULL. The capture therefore happens at the write site through a synchronous core SPI, mirroring `GameFinalizationHook` so it commits or rolls back with the edit (same rationale as N1).

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameScoreEditHook.java`, `J:league/competition/service/impl/GameResultScoreEditAuditHook.java` (`@Component implements GameScoreEditHook`)
- Modify: `J:core/service/GameOutcomeService.java`, `J:core/service/impl/GameOutcomeServiceImpl.java` (expose team scores; the private `loadScores` `:133` already reads them per sport)
- Modify: `J:core/service/impl/GameParticipantServiceImpl.java`: `updateTeamInstance` `:355-391` and `updateTeamInstances` `:393-445`, around the `participantMetadataService.updateTeamMetadata` calls (`:375-378`, `:430-433`); the constructor gains `List<GameScoreEditHook>`
- Test: `GameParticipantServiceImplTest.java`, `GameOutcomeServiceImplTest.java`, `src/test/java/com/wilton/playground/integration/ScoreEditAuditIntegrationTest.java` (new)

**Interfaces:**
- Produces: `interface GameScoreEditHook { void afterTeamScoreEdit(Long gameId, Long actorId, Map<Long, Integer> scoresBefore, Map<Long, Integer> scoresAfter); }` in `core.service`. It is synchronous, runs inside the edit's transaction, and a thrown exception rolls the edit back. It is injected as `List<GameScoreEditHook>`, with no default bean (same as `GameFinalizationHook`).
- Produces: `Map<Long, Integer> GameOutcomeService.getTeamScores(Long gameId)` (teamInstanceId → aggregate score, the values `resolveWinner` compares; empty when the game is missing).
- Call site rule: only when the request's metadata is not omitted **and** `game.getGameStatus() == FINALIZED` **and** `game.getLeagueId() != null`. Read `before = getTeamScores(gameId)` before `updateTeamMetadata`; read `after` after it (the JPQL query auto-flushes the pending metadata write). Call every hook with `principal.id()`, and only when `before` differs from `after`. In the batch path, once per affected game after all its team instances are updated.
- League hook: `gameResultRepository.findById(gameId)` (no lock; append-only insert). Only when the row exists, `confirmedAt != null` and `forfeitWinnerTeamInstanceId == null`, `gameResultAuditRepository.save(GameResultAudit.of(gameId, SCORE_EDIT, actorId, null, winnerAfter, snapshot))`. The snapshot is `{"scoresBefore": {tiId: n}, "scoresAfter": {tiId: n}, "winnerBefore": id|absent, "winnerAfter": id|absent}`, with winners derived from the two maps by the same rule as `resolveWinner`. Otherwise no-op.

- [ ] **Step 1: Write the failing tests**

```java
// GameParticipantServiceImplTest
@Test void updateTeamInstance_finalizedLeagueGame_callsHookWithBeforeAfterAndActor() { }
@Test void updateTeamInstance_notFinalized_orCasual_orMetadataOmitted_noHookCall() { }
@Test void updateTeamInstance_scoresUnchanged_noHookCall() { }
@Test void updateTeamInstance_hookThrows_propagates() { }
// ScoreEditAuditIntegrationTest (LeagueTestFixtures; real Cerbos)
@Test void ownerEditsConfirmedGame_writesScoreEditAudit_withBeforeAfterScores() {
    // report 3-1, confirm (FINALIZED); owner sets home score to 0
    // JDBC: one game_result_audit row action='SCORE_EDIT', actor_id = owner,
    //       snapshot->'scoresBefore'->>'<homeTi>' = '3', snapshot->'scoresAfter'->>'<homeTi>' = '0', winner_team_instance_id = awayTi
    // and no new notification for either captain (awaitNotificationCount unchanged after 1s)
}
@Test void leagueAdminEditsConfirmedGame_writesScoreEditAudit() { /* B5 game_league_admin actor */ }
@Test void editBeforeConfirm_noAudit() { }
@Test void editAfterVoid_noAudit() { /* void → COMPLETE, row gone */ }
@Test void casualFinalizedGame_edit_noAudit() { }
```
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.core.service.impl.GameParticipantServiceImplTest" --tests "com.wilton.playground.core.service.impl.GameOutcomeServiceImplTest" --tests "com.wilton.playground.integration.ScoreEditAuditIntegrationTest"`. Expected: compile failure.
- [ ] **Step 3:** Implement the SPI, `getTeamScores`, the call sites and the league hook.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.integration.GameParticipantIntegrationTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): audit manager score edits on confirmed league games"`

### Task B4.11: Standings (I4 + N1)

**Files:**
- Modify: `J:league/competition/service/impl/StandingsServiceImpl.java:34-106`, `J:league/competition/service/StandingsService.java` (Javadoc), `J:league/competition/service/dto/StandingRow.java`, `J:league/competition/controller/dto/StandingRowGraphQLDto.java`, `J:league/competition/controller/SeasonController.java:241-247`
- Modify: `G:league/season.graphqls:54-75` (`Season.standings` doc and `StandingRow`, I4 verbatim)
- Test: `src/test/java/com/wilton/playground/league/competition/service/impl/StandingsServiceImplTest.java`, `LeagueGameResultIntegrationTest.java`

**Interfaces:**
- Produces: `record StandingRow(Long teamId, String teamName, int rank, int wins, int losses, int gamesPlayed, Double winPct)`. `teamName` is Java-only, for the comparator; `winPct` is null when `gamesPlayed == 0`.
- Produces: `record StandingRowGraphQLDto(Long teamId, int rank, int wins, int losses, int gamesPlayed, Double winPct)` (no `draws`).
- Produces: `static List<StandingRow> StandingsServiceImpl.rank(List<StandingRow> unranked)` (package-private, pure). Sort by winPct DESC (nulls last), wins DESC, losses ASC, `teamName` case-insensitive ASC, teamId ASC. Standard competition rank (1,2,2,4), shared iff (winPct, wins, losses) are equal.
- Algorithm: seed rows from `leagueTeamRepository.findBySeasonIdAndArchivedAtIsNull(seasonId)`. Aggregate raw rows (`GameResultRepository.findStandingsRawRows`, unchanged). Per game: FORFEITED with null forfeit winner → exclude + `log.warn("standings_game_excluded seasonId={} gameId={} reason={}", seasonId, gameId, "FORFEIT_WITHOUT_RESULT")`; non-forfeit with empty winner → exclude + WARN `CONFIRMED_TIE`; `gameRows.size() != 2` → skip (existing defensive branch). An archived team with ≥1 counting game is added by loading `leagueTeamRepository.findByIdIn(missingIds)`. Then `rank(...)`. Keep `@Transactional(readOnly = true)`.

- [ ] **Step 1: Write the failing tests**

```java
// StandingsServiceImplTest
@Test void zeroGameTeams_present_withNullWinPct() { }
@Test void rank_sharesTiesAndSkips_1_2_2_4() { /* A 3-0, B 2-1, C 2-1, D 0-3 → ranks 1,2,2,4 */ }
@Test void rank_tieBreakDisplayOrder_nameCaseInsensitiveThenId() { /* "alpha"(id 9) before "Bravo"(id 2), same rank */ }
@Test void archivedTeamWithGames_present_archivedTeamWithoutGames_absent() { }
@Test void forfeitWithoutResultRow_excluded_notDraw() { /* neither team gets a game played */ }
@Test void confirmedTie_excluded() { }
@Test void noRawRows_returnsSeededZeroRows() { /* early return removed */ }
// LeagueGameResultIntegrationTest
@Test void ownerEditFlipsWinnerAfterConfirm_flipsStandings_tieRemovesGame() { }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.league.competition.service.impl.StandingsServiceImplTest" --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement; inject `LeagueTeamRepository` into `StandingsServiceImpl`.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): standings include every team with server-side rank and nullable winPct"`

### Task B4.12: Concurrency: lifecycle writers serialise on the game row

**Files:**
- Test: `src/test/java/com/wilton/playground/integration/GameLockConcurrencyIntegrationTest.java` (new)

**Interfaces:**
- Consumes: `GameRowLockGate` (B5.3), `LeagueTestFixtures`, `JdbcTemplate` (autowired), Awaitility.

- [ ] **Step 1: Write the tests** (they pass only if every path takes the game lock first; temporarily reverting B4.7's lock line must make the first test fail or flake):

```java
@Test void confirmVsCancel_exactlyOneTerminalState_noLostUpdate() throws Exception {
    // fixture: SCHEDULED league game; home captain reported 3-1; away captain = confirmer; league admin A (owner) cancels
    String c, x;
    try (GameRowLockGate gate = new GameRowLockGate(txManager, gameRepository, jdbc, gameId)) {
        gate.hold();
        Future<String> confirm = pool.submit(() -> typename(awayCaptain, CONFIRM_DOC, "confirmGameResult"));
        Future<String> cancel  = pool.submit(() -> typename(owner, CANCEL_DOC, "cancelGame"));
        gate.awaitWaiters(2);
        gate.release();
        c = confirm.get(10, SECONDS); x = cancel.get(10, SECONDS);
    }
    String status = jdbc.queryForObject("select game_status from game where id = ?", String.class, gameId);
    Timestamp confirmedAt = jdbc.queryForObject("select confirmed_at from game_result where id = ?", Timestamp.class, gameId);
    if (status.equals("FINALIZED")) {
        assertThat(c).isEqualTo("ConfirmGameResultResponse"); assertThat(x).isEqualTo("InvalidGameStatusTransitionError"); assertThat(confirmedAt).isNotNull();
    } else {
        assertThat(status).isEqualTo("CANCELLED"); assertThat(x).isEqualTo("CancelGameResponse"); assertThat(c).isEqualTo("GameNotReportableError"); assertThat(confirmedAt).isNull();
    }
}
@Test void voidVsOwnerUnfinalize_noDeadlock_consistentState() throws Exception {
    // same gate pattern; confirmed league game; admin voids, owner unfinalizes
    // both futures complete within 10s (no deadlock)
    // final game_status == COMPLETE and no game_result row OR (unfinalize won: void returned GameResultNotConfirmedError, row present with confirmed_at null)
    // exactly one of {VOID, UNFINALIZE} audit rows exists
}
@Test void updateGameVsConfirm_statusNotReverted() throws Exception {
    // SCHEDULED league game, unconfirmed 3-1 report; gate.hold(); owner updateGame(description "moved indoors") ∥ away captain confirm;
    // gate.awaitWaiters(2); gate.release(); both return success types
    // JDBC: game_status == 'FINALIZED', description == 'moved indoors', game_result.confirmed_at NOT NULL   (backend review #3)
}
@Test void rescheduleVsCancel_statusNotReverted() throws Exception {
    // SCHEDULED league game; admin rescheduleGame ∥ owner cancelGame through the gate
    // if cancel won first: reschedule returns InvalidScheduleInputError and status CANCELLED;
    // if reschedule won first: start_date moved AND status CANCELLED. Never SCHEDULED at the end.
}
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest"`. Expected: PASS on the B4 branch (the gate guarantees both writers queue on the row lock). Run after B4.12a, because `rescheduleVsCancel` needs reschedule's lock.
- [ ] **Step 3:** Sanity check: temporarily change `GameResultServiceImpl.confirm` back to `gameRepository.findById`. Re-run; expected: `gate.awaitWaiters(2)` times out, or the CANCELLED branch sees `confirmedAt != null`. Revert.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** `git commit -m "test(leagues): game-row lock serialises confirm/cancel and void/unfinalize"`

### Task B4.12a: C2 read-first for `rescheduleGame` and `forfeitGame`

Cross-plan gap: B3.4 covers `report` and `reportWithScore`; B4.7–B4.9 cover confirm/dispute/void. Nothing covered these two.

**Files:**
- Modify: `J:league/competition/service/impl/LeagueScheduleServiceImpl.java`: `rescheduleGame` `:212-232`, `forfeitGame` `:253-292`, and `requireLeagueGame` `:338-344` (deleted once both callers use the gate); the constructor gains B3.4's `LeagueGameReadGate`
- Modify: `J:league/competition/controller/LeagueScheduleController.java`: `rescheduleGame` and `forfeitGame` map `GameNotFoundException` → `GameNotFoundError` (already present for forfeit at `:168-169`; check reschedule)
- Test: `src/test/java/com/wilton/playground/integration/LeagueScheduleReadFirstIntegrationTest.java` (new), `LeagueScheduleServiceImplTest.java`

**Interfaces:**
- Consumes: B3.4 `LeagueGameReadGate.requireReadableLeagueGame(Long gameId, PlaygroundPrincipal principal) → Game`. It checks `game:read` (enriched principal) AND `game_result:read`, and returns `GameNotFoundException` for missing, non-league or unreadable games (backend review #5b/#5c). Also consumes `GameRepository.findWithLockById`.
- Order in both methods: `gameRepository.findWithLockById(gameId)` (empty → `GameNotFoundException`) → `requireReadableLeagueGame(gameId, principal)` → load `League` → existing `league:update` assert (`InsufficientLeagueRoleException`) → lifecycle (`rescheduleGame`: SCHEDULED only; `forfeitGame`: FSM + `GameResultStateRules.canForfeit`) → target validation (forfeit winner team instance belongs to the game) → write.

- [ ] **Step 1: Failing tests**

```java
@Test void reschedule_strangerOnUnlistedLeague_getsGameNotFound() { }
@Test void forfeit_privateGameInPublicLeague_stranger_getsGameNotFound() { /* PUBLIC league passes league:read, PRIVATE game fails game:read → GameNotFoundError, not InsufficientLeagueRoleError (#5b) */ }
@Test void reschedule_casualGameId_getsGameNotFound_identicalToNonexistentId() { /* compare {__typename, message} for a PRIVATE casual id vs Long.MAX_VALUE; only gameId differs (#5c) */ }
@Test void forfeit_casualGameId_getsGameNotFound() { }
@Test void forfeit_memberWithoutUpdate_getsInsufficientLeagueRole() { /* member of a PUBLIC league, PUBLIC game */ }
@Test void confirm_casualGameId_getsGameNotFound() { /* gate rule shared with B4.7 */ }
```
- [ ] **Step 2: Run, expect FAIL**: `./gradlew test --tests "com.wilton.playground.integration.LeagueScheduleReadFirstIntegrationTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueScheduleServiceImplTest"`.
- [ ] **Step 3: Implement** the order above with the gate. Grep: `grep -rn "is not a league-scoped game" src/main` returns no hits on a read-reachable path.
- [ ] **Step 4: Run, expect PASS**: same command plus `--tests "com.wilton.playground.integration.GameResultDisputeVoidIntegrationTest" --tests "com.wilton.playground.integration.ConfirmFinalizesIntegrationTest"`.
- [ ] **Step 5: Commit**: `fix(leagues): authorize-before-reveal for reschedule and forfeit via the league game read gate`

### Task B4.13: B4 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test`. Expected: all pass (`ModularityTests`, `SchemaConventionsTest`, all integration suites). Also `grep -rn "CONFIRMED_WIN\|forfeitWinnerTeamInstance\|common.shared.GameOutcome\|draws" src/main src/test`. Expected: no hits (except `OccurrenceRsvp*` "draws" in an unrelated sense; confirm by reading).
- [ ] **Step 4:** `docker run --rm -v ./cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies`. Expected: exit 0.
- [ ] **Step 5:** Phase 4 greps as in B5.4 Step 5.
- [ ] **Step 6:** Phase 5 checklist including **"Flyway migrations are correct (V1 file)"**: `game_result_audit` after `game_result`, dead columns gone, a fresh `./gradlew test` replays V1 cleanly. PR description: VERIFICATION REPORT; the **dev-DB reset note** (Global Constraints wording); policy-table row shipped (`game_result.yaml`: dispute narrowed, `void`/`VOID`); open issues O2, O4, O5, O6, O7, O12, O13 linked for the reviewer.

---

## PR B6 — I2 phase 1: `Game.viewerCan`, `ChatRoom.viewerCan`

**Branch:** `0104-api-client-alignment/b6-viewer-can` · **Depends on:** B4 and B5 merged.

**File map**
- Core: create `J:core/service/GameCapabilityService.java`, `J:core/service/impl/GameCapabilityServiceImpl.java`, `J:core/service/dto/GameCapabilities.java`, `J:core/controller/dto/GameViewerCanGraphQLDto.java`, `J:core/controller/converter/GameCapabilitiesToGameViewerCanGraphQLDto.java`; modify `GameController.java` (one `@BatchMapping`), `G:game.graphqls`.
- League: modify `GameResultSchemaContributor.java` (`:208-254` replaced by six mappings), `GameResultService(Impl).java`, `LeaguePrincipalAttributes.java`, `GameResultServiceImpl`/`LeagueScheduleServiceImpl` (use `GameResultStateRules`), `G:league/game-result.graphqls`; create `J:league/competition/service/dto/LeagueGameCapabilities.java`.
- Notification: create `J:notification/service/dto/ChatRoomCapabilities.java`, `J:notification/controller/dto/ChatRoomViewerCanGraphQLDto.java`; modify `ChatRoomService(Impl).java`, `ChatRoomController.java:327-378`, `G:chat.graphqls:145-215`.

### Task B6.1: Core `GameCapabilityService`

**Files:**
- Create: `J:core/service/GameCapabilityService.java`, `J:core/service/impl/GameCapabilityServiceImpl.java`, `J:core/service/dto/GameCapabilities.java`
- Test: `src/test/java/com/wilton/playground/core/service/impl/GameCapabilityServiceImplTest.java` (new)

**Interfaces:**
- Produces: `Map<Long, GameCapabilities> GameCapabilityService.capabilitiesFor(Collection<Long> gameIds, PlaygroundPrincipal principal)`, `@Transactional(readOnly = true)` (O11). `null` principal (anonymous) → every game `GameCapabilities.none(game)` without a Cerbos call. Unknown ids are omitted.
- Produces: `record GameCapabilities(Long gameId, Long leagueId, Long groupId, GameStatus gameStatus, boolean update, boolean delete, boolean start, boolean end, boolean cancel, boolean finalizeResults, boolean unfinalizeResults, boolean manageEditors, boolean invite, boolean enterStats, boolean enterOwnStats, boolean join, boolean addParticipants, boolean addMedia, boolean moderateMedia)` with `static GameCapabilities none(Game game)`.
- One `permissionService.hasPermission(gamePermissionPrincipals.build(principal), List<PermissionActionsOnResource>)` call per invocation, through the real batch overload, which forwards principal attributes after the precondition hotfix. Per game the call holds:
  - `game` resource (ownership + read context, `withGameLeague(withGameGroup(…))`): UPDATE, DELETE, START, END, CANCEL, ADD_EDITOR (O3), SEND_INVITATION
  - `team-instance` (TEAM games) with `teamInstanceContext(…, memberUserIds = List.of(), …, gameStatus)`: CREATE (addParticipants), ADD_USER (join)
  - `individual-participant` (INDIVIDUAL games) with `participant_user_id = viewer`: CREATE (join)
  - stat resource `STAT_RESOURCE_BY_SPORT.get(sportType)`, **twice**, with distinct ids:
    - Both resources use the B5.2a shape: `withGameLeague(withGameGroup(statisticContext(…)))`.
    - "any player": `statisticContext(…, gameStatus, statEntryMode, targetUserId = null)`, so there is no `target_user_id` and the SELF_REPORT rule cannot match: CREATE → `enterStats`. That is owner, editor, group admin or league admin in any state (PO Q3, B5.2a), or a participant in OPEN mode while not FINALIZED.
    - "own row": `statisticContext(…, targetUserId = viewer)`: CREATE → `enterOwnStats`, ANDed with "viewer is a participant of the game". That is a SELF_REPORT or OPEN participant while not FINALIZED, or a participant who is also owner/editor.
  - `game_media` with `gameMediaContext` and no creator: CREATE (addMedia), DELETE (moderateMedia)

  Use distinct synthetic resource ids per kind (e.g. `game:<id>`, `team-instance:game-<id>`, `stats-any:<id>`, `stats-own:<id>`) so the result map keys do not collide.
- State guards ANDed in the service, where `terminal = gameStatus ∈ {CANCELLED, FORFEITED}` (client review #7):
  - `start` ⇐ SCHEDULED; `end` ⇐ IN_PROGRESS; `cancel` ⇐ SCHEDULED
  - `finalizeResults` ⇐ `update` ∧ COMPLETE; `unfinalizeResults` ⇐ `update` ∧ FINALIZED
  - `join` ⇐ ¬terminal ∧ not FINALIZED ∧ viewer not already a participant
  - `update`, `delete`, `addParticipants`, `invite`, `enterStats`, `enterOwnStats`, `addMedia` ⇐ ¬terminal
  - `manageEditors` and `moderateMedia` carry no state term
  - The FINALIZED lock for non-managers on `enterStats`/`enterOwnStats`/`join` comes from Cerbos (`game_status != "FINALIZED"` terms), not from Java.
- Client contract for stats (decision relayed by the coordinator, client review #3): a stats row for user U is editable iff `enterStats || (enterOwnStats && U == viewer)`. The add-stats picker offers every roster user iff `enterStats`, else only the viewer iff `enterOwnStats`. Group and league admins get `enterStats = true` (PO Q3, B5.2a; O18 resolved).
- `STAT_RESOURCE_BY_SPORT`: `Map<SportType, String>` with BASKETBALL→"basketball-stats", FOOTBALL→"football-offensive-stats", BASEBALL→"baseball-batting-stats", TENNIS→"tennis-stats", VOLLEYBALL→"volleyball-stats", PICKLEBALL→"pickleball-stats". All ten stat policies have identical rules (verified), so the first resource per sport is representative. Core cannot import `statistic`, hence the literal map.

- [ ] **Step 1: Write the failing tests** (Mockito; `permissionService.hasPermission(any(), anyList())` answers from a stub table)

```java
@Test void anonymous_allFalse_noCerbosCall() { verifyNoInteractions(permissionService); }
@Test void singleHasPermissionCallForManyGames() { service.capabilitiesFor(List.of(1L, 2L, 3L), owner); verify(permissionService, times(1)).hasPermission(any(), anyList()); }
@ParameterizedTest @EnumSource(GameStatus.class)
void stateGuards(GameStatus s) {
    // all Cerbos true, viewer not yet a participant; terminal = s in {CANCELLED, FORFEITED}
    // start == (s==SCHEDULED), end == (s==IN_PROGRESS), cancel == (s==SCHEDULED),
    // finalizeResults == (s==COMPLETE), unfinalizeResults == (s==FINALIZED),
    // join == (!terminal && s!=FINALIZED),
    // update == delete == addParticipants == invite == enterStats == addMedia == !terminal,
    // manageEditors == moderateMedia == true
}
@Test void enterStats_usesStatResourceWithoutTarget_enterOwnStats_usesViewerTarget() { /* captured requests: one stat resource lacks target_user_id, the other has target_user_id == viewer */ }
@Test void enterOwnStats_falseForNonParticipant_evenIfCerbosAllows() { }
@Test void manageEditors_usesAddEditorAction() { /* captured request contains ADD_EDITOR, not UPDATE, for manageEditors */ }
@Test void everySportHasStatResource() { assertThat(GameCapabilityServiceImpl.STAT_RESOURCE_BY_SPORT.keySet()).containsExactlyInAnyOrder(SportType.values()); }
@Test void statResourceNamesExistInCerbosPolicies() throws IOException {
    // read cerbos/policies/*.yaml, collect `resource: "<x>"` values; assert every map value is among them
}
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.core.service.impl.GameCapabilityServiceImplTest"`. Expected: compile failure.
- [ ] **Step 3:** Implement. Ownership, participants and invitees are resolved per game with the existing `GameOwnershipResolver`, `GameParticipantUserIdResolver` and `GameInviteeResolver`. List pages never select `viewerCan` (I2 step 9), so batches stay small.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(core): GameCapabilityService computes game viewer capabilities in one Cerbos batch"`

### Task B6.2: `Game.viewerCan` (core fields) with parity tests

**Files:**
- Create: `J:core/controller/dto/GameViewerCanGraphQLDto.java`, `J:core/controller/converter/GameCapabilitiesToGameViewerCanGraphQLDto.java`
- Modify: `J:core/controller/GameController.java` (beside `:220-260` batch mappings), `G:game.graphqls` (new type + `extend type Game`)
- Test: `src/test/java/com/wilton/playground/integration/GameViewerCanIntegrationTest.java` (new)

**Interfaces:**
- Consumes: `GameCapabilityService.capabilitiesFor`.
- Produces: `class GameViewerCanGraphQLDto` (identity equality): getters/setters for the 15 core flags plus the Java-only carriers `gameId`, `leagueId`, `groupId`, `gameStatus` (**B6.3 consumes**).
- Produces: `@BatchMapping(typeName = "Game", field = "viewerCan") Map<GameGraphQLDto, GameViewerCanGraphQLDto> viewerCan(List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal)`.
- SDL: the I2 `type GameViewerCan { … }` block, verbatim except for these descriptions (O3, client reviews #3 and #7):

```graphql
  """game:update AND gameStatus not CANCELLED/FORFEITED."""
  update: Boolean!
  """game:delete AND gameStatus not CANCELLED/FORFEITED."""
  delete: Boolean!
  """game:add_editor (owner only)."""
  manageEditors: Boolean!
  """game:send_invitation AND gameStatus not CANCELLED/FORFEITED."""
  invite: Boolean!
  """May enter or edit stats for ANY player (per-sport *_stats:create without a target: owner, editor, group admin or league admin in any state, or a participant in OPEN mode while not FINALIZED). False on CANCELLED/FORFEITED."""
  enterStats: Boolean!
  """May enter or edit the viewer's OWN stats row (per-sport *_stats:create targeting the viewer, viewer is a participant: SELF_REPORT or OPEN mode while not FINALIZED). False on CANCELLED/FORFEITED. A row for user U is editable iff enterStats || (enterOwnStats && U is the viewer)."""
  enterOwnStats: Boolean!
  """individual_participant:create / team_instance:add_user for the viewer themself; not FINALIZED, CANCELLED or FORFEITED; false when already a participant."""
  join: Boolean!
  """team_instance:create for others (owner, editor, group/league admin) AND gameStatus not CANCELLED/FORFEITED."""
  addParticipants: Boolean!
  """game_media:create AND gameStatus not CANCELLED/FORFEITED."""
  addMedia: Boolean!
```
  plus `extend type Game { viewerCan: GameViewerCan! }`. Totals: 15 core fields + 6 league fields = 21.

- [ ] **Step 1: Write the failing tests**

```java
// All cases run through the real PermissionServiceImpl batch overload and Cerbos (no mocked PermissionService).
@Test void owner_scheduledCasualGame() { /* update delete start cancel manageEditors invite enterStats addParticipants addMedia moderateMedia == true; end finalizeResults unfinalizeResults == false */ }
@Test void stranger_publicGame_onlyJoinAndNothingElse() { /* join true (PUBLIC, not FINALIZED); all manager flags false */ }
@Test void anonymous_allFalse() { /* query{} branch */ }
@Test void groupAdmin_groupGame_managerFlags() { /* derived-role flag via principal attrs in the BATCH call: update start cancel enterStats true; delete manageEditors false. Fails if the batch-permission hotfix is reverted */ }
@Test void leagueAdmin_leagueGame_managerFlags() { /* game_league_admin (B5) via the batch call: update start cancel addParticipants enterStats true */ }
@Test void leagueAdmin_finalizedLeagueGame_enterStatsTrue() { /* PO Q3: admins keep stat entry after FINALIZED */ }
@Test void finalizedGame_joinFalse_unfinalizeTrueForOwner() { }
@Test void cancelledPublicGame_joinUpdateDeleteInviteAddParticipantsAddMediaEnterStatsFalse_forOwnerAndStranger() { /* client review #7 */ }
@Test void forfeitedLeagueGame_sameFlagsFalse() { }
@Test void openModeParticipant_enterStatsTrue_enterOwnStatsTrue() { }
@Test void selfReportParticipant_enterStatsFalse_enterOwnStatsTrue() { /* client review #3 */ }
@Test void selfReportParticipant_finalized_bothFalse_ownerBothTrue() { }
// Parity: true flag ⇒ mutation returns no authorization/state error
@Test void parity_start() { /* fixture where start==true → startGame returns StartGameResponse */ }
@Test void parity_end() { } @Test void parity_cancel() { } @Test void parity_finalizeResults() { } @Test void parity_unfinalizeResults() { }
@Test void parity_update() { } @Test void parity_delete() { } @Test void parity_manageEditors() { /* addGameEditor succeeds */ }
@Test void parity_invite() { } @Test void parity_join() { } @Test void parity_addParticipants() { } @Test void parity_addMedia() { } @Test void parity_moderateMedia() { }
@Test void parity_enterStats() { /* OPEN participant, and separately a league admin, create basketball stats for ANOTHER player → success */ }
@Test void parity_enterOwnStats() { /* SELF_REPORT participant creates own stats → success; for another player → FORBIDDEN (why enterStats is false) */ }
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest"`. Expected: FAIL (field undefined).
- [ ] **Step 3:** Implement the DTO, converter (`@Component Converter<GameCapabilities, GameViewerCanGraphQLDto>`) and batch mapping, filling the map with a `HashMap` loop.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(core): Game.viewerCan capability object"`

### Task B6.3: League `GameViewerCan` extension; delete `viewerCanReportResult/ConfirmResult`

**Files:**
- Modify: `J:league/competition/controller/GameResultSchemaContributor.java` (delete `:208-254`; add six mappings)
- Modify: `J:league/competition/service/GameResultService.java`, `.../impl/GameResultServiceImpl.java`
- Create: `J:league/competition/service/dto/LeagueGameCapabilities.java`
- Modify: `J:league/security/LeaguePrincipalAttributes.java:33-37` (new key)
- Modify: `J:league/competition/service/impl/LeagueScheduleServiceImpl.java` (`rescheduleGame` `:212-232`, `forfeitGame` guard via `GameResultStateRules`), `GameResultServiceImpl` (report/confirm/dispute/void use `GameResultStateRules`)
- Modify: `G:league/game-result.graphqls:1-7` (header (a), O7), `:30-41` (delete the two fields), add `extend type GameViewerCan { … }` verbatim from I2
- Test: `GameResultSchemaContributorTest.java`, `src/test/java/com/wilton/playground/integration/LeagueGameViewerCanIntegrationTest.java` (new)

**Interfaces:**
- Consumes: `GameViewerCanGraphQLDto` carriers, `LeagueService.readableLeagueIds`, `LeaguePermissionContext.isAllowedMany`, `GameResultStateRules`, membership-filtered captains (B2).
- Produces: `record LeagueGameCapabilities(boolean reportResult, boolean confirmResult, boolean disputeResult, boolean voidResult, boolean reschedule, boolean forfeit)` with `NONE`.
- Produces: `Map<Long, LeagueGameCapabilities> GameResultService.leagueGameCapabilities(Set<Long> gameIds, PlaygroundPrincipal principal)`, `@Transactional(readOnly = true)`. Memo: `principal.getAttribute(LeaguePrincipalAttributes.ATTR_LEAGUE_GAME_CAPABILITIES, ConcurrentHashMap::new)` → `ConcurrentMap<Long, LeagueGameCapabilities>`. Misses: games batch → league games only → `readableLeagueIds` (unreadable → NONE) → `findAllByIdIn` result rows → **one** `isAllowedMany` with per game `game_result` resource {REPORT, CONFIRM, DISPUTE, VOID} and `league` resource {UPDATE} (reschedule/forfeit) → AND state rules: `reportResult = report ∧ canReport`; `confirmResult = confirm ∧ canConfirm ∧ (reportedById ≠ viewer ∨ viewer is league admin)`; `disputeResult = dispute ∧ canDispute`; `voidResult = void ∧ canVoid`; `reschedule = league:update ∧ status == SCHEDULED`; `forfeit = league:update ∧ canForfeit`. A `null` principal (anonymous) → NONE without a call.
- Produces: `ATTR_LEAGUE_GAME_CAPABILITIES = "league.gameCapabilities"`.
- Produces: six `@BatchMapping(typeName = "GameViewerCan", field = "<flag>") Map<GameViewerCanGraphQLDto, Boolean> <flag>(List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal)`, each delegating to `leagueGameCapabilities(ids, principal)`. **No** `BatchLoaderRegistry` DataLoader (C3, skeptic-2).
- Header (a): replace the `viewerCanReportResult`, `viewerCanConfirmResult` mention with "Viewer capabilities live on `Game.viewerCan` (`GameViewerCan`, extended below)".

- [ ] **Step 1: Write the failing tests**

```java
// GameResultSchemaContributorTest (Mockito): sixFlags_oneServiceCallPerBatch — verify(gameResultService, times(6)).leagueGameCapabilities(...) and service-level test below
// GameResultServiceImplTest
@Test void leagueGameCapabilities_oneIsAllowedManyCall_memoisedAcrossSixFields() { /* call 6× with same ids & principal → verify(permissionContext, times(1)).isAllowedMany(any(), anyList()) */ }
@Test void leagueGameCapabilities_unreadableLeague_allFalse_noCerbos() { }
@Test void leagueGameCapabilities_twoGamesSameLeague_oneLeagueResource_noDuplicateKey() { /* captor: exactly one `league` resource for the shared league; no Collectors.toMap IllegalStateException (backend review #11) */ }
// LeagueGameViewerCanIntegrationTest. Real Cerbos and the real batch overload, never a mocked PermissionService/LeaguePermissionContext.
// The captain and league-admin cases exercise team_captain_for_game / league_admin, which read principal attributes and therefore
// fail if the batch-permission hotfix is reverted.
@Test void homeCaptain_scheduledGame_reportTrue_confirmFalse() { }
@Test void awayCaptain_afterHomeReport_confirmAndDisputeTrue_reportFalse() { }
@Test void reporterCaptain_cannotConfirmOwnReport_flagFalse() { }
@Test void leagueAdmin_confirmedGame_voidTrue_disputeFalse_forfeitFalse_rescheduleFalse() { }
@Test void leagueAdmin_scheduledGame_rescheduleAndForfeitTrue() { }
@Test void strangerOnUnlistedLeague_allLeagueFlagsFalse() { }
@Test void casualGame_allLeagueFlagsFalse() { }
@Test void viewerCanReportResultField_removed() { /* selecting Game.viewerCanReportResult → validation error FieldUndefined */ }
// parity: reportResult, confirmResult, disputeResult, voidResult, reschedule, forfeit — each true fixture ⇒ mutation success type
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.LeagueGameViewerCanIntegrationTest" --tests "com.wilton.playground.league.competition.service.impl.GameResultServiceImplTest" --tests "com.wilton.playground.league.competition.controller.GameResultSchemaContributorTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement; refactor the service guards (report/confirm/dispute/void/forfeit/reschedule) to call `GameResultStateRules` so the flags and the mutations share one predicate (I2 step 4).
- [ ] **Step 4:** Same command plus the B4 integration classes (`ConfirmFinalizesIntegrationTest`, `GameResultDisputeVoidIntegrationTest`, `LeagueGameResultIntegrationTest`). Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(leagues): league GameViewerCan flags via one memoised Cerbos batch; drop viewerCanReport/ConfirmResult"`

### Task B6.4: `viewerCan` over `gameEvents` (I2 step 6)

**Files:**
- Test: `src/test/java/com/wilton/playground/integration/GameViewerCanSubscriptionIntegrationTest.java` (new)

- [ ] **Step 1: Write the tests**

```java
@Test void statusChange_flipsStartAndEnd_inPush() { /* owner ws; startGame → push game.viewerCan.start false, end true */ }
@Test void opposingCaptain_confirmResultFlipsFalseToTrue_afterReport_thenBothFalse_afterConfirm() {
    // away-captain ws selects __typename + game { viewerCan { reportResult confirmResult disputeResult } }
    // owner edits a score → GameScoreUpdatedEvent push: confirmResult false (nothing reported yet)
    // home captain reportGameResultWithScore → GameResultChangedEvent push (B4.8a): confirmResult true, disputeResult true
    // away confirms → GameResultsFinalizedEvent push: reportResult false, confirmResult false, disputeResult false
}
@Test void opposingCaptain_disputeFlipsConfirmBackToFalse() { /* after report, away captain disputes → GameResultChangedEvent push: confirmResult false, reportResult true */ }
@Test void anonymousSubscriber_viewerCanAllFalse_viewerLeagueRoleNull() { /* unauthenticatedWsTester on PUBLIC league game */ }
```
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.GameViewerCanSubscriptionIntegrationTest"`. Expected: PASS. A missing push after report means B4.8a's `publishResultChanged` is not called. A stale value means the memo is not cleared per event (P0) or a cached DataLoader was introduced. Fix the code, not the test.
- [ ] **Step 3:** `git commit -m "test(core): viewerCan re-resolves per gameEvents push"`

### Task B6.5: `ChatRoom.viewerCan`; deprecate `canMessage`

**Files:**
- Create: `J:notification/service/dto/ChatRoomCapabilities.java`, `J:notification/controller/dto/ChatRoomViewerCanGraphQLDto.java`
- Modify: `J:notification/service/ChatRoomService.java`, `.../impl/ChatRoomServiceImpl.java`, `J:notification/controller/ChatRoomController.java:327-378`
- Modify: `G:chat.graphqls:145-215` (`ChatRoomViewerCan` type; `viewerCan: ChatRoomViewerCan!` on the interface and both implementers; `canMessage` deprecated)
- Test: `ChatRoomServiceImplTest.java`, `src/test/java/com/wilton/playground/integration/ChatRoomViewerCanIntegrationTest.java` (new), `ChatRoomControllerGraphQlTest.java`

**Interfaces:**
- Produces: `record ChatRoomCapabilities(boolean sendMessage, boolean addMember, boolean removeMember, boolean rename, boolean leave, boolean updateMemberRole)` with `NONE`.
- Produces: `Map<Long, ChatRoomCapabilities> ChatRoomService.capabilitiesFor(Collection<Long> chatRoomIds, PlaygroundPrincipal principal)`, `@Transactional(readOnly = true)`: one room load, one `chatRoomMemberRepository.findByChatRoomIdIn`, one mutual-follow batch for DMs (logic moved out of the controller's `canMessage`), one `hasPermission` batch with `chat-room` resources (`chatRoomMemberList` enricher) for actions ADD, REMOVE, UPDATE, LEAVE, PROMOTE. Rules:
  - non-member → NONE
  - `sendMessage` = member ∧ (DM ⇒ mutual follow)
  - DM, `LeagueChatRoom` and `CasualGroupChatRoom` (`instanceof` on the entity) → every management flag false
  - otherwise `addMember` = ADD, `removeMember` = REMOVE, `rename` = UPDATE, `updateMemberRole` = PROMOTE, `leave` = LEAVE ∧ viewer role ≠ OWNER
- Produces: `class ChatRoomViewerCanGraphQLDto` (identity equality, six boolean properties).
- Produces: `@BatchMapping(typeName = "ChatRoom", field = "viewerCan") Map<ChatRoomGraphQLDto, ChatRoomViewerCanGraphQLDto> viewerCan(List<ChatRoomGraphQLDto> rooms, @ContextValue(required = false) PlaygroundPrincipal principal)`. Existing `canMessage` mapping (`:327-378`) delegates to `capabilitiesFor(...).sendMessage()` for DMs.
- SDL: I2 `ChatRoomViewerCan` block verbatim; `canMessage: Boolean! @deprecated(reason: "Use viewerCan.sendMessage")`.

- [ ] **Step 1: Write the failing tests**

```java
// ChatRoomViewerCanIntegrationTest
@Test void groupRoomOwner_allManagementTrue_leaveFalse() { /* chatViewerCan_ownerCannotLeave */ }
@Test void groupRoomMember_sendAndLeaveTrue_managementFalse() { }
@Test void directMessage_mutualFollow_onlySendMessage() { /* chatViewerCan_directMessage_onlySendMessage */ }
@Test void directMessage_brokenFollow_sendMessageFalse_canMessageFalse() { }
@Test void leagueRoomAdmin_managementAllFalse_sendTrue() { /* N6 */ }
@Test void casualGroupRoomAdmin_managementAllFalse() { }
@Test void viewerCan_resolvesOnBothImplementersViaInterfaceSelection() { /* chatRoom(id){ viewerCan { sendMessage } } for DM and group */ }
// parity: addMember, removeMember, rename, leave, updateMemberRole, sendMessage — true ⇒ mutation success type
```

- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.ChatRoomViewerCanIntegrationTest" --tests "com.wilton.playground.notification.service.impl.ChatRoomServiceImplTest" --tests "com.wilton.playground.notification.controller.ChatRoomControllerGraphQlTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement. If Spring GraphQL does not apply an interface-level `@BatchMapping(typeName = "ChatRoom")` to the implementers (the `viewerCan_resolvesOnBothImplementers…` test returns null), register the same method twice with `typeName = "DirectMessageChatRoom"` and `"GroupChatRoom"` and note it in the PR.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.integration.ChatRoomIntegrationTest" --tests "com.wilton.playground.integration.LeagueChatSyncIntegrationTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(chat): ChatRoom.viewerCan; deprecate DirectMessageChatRoom.canMessage"`

### Task B6.6: B6 ready gate

- [ ] Steps 1–5 as B5.4 Steps 1–5. No V1 change in this PR (`git diff main --stat -- src/main/resources/db` is empty).
- [ ] Step 6: Phase 5 review; PR description lists the SDL added/removed (see the Return summary), O3/O10/O11 decisions, and "client C3 must deploy before B6b".

---

## PR B6a — Archived league/group chat becomes read-only

**Branch:** `0104-api-client-alignment/b6a-archived-chat-read-only` · **Depends on:** B6 merged. · **Edits V1 → dev-DB reset note.**

### Task B6a.1: `read_only_at` and `markReadOnly` on archive

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql:213-223` (add `read_only_at TIMESTAMPTZ` to `CREATE TABLE chat_room`)
- Modify: `J:notification/domain/ChatRoom.java` (`Instant readOnlyAt` + getter, `markReadOnly(Instant)` setting it only if null)
- Modify: `J:notification/service/ChatRoomService.java`, `.../impl/ChatRoomServiceImpl.java`
- Modify: `J:league/listener/LeagueChatRoomSyncListener.java:29-110` (two `@ApplicationModuleListener` handlers)
- Test: `LeagueChatRoomSyncListenerTest.java`, `LeagueChatSyncIntegrationTest.java`

**Interfaces:**
- Produces: `void ChatRoomService.markReadOnly(Long chatRoomId)`, `@Transactional`, idempotent.
- Handlers: `on(LeagueArchivedEvent)` → `leagueChatRoomLookup.getChatRoomId(leagueId)`; `on(GroupArchivedEvent)` → `groupChatRoomLookup.getChatRoomId(groupId)`; null room → `log.warn(...)` and return (mirrors `:53-58`). They live in league, never in notification (notification's `allowedDependencies` exclude league).

- [ ] **Step 1: Write the failing tests:** `onLeagueArchived_marksRoomReadOnly`, `onGroupArchived_marksRoomReadOnly`, `onLeagueArchived_noRoom_logsAndSkips` (unit). Integration `archiveLeague_setsChatRoomReadOnlyAt`: archiveLeague, then Awaitility on JDBC `read_only_at IS NOT NULL`.
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.league.listener.LeagueChatRoomSyncListenerTest" --tests "com.wilton.playground.integration.LeagueChatSyncIntegrationTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same command plus `ModularityTests`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(chat): archiving a league or group marks its chat room read-only"`

### Task B6a.2: Send rejection and `sendMessage AND NOT read_only`

**Files:**
- Create: `J:notification/exception/ChatRoomReadOnlyException.java`, `J:notification/controller/dto/error/ChatRoomReadOnlyError.java`
- Modify: `J:notification/service/impl/ChatMessageServiceImpl.java:203-225` (check after the room load and read/membership check, before the DM mutual-follow check), `J:notification/controller/ChatMessageController.java:160-172`, `ChatRoomServiceImpl.capabilitiesFor` (`sendMessage` ∧ `readOnlyAt == null`)
- Modify: `G:chat.graphqls:409` (`union SendChatMessageResult = SendChatMessageResponse | ChatRoomNotFoundError | MutualFollowRequiredError | ChatRoomReadOnlyError`); add the type (O15) and update the `ChatRoomViewerCan.sendMessage` description to "Viewer is a member and the room is not read-only. DMs also require the mutual follow."
- Test: `ChatMessageServiceImplTest.java`, `ChatRoomViewerCanIntegrationTest.java`, `ChatMessageIntegrationTest.java`

**Interfaces:**
- Produces: `class ChatRoomReadOnlyException extends RuntimeException { Long getChatRoomId(); }`; `record ChatRoomReadOnlyError(String message, Long chatRoomId)`; SDL `type ChatRoomReadOnlyError implements Error { message: String!  chatRoomId: ID! }`.

- [ ] **Step 1: Write the failing tests:** `sendChatMessage_readOnlyRoom_returnsChatRoomReadOnlyError` (integration: archive league, then a member sends → `__typename == "ChatRoomReadOnlyError"`); `viewerCan_sendMessageFalse_onArchivedLeagueRoom`; unit `sendChatMessage_readOnly_throwsBeforeSave` (`verify(chatMessageRepository, never()).save(any())`).
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.notification.service.impl.ChatMessageServiceImplTest" --tests "com.wilton.playground.integration.ChatMessageIntegrationTest" --tests "com.wilton.playground.integration.ChatRoomViewerCanIntegrationTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(chat): reject sends to read-only rooms with ChatRoomReadOnlyError"`

### Task B6a.3: B6a ready gate

- [ ] Steps 1–5 as B5.4 Steps 1–5.
- [ ] Step 6: Phase 5 checklist incl. "Flyway migrations are correct (V1 file)". PR description carries the **dev-DB reset note**, the VERIFICATION REPORT, O14 and O15.

---

## PR B6b — Remove `DirectMessageChatRoom.canMessage`

**Branch:** `0104-api-client-alignment/b6b-remove-can-message` · **Depends on:** client **C3 deployed** (C3 stops selecting `canMessage`; selecting a removed field fails validation for every chat query).

### Task B6b.1: Delete the deprecated field

**Files:**
- Modify: `G:chat.graphqls` (delete `canMessage` and its description from `DirectMessageChatRoom`)
- Modify: `J:notification/controller/ChatRoomController.java` (delete the `canMessage` `@BatchMapping`)
- Modify: `J:notification/controller/converter/DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto.java:18` (drop the comment that references `canMessage`). Keep `memberUserIds` only if `capabilitiesFor` still reads it; otherwise remove it from `DirectMessageChatRoomGraphQLDto`.
- Test: `ChatRoomViewerCanIntegrationTest.java`

- [ ] **Step 1: Write the failing test:** `canMessageField_removed` (selecting `... on DirectMessageChatRoom { canMessage }` → validation error `FieldUndefined`).
- [ ] **Step 2:** `./gradlew test --tests "com.wilton.playground.integration.ChatRoomViewerCanIntegrationTest"`. Expected: FAIL (field still resolves).
- [ ] **Step 3:** Delete. `grep -rn "canMessage" src/` → only test assertions of its absence.
- [ ] **Step 4:** Same command plus `--tests "com.wilton.playground.integration.ChatRoomIntegrationTest"`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(chat)!: remove deprecated DirectMessageChatRoom.canMessage"`

### Task B6b.2: B6b ready gate

- [ ] Steps 1–6 as B5.4. The PR description confirms the C3 deploy (link) and that no V1 change is included.

---

## Self-review notes

- **PO decisions (2026-10-24, `recommendations-review.md`):** Q3 admin stat entry → B5.2a (+ B6.1/B6.2 `enterStats`); Q4 SCORE_EDIT audit → B4.3 CHECK + B4.10a; Q5 dispute note withheld across blocks → B4.10.
- **Spec coverage:** N2b → B5.1–B5.2; N3 → B5.3; N1 → B4.1, B4.2, B4.4, B4.5, B4.7, B4.12; I11 steps 1–6, 8–9 → B4.3, B4.8, B4.9, B4.10, B6.3 (step 0 is B2's); I10 rename + winner → B4.6 (read gate is B2's); I4 → B4.11; I2 phase 1 → B6.1–B6.5; B6a → B6a.1–2; B6b → B6b.1. §4 policy rows for B5 (`derived_roles_game`, `game` incl. `cancel`, `team_instance`, `individual_participant`) and B4 (`game_result`) are covered. Contract text (a) → B6.3, (b)–(e) → B4.6/B4.7, (f) → B4.8.
- **Adversarial-review fixes applied (2026-10-21):**
  - Batch-permission hotfix is a precondition, and the B6 tests use the real batch path (backend #1).
  - `updateGame` lock + `@DynamicUpdate` in B5.3, plus the writer rule and four concurrency pins (#3).
  - B4.8a `GameResultChangedEvent` (#4).
  - B4.7–B4.9 and B4.12a use B3.4's `LeagueGameReadGate`, which gives `game:read` ∧ `game_result:read` and turns non-league ids into NotFound (#5b/c).
  - Audit FK `ON DELETE SET NULL` (#6).
  - Confirm checks the row before the status; dispute uses `canDispute` (#9).
  - Consumed table aligned with plan-backend-B1-B3 (`LeagueTestFixtures`, `configuration.graphql.SchemaConventionsTest`, `requireReadable` 3-arg, `isAllowedMany` anonymous semantics) (#10).
  - Terminal-status guards (client #7).
  - `enterStats` / `enterOwnStats` split (client #3).
- **Type consistency:** `findWithLockById`, `isReadable`, `LeagueGameReadGate.requireReadableLeagueGame`, `GameFinalizationHook.beforeUnfinalize(Long, Long)`, `GameScoreEditHook.afterTeamScoreEdit(Long, Long, Map, Map)`, `GameOutcomeService.getTeamScores(Long)`, `GameResultAuditAction.SCORE_EDIT`, `GameResultStateRules.*`, `GameEventPublisher.publishResultChanged(Long)`, `GameRowLockGate`, `GameViewerCanGraphQLDto` carriers (15 core flags) and `leagueGameCapabilities(Set<Long>, PlaygroundPrincipal)` are each defined once (Interfaces) and reused by name downstream.
- **Proportion:** bodies appear only for the FSM test table, the derived-role YAML, the audit DDL and the concurrency test, where the spec or the lock semantics pin them; everything else is signatures, rules and assertions.
