# 0104 API/client alignment — Backend PRs B1–B3 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the first three backend PRs of design §4: B1 (hotfix: restore `Game.viewerGameRole`, read-gated `viewerLeagueRole`, Cerbos-derived `League.viewerIsAdmin`), B2 (read-path security fixes), B3 (I6 error-union convention, C9 default type resolver, Rule 0 reorders).

**Architecture:** All league read gating funnels through one `LeagueService.readableLeagueIds` (batched via a new non-throwing `LeaguePermissionContext.isAllowedMany`, memoised in `PlaygroundPrincipal.attributes()` from B2). Result unions resolve through one name-based `ClassNameTypeResolver` registered as the GraphQL default type resolver (B3); the 13 explicit interface resolvers in `GraphQLConfig` stay. A `SchemaConventionsTest` (created in B2, extended in B3) pins the conventions so B4–B8 inherit them.

**Tech Stack:** Java 25, Spring Boot 4.1 / Spring GraphQL 2.0, Spring Modulith, Cerbos (Testcontainer), PostgreSQL/PostGIS + Flyway (V1 edited in place), JUnit 5 + Mockito + AssertJ, Gradle + Spotless (Palantir).

**Spec:** `.claudedoc/0104-api-client-alignment/design.md` (ratified; §2 conventions C1–C12, §3 issues I1, I3, I6, I10, I11 step 0, N2a, N4, N5, N6, N8, N9, §3a skill alignment, §4 sequencing, policy table, backend ready gate).

Path shorthands as in the design: `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`. All paths are relative to the backend repo root `/home/kevinlee/workspace/playground/playground-backend`.

## Preconditions (before B1 branches)

1. **P0 merged** (design §4, not planned here): the uncommitted WebSocket principal work in the backend working tree — new `J:configuration/graphql/SubscriptionEventPrincipalInstrumentation.java`, `PlaygroundPrincipal.withEmptyAttributes()`, the per-operation `SecurityContext` in `AuthenticationGraphQlInterceptor`, and the `LeagueNotificationIntegrationTest` additions. B2's memo (I10) and every subscription test below depend on it.
2. **`0102-leagues/league-read-cerbos` merged to `main`.** That branch carries d33c54c6 (`LeagueService.findReadableByIds`, `LeaguePermissionContext.leagueResource`, `Game.league` gating) and 6ffbf84f (nullable notification links). Neither is on `main` today (`git log main..0102-leagues/league-read-cerbos`), and B1 builds directly on both. The P0 changes currently sit uncommitted on top of that branch — do not stash or reset them; they merge as their own PR.
3. **Batch-permission hotfix merged** (branch `fix/batch-permission-principal-attributes`, standalone, ahead of P0 and B1; not planned here). Today `PermissionServiceImpl.hasPermission(PermissionPrincipal, List<…>)` builds the Cerbos principal with `initPrincipal` (id + roles) and never copies `permissionPrincipal.getAttributes()`, unlike the single-resource overload (`PermissionServiceImpl.java:45-48`), so every derived role (`league_member`, `league_admin`, `org_admin`, `team_captain_for_game`, `game_group_admin`) silently fails in batch calls. Every `isAllowedMany` consumer in this plan depends on the fix. The regression pins are `batchLeagueRead_unlistedLeague_memberAndNonMemberOrgAdminCanRead` (B1.3) and `orgAdminWithoutMembership_isAdmin` (B1.4): both go through the batch overload with a derived role and fail if the attributes are dropped again.
4. Every B branch is cut from an up-to-date `main` after its predecessor merges.

## Global Constraints

- Backend `CLAUDE.md`: `@Autowired` on every bean constructor; no `@RequestScope`; no wildcard or inline fully-qualified imports; converters for DTOs; derived queries before `@Query`; `Optional` only on repository/service finders; `HashMap` + loop (not `Collectors.toMap`) when batch values may be null; edit files with Edit/Write only (no `sed -i`, heredocs).
- Schema changes go into `src/main/resources/db/migration/V1__initial_schema.sql` in place (no V2). A PR that edits V1 states in its description: "Dev DB must be dropped and recreated before deploy (Flyway checksum)."
- Ids are sequences (`CREATE SEQUENCE … INCREMENT BY 50`), not IDENTITY (§3a impl-7; `jpa-patterns:30` is stale).
- `@MockitoBean`, never `@MockBean` (removed in Boot 4; §3a impl-10). Unit tests: `MockitoAnnotations.openMocks(this)` + manual constructor injection + `@Nested` + AssertJ.
- Field resolvers reachable anonymously take `@ContextValue(required = false) PlaygroundPrincipal principal` and treat `null` (and `SecurityConstants.ANONYMOUS_USER_ID`) as anonymous (C3, impl-20).
- One principal per Cerbos batch call; league checks build it with `LeaguePermissionContext.buildPrincipal` (C3).
- Cerbos rules use `roles:` alone or `derivedRoles:` alone, never both (cerbos-patterns). Every new action is added to `PlaygroundResourceAction` and gets allow + deny cases in an `AbstractIntegrationTest` (C11a).
- Pure-lifecycle terms leave Cerbos and run in the service after authz; role × state terms (`game_status != "FINALIZED"`) stay untouched (C2).
- Memoised authz data lives only in `principal.attributes()` (C3, I10). No cached stable-key `BatchLoaderRegistry` DataLoader reachable from subscriptions.
- Mutation denials are logged once at WARN where decided (principal id, resource kind, resource id, action, outcome); never log tokens, MACs or invitation emails (C2).
- Nullable outputs document "Null when …" (C6). Connections return empty, never null, from one owner-level check before paging (C6).
- Unauthenticated always fails top-level `UNAUTHORIZED`; every `@MutationMapping` keeps `@PreAuthorize("isAuthenticated()")` (C1).
- Commit messages: Conventional Commits as in `git log` (`fix(leagues): …`, `feat(leagues): …`, `refactor(graphql): …`, `test(…)`), body wrapped at 72, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. PR bodies end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.
- Branch names: `0104-api-client-alignment/b1-viewer-role-hotfix`, `…/b2-read-path-security`, `…/b3-error-convention` (mirrors `0102-leagues/pr-NN-…`).
- Single-class test command: `./gradlew test --tests "<FQCN>"`; format: `./gradlew spotlessApply`.

## Review Focus

1. **Anonymous viewer on every new batch resolver.** `@ContextValue` principal is `null` over HTTP-anonymous paths; the existing (P0) WebSocket-anonymous path passes `SecurityUtil.getAnonymousUser()`. Every resolver must yield null/false/empty with no NPE for either form. Pinned by the anonymous cases in Tasks B1.3, B1.4, B2.2, B2.5, B2.6.
2. **Batches that repeat a league or mix league and non-league games.** Several games of one league in one batch must produce one `league` resource per league, results must map back by league id (not list position), and non-league games and unknown league ids must never reach Cerbos. Pinned by `readableLeagueIds_mapsResultsByLeagueId_notPosition`, `readableLeagueIds_unknownId_excludedWithoutResource` (B1.1) and `twoGamesInSameUnlistedLeague_oneRequest_bothResolveForMember` (B1.3).
3. **A user who left or was removed but is still on a roster or still `captainUserId`.** PARTICIPANT, CAPTAIN and the Cerbos `team_captain_for_game` role must all require an active membership. Pinned by `removedCaptainInPublicLeague_getsNullNotCaptainOrParticipant` (B1.3) and `removedCaptain_isDeniedReportConfirmDispute` (B2.3).
4. **Role change in the middle of an open `gameEvents` subscription.** The next push must re-evaluate league visibility. Pinned by `removedMemberMidSubscription_losesLeagueGatedFieldsOnNextPush` (B2.2).
5. **Stale or foreign invitation tokens.** After B3 the token lookup ignores status, so a used/expired token must still yield the typed lifecycle error to its rightful recipient and `InvitationRecipientMismatchError` to anyone else, never a status leak; verified email matching is case-insensitive. Pinned by `acceptByToken_expiredInvitation_returnsExpiredErrorForRecipient` (B3.5) and `acceptByToken_verifiedEmailDifferingOnlyByCase_succeeds` (B2.8).

---

## PR B1 — Hotfix: viewer roles

**Branch:** `0104-api-client-alignment/b1-viewer-role-hotfix` · **Depends on:** Preconditions 1–3 · **Paired client PR:** C1 (regenerate `schema.graphqls` after deploy).

**Design scope:** I1; N2a; minimal `LeagueService.readableLeagueIds`; membership-filtered captain derivation (the query half of I11 step 0; the departure clear is B2).

### Task B1.1: Batched league permission check + minimal `readableLeagueIds`

**Files:**
- Modify: `J:league/shared/security/LeaguePermissionContext.java:103-114` (add `isAllowedMany` next to `isAllowed`; add `leagueResource(Long, Long, LeagueVisibility)` overload next to `:153-167`, with the existing `leagueResource(League)` delegating to it)
- Modify: `J:league/competition/service/LeagueService.java:37-45`
- Modify: `J:league/competition/service/impl/LeagueServiceImpl.java:228-240, 339-342`
- Test: `T:league/competition/service/impl/LeagueServiceImplTest.java` (exists; add `@Nested class ReadableLeagueIds`, `@Nested class AdministrableLeagueIds`)

**Interfaces:**
- Produces:
  - `Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> LeaguePermissionContext.isAllowedMany(PlaygroundPrincipal principal, List<PermissionActionsOnResource> actionsOnResources)` — one `permissionService.hasPermission(buildPrincipal(principal), list)` call; empty list → empty map with no call. Callers pass each resource instance once (map key is identity).
  - `PermissionResource LeaguePermissionContext.leagueResource(Long leagueId, Long organizationId, LeagueVisibility visibility)`.
  - `Set<Long> LeagueService.readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal)` — `@Transactional(readOnly = true)`; `null` principal = anonymous; returns the subset Cerbos allows `league:read`; empty input → empty set, no query, no Cerbos call. (B2 adds the memo; the signature is final.)
  - `Set<Long> LeagueService.administrableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal)` — same shape for `league:update` (the `league_admin` derived role: league ADMIN or owning-org admin). Anonymous → empty set with no call.
- Consumed by: B1.3, B1.4, B2.1, B2.2, B2.4, B3.5/B3.6 (owner read gate), and later B6 (`viewerCan`), B7 (`Owner`), B8 (`calendarFeed`).

- [ ] **Step 1: Write the failing tests** in `LeagueServiceImplTest` (mock `LeagueRepository`, `LeaguePermissionContext`):

```java
@Test void readableLeagueIds_oneBatchedCallForAllLeagues() {
    when(leagueRepository.findByIdIn(Set.of(1L, 2L))).thenReturn(List.of(league(1L), league(2L)));
    when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));
    assertThat(service.readableLeagueIds(Set.of(1L, 2L), principal)).containsExactly(1L);
    verify(permissionContext, times(1)).isAllowedMany(eq(principal), anyList());
}
@Test void readableLeagueIds_emptyInput_noQueryNoCerbos()      // verifyNoInteractions(leagueRepository, permissionContext)
@Test void readableLeagueIds_mapsResultsByLeagueId_notPosition()  // ids {1,2,3}; repository returns rows in order 3,1,2; allow only 2 → result == {2}
@Test void readableLeagueIds_unknownId_excludedWithoutResource()  // ids {1,99}; repository returns only league 1 → captor list has 1 resource (id "1"), result ⊆ {1}
@Test void readableLeagueIds_nullPrincipal_checksAsAnonymous() // captor principal id == SecurityConstants.ANONYMOUS_USER_ID
@Test void administrableLeagueIds_anonymous_emptyWithoutCall()
@Test void administrableLeagueIds_checksUpdateAction()         // captor actions == Set.of(PlaygroundResourceAction.UPDATE)
```

`allow(Set<Long>)` is a test helper answering `Map<PermissionResource, Map<action,Boolean>>` from the captured list, true iff the resource id parses into the set.

- [ ] **Step 2: Run to verify failure** — `./gradlew test --tests "com.wilton.playground.league.competition.service.impl.LeagueServiceImplTest"` → FAIL (methods do not exist).
- [ ] **Step 3: Implement** `isAllowedMany`, the `leagueResource` overload, and in `LeagueServiceImpl` a private `Set<Long> allowedLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal, PlaygroundResourceAction action)` (load via `leagueRepository.findByIdIn`, one `PermissionActionsOnResource` per league, one `isAllowedMany`) backing both public methods. Leave `findReadableByIds` and `canRead` as they are (B2 rebuilds them).
- [ ] **Step 4: Run to verify pass** — same command → PASS.
- [ ] **Step 5: Commit** — `feat(leagues): batch league read/update checks via LeaguePermissionContext.isAllowedMany`

### Task B1.2: Membership-filtered captain set

**Files:**
- Modify: `J:league/competition/repository/LeagueTeamRepository.java:25-26`
- Create: `T:league/competition/repository/LeagueTeamRepositoryTest.java` (extends `T:common/repository/AbstractDataJpaTest`; copy the native-insert helper style of `T:league/competition/repository/LeagueMembershipRepositoryTest.java`, adding `insertSeason` and `insertLeagueTeam`). **B1.2 owns this file**; B2.3 and B7 Task 2 extend it rather than create it.

**Interfaces:**
- Produces: `T:league/competition/repository/LeagueTeamRepositoryTest` with protected-style helpers `insertUser`, `insertOrganization`, `insertChatRoom`, `insertLeague`, `insertSeason`, `insertLeagueTeam`, `insertMembership` for later tasks to extend. `List<Long> LeagueTeamRepository.findIdsWhereCaptain(Long userId)` — same signature; now returns only non-archived teams whose season's league has an **active** (`departedAt is null`) `LeagueMembership` for `userId`. Feeds `LeaguePrincipalAttributeContributor.loadCaptainOfLeagueTeamIds` (`J:league/security/LeaguePrincipalAttributeContributor.java:76-78`), hence Cerbos `team_captain_for_game` and `viewerLeagueRole`.

- [ ] **Step 1: Write failing tests:**

```java
@Test void findIdsWhereCaptain_activeMember_returnsTeam()          // containsExactly(teamId)
@Test void findIdsWhereCaptain_departedMember_excludesTeam()       // departed_at set → isEmpty()
@Test void findIdsWhereCaptain_memberOfOtherLeagueOnly_excludesTeam()
@Test void findIdsWhereCaptain_archivedTeam_excluded()
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.league.competition.repository.LeagueTeamRepositoryTest"` → `departedMember` and `otherLeagueOnly` FAIL.
- [ ] **Step 3: Rewrite the `@Query`** (justified: `LeagueTeam.seasonId` and `LeagueMembership.leagueId` are plain columns, no association to derive from):

```java
@Query("""
        select lt.id from LeagueTeam lt, Season s, LeagueMembership m
        where lt.captainUserId = :userId and lt.archivedAt is null
          and s.id = lt.seasonId
          and m.leagueId = s.leagueId and m.userId = :userId and m.departedAt is null""")
```

- [ ] **Step 4: Run** the repository test plus `./gradlew test --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest"` (captain flows still pass) → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): derive captaincy only from active league memberships`

### Task B1.3: Restore `Game.viewerGameRole`; read-gated `Game.viewerLeagueRole`

**Files:**
- Modify: `G:game.graphqls:9-22` (delete `enum GameViewerRole` and its doc), `:335-348` (replace both fields with the single restored field)
- Modify: `G:league/game-context.graphqls:1-12` (rewrite header) and append `enum LeagueGameRole` + `viewerLeagueRole` to the existing `extend type Game`
- Modify: `J:core/controller/GameMemberController.java:65-87` (field back to `viewerGameRole`, method renamed `viewerGameRole`, javadoc), `J:core/repository/GameMemberRepository.java:18` (javadoc), `J:core/repository/TeamInstanceRepository.java:123` (javadoc names `Game.viewerLeagueRole`)
- Modify: `J:league/competition/controller/GameResultSchemaContributor.java:145-206` (rename + gate), `:292-325` (comment), constructor `:55-73` (add `LeagueService`)
- Create: `J:league/competition/domain/LeagueGameRole.java`; Delete: `J:common/shared/GameViewerRole.java`
- Create: `T:integration/LeagueTestFixtures.java` (shared test seeding, see Interfaces)
- Create: `T:integration/GameViewerRoleIntegrationTest.java`
- Modify: `T:integration/GameMemberIntegrationTest.java:298-345` (`ViewerGameRole` nested class: SPECTATOR assertions flip to `OWNER` for the creator and `valueIsNull()` for the non-member; rename the two tests accordingly)
- Modify: `T:league/competition/controller/GameResultSchemaContributorTest.java:15, 255-370` (new constructor arg, `LeagueGameRole`, SPECTATOR expectations → `null`, stub `leagueService.readableLeagueIds`)
- Modify: `T:integration/WebSocketSubscriptionIntegrationTest.java:44-70` (add one test to `GameEvents`)

**Interfaces:**
- Consumes: `LeagueService.readableLeagueIds` (B1.1); membership-filtered captain set (B1.2).
- Produces:
  - SDL: `Game.viewerGameRole: GameRole` (core; `"""Viewer's per-game management role (OWNER/EDITOR). Null when none or anonymous. Display/legacy gating; new gating uses Game.viewerCan."""`); `enum LeagueGameRole { ADMIN CAPTAIN PARTICIPANT }` and `Game.viewerLeagueRole: LeagueGameRole` in `G:league/game-context.graphqls` with the design's I1 description verbatim. Removed: `Game.viewerManagementRole`, `enum GameViewerRole`.
  - Java: `enum com.wilton.playground.league.competition.domain.LeagueGameRole { ADMIN, CAPTAIN, PARTICIPANT }`; `Map<GameGraphQLDto, LeagueGameRole> GameResultSchemaContributor.viewerLeagueRole(List<GameGraphQLDto>, @ContextValue(required = false) PlaygroundPrincipal)`; `Map<GameGraphQLDto, GameRole> GameMemberController.viewerGameRole(...)`.
  - Test fixture — **the single shared league fixture for all 0104 PRs**; B1.3 owns it, and later tasks (including B5.2) extend it with new methods instead of adding a second fixture class: `final class LeagueTestFixtures` (package `com.wilton.playground.integration`) with a constructor `LeagueTestFixtures(HttpGraphQlTester admin)` and methods `String createOrganization(String name)`, `String createLeague(String orgId, String name, String visibility)` (BASKETBALL, `FIVE_ON_FIVE`, 4 periods, `America/New_York`), `String createSeason(String leagueId)`, `String createTeam(String seasonId, String name)`, `String scheduleGame(String leagueId, String seasonId, String homeTeamId, String awayTeamId, String visibility)`, `void addMember(String leagueId, HttpGraphQlTester member, Long memberUserId)` (send + accept invitation by id), `String leaguePlayerId(String leagueId, Long userId)` (via `League.players` GraphQL, not SQL), `void rosterAndCaptain(String teamId, String playerId, Long captainUserId)`, `void removeMember(String leagueId, Long userId)`, `void addOrgAdmin(String orgId, Long userId)`. Bodies are lifted from the GraphQL documents in `T:integration/LeagueGameResultIntegrationTest.java:386-506` and `T:integration/LeagueReadAccessIntegrationTest.java:29-180`; existing test classes are not refactored to use it.

- [ ] **Step 1: Write the failing integration tests** `GameViewerRoleIntegrationTest extends AbstractIntegrationTest`. `@BeforeEach` seeds via `LeagueTestFixtures`: org "Metro"; PUBLIC league `pub`, UNLISTED league `hid`; users `admin` (creator), `orgAdmin` (org admin, no membership), `captain`, `rostered`, `stranger`; in each league a season, teams Reds/Blues, `captain` rostered + captain of Reds, `rostered` on Blues; one PUBLIC-visibility game per league. Tests (query `game(id) { viewerGameRole viewerLeagueRole league { id } }`):

```java
@Test void casualGame_creatorGetsOwner_strangerAndAnonymousGetNull()
@Test void strangerOnPublicGameInUnlistedLeague_getsNullLeagueAndNullLeagueRole()
@Test void orgAdminWithoutMembership_getsAdmin()                    // both leagues
@Test void leagueCreator_getsAdmin_andOwnerAsGameRole()            // viewerGameRole OWNER, viewerLeagueRole ADMIN
@Test void captain_getsCaptain_rosteredMember_getsParticipant()    // asserted in the UNLISTED league `hid`
@Test void batchLeagueRead_unlistedLeague_memberAndNonMemberOrgAdminCanRead()
// regression pin for Precondition 3: game(hid game) { league { id } } returns hid for `rostered` (league_member)
// and `orgAdmin` (org_admin) — both decided by readableLeagueIds → isAllowedMany → batch hasPermission with derived roles
@Test void twoGamesInSameUnlistedLeague_oneRequest_bothResolveForMember()
// schedule a second hid game; one document `a: game(id: g1) { league { id } viewerLeagueRole } b: game(id: g2) { … }`
// as `captain` → no errors, both league ids == hid, both roles CAPTAIN (one batch, one resource per league)
@Test void departedRosterMemberInUnlistedLeague_getsNull()          // removeMember(hid, rostered) → league null, role null
@Test void removedCaptainInPublicLeague_getsNullNotCaptainOrParticipant() // removeMember(pub, captain) → league.id == pub, viewerLeagueRole null
```

Add to `WebSocketSubscriptionIntegrationTest.GameEvents`:

```java
@Test void gameEvents_resolvesViewerGameRolePerSubscriber()
// owner and stranger subscribe to gameEvents(gameId) { __typename game { viewerGameRole } };
// owner starts the game; owner's payload has viewerGameRole "OWNER", stranger's is null.
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.GameViewerRoleIntegrationTest" --tests "com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest"` → FAIL (`viewerLeagueRole` undefined; `viewerGameRole` is `SPECTATOR`).
- [ ] **Step 3: Implement.**
  - SDL edits above. `GameMemberController.viewerGameRole` keeps its body (`findByGameIdInAndUserId` batch).
  - `GameResultSchemaContributor.viewerLeagueRole`: anonymous → all null. Compute `readable = leagueService.readableLeagueIds(ctx league ids, principal)`; a game whose league is absent from `readable` → null. For readable leagues: org admin or `LeagueRole.ADMIN` → ADMIN; else if the viewer holds **any active role in that league** (`leagueRoles.containsKey(leagueId)`) then captain-of-a-source-team → CAPTAIN, else roster member → PARTICIPANT; otherwise null. Every former SPECTATOR branch returns null. Keep `loadLeagueGameContext` for org ids and source teams (internal use, not returned to the client).
  - Move the enum; delete `GameViewerRole`.
- [ ] **Step 4: Run** the Step 2 command plus `--tests "com.wilton.playground.integration.GameMemberIntegrationTest" --tests "com.wilton.playground.integration.GameIntegrationTest" --tests "com.wilton.playground.league.competition.controller.GameResultSchemaContributorTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(core): restore Game.viewerGameRole; add read-gated Game.viewerLeagueRole`

### Task B1.4: `League.viewerIsAdmin` equals the Cerbos `league_admin` role (N2a)

**Files:**
- Modify: `J:league/competition/controller/LeagueController.java:375-398`
- Modify: `G:league/league.graphqls:108-109` (description)
- Test: `T:integration/GameViewerRoleIntegrationTest.java` (add `@Nested class ViewerIsAdmin`, reusing the B1.3 seed)

**Interfaces:**
- Consumes: `LeagueService.administrableLeagueIds` (B1.1).
- Produces: SDL description only — `"""Viewer holds the league_admin role: an active ADMIN membership, or admin of the owning Organization. viewerMembership may be null while viewerIsAdmin is true. Superseded by League.viewerCan once I2 phase 2 ships."""`.

- [ ] **Step 1: Write failing tests:**

```java
@Test void orgAdminWithoutMembership_isAdmin()       // league(idOrSlug: hid) { viewerIsAdmin viewerMembership { id } } → true, null
@Test void leagueAdmin_isAdmin_member_isNot()
@Test void anonymous_isNotAdmin()                     // graphQlTester on pub → false
```

`orgAdminWithoutMembership_isAdmin` is the second Precondition 3 pin: `administrableLeagueIds` reaches the `league_admin` derived role only through the batch overload.

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.GameViewerRoleIntegrationTest"` → `orgAdminWithoutMembership_isAdmin` FAILS.
- [ ] **Step 3: Implement** — anonymous → all false; otherwise `Set<Long> admin = leagueService.administrableLeagueIds(ids, principal)` and map. Delete the membership/role comparison (and the now-unused imports).
- [ ] **Step 4: Run** the same command plus `--tests "com.wilton.playground.league.competition.controller.LeagueControllerGraphQlTest"` (update its `viewerIsAdmin` stubs to `administrableLeagueIds`) → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): derive League.viewerIsAdmin from the league_admin Cerbos role`

### Task B1.5: Ready gate and open the PR

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0 (commit any formatting first, then re-run).
- [ ] **Step 3:** `./gradlew test 2>&1 | tee /tmp/b1-test.txt` → BUILD SUCCESSFUL, including `ModularityTests` and all `AbstractIntegrationTest` suites.
- [ ] **Step 4:** Phase 4 greps from `springboot-verification`; for the `e.getMessage()` grep compare against `main`: `git diff main -- src/main | grep '^+.*e\.getMessage()'` → no new hit on a non-domain exception.
- [ ] **Step 5:** Phase 5 diff review checklist (no V1 change in B1).
- [ ] **Step 6:** `git push -u origin 0104-api-client-alignment/b1-viewer-role-hotfix` and `gh pr create --base main --title "0104 B1 — Restore viewerGameRole; read-gated viewerLeagueRole; Cerbos viewerIsAdmin"`. Body: summary, SDL diff list (from the B1 tasks' Produces), "Client: no code change; C1 regenerates schema.graphqls after deploy", the pasted VERIFICATION REPORT, attribution line.

---

## PR B2 — Security / read path

**Branch:** `0104-api-client-alignment/b2-read-path-security` · **Depends on:** B1 merged · **Edits V1** (N8 index): PR description carries the dev-DB reset note.

**Design scope:** I11 step 0 (departure clear); N5; N8 plus the PO Q2 roster fix (B2.6a); I10 read gate on `result`/`outcome` with the memoised `readableLeagueIds` and `findReadableByIds` rebuilt on it; N9 binding + identity-only accept rule (§4 policy table: `P:invitation.yaml` accept → B2); N6 guards; N4; I3 nullable membership back-refs (+ C4 schema test).

### Task B2.1: Memoise `readableLeagueIds`; rebuild `findReadableByIds` on it

**Files:**
- Modify: `J:league/security/LeaguePrincipalAttributes.java:32-37` (new key)
- Modify: `J:league/competition/service/impl/LeagueServiceImpl.java` (`readableLeagueIds`, `findReadableByIds :234-240`, `canRead :339-342`, `resolveByIdOrSlug :205-213`)
- Test: `T:league/competition/service/impl/LeagueServiceImplTest.java`

**Interfaces:**
- Produces:
  - `String LeaguePrincipalAttributes.ATTR_READABLE_LEAGUES = "league.readableLeagues"` holding a `ConcurrentMap<Long, Boolean>`; `readableLeagueIds` asks Cerbos only for ids missing from the memo (one `isAllowedMany` per call with misses, none when all hit). `findReadableByIds` = `findAllByIds` filtered by `readableLeagueIds`; `canRead(league, p)` = `readableLeagueIds(Set.of(id), p).contains(id)`. Memo lifetime = one HTTP request or one subscription event (P0 mechanisms; design I10).
  - Anonymous callers are unchanged: an HTTP-anonymous `@ContextValue` principal stays `null`, and a `null` principal passed to `readableLeagueIds` is checked as a fresh anonymous principal per call (no cross-resolver memo; deferred perf follow-up, Open issue 15).
  - **Memo invalidation contract (relied on by B2.4, B2.8, B3.5 and B7 Task 4):** any service method that changes the *caller's own* league, group or organization role ends with `principal.attributes().clear()` — the same mechanism `SubscriptionEventPrincipalInstrumentation` uses; no helper type. The call sites are implemented in B2.4.

- [ ] **Step 1: Failing tests:**

```java
// LeagueServiceImplTest
@Test void readableLeagueIds_secondCallSamePrincipal_noCerbosCall()          // times(1) across two calls with same ids
@Test void readableLeagueIds_overlappingCall_asksOnlyForMisses()              // second call {1,3} after {1,2}: captor size 1, id "3"
@Test void readableLeagueIds_clearedAttributes_reasks()                       // principal.attributes().clear() between calls → times(2)
@Test void findReadableByIds_usesSameMemo()                                   // findReadableByIds then readableLeagueIds → times(1)
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.league.competition.service.impl.LeagueServiceImplTest"` → FAIL.
- [ ] **Step 3: Implement** the memo (a `null` principal is still replaced by `SecurityUtil.getAnonymousUser()` inside the call).
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.LeagueReadAccessIntegrationTest" --tests "com.wilton.playground.integration.GameIntegrationTest"` → PASS.
- [ ] **Step 5: Commit** — `perf(leagues): memoise league read checks per request in principal attributes`

### Task B2.2: Read-gate `Game.result` and `Game.outcome` (I10)

**Files:**
- Modify: `J:league/competition/controller/GameResultSchemaContributor.java:75-90` (`result`), `:103-143` (`outcome`) — both gain `@ContextValue(required = false) PlaygroundPrincipal principal`
- Modify: `G:league/game-result.graphqls` — `Game.result` description only: `"""Reported or confirmed result, or null when none is recorded or the viewer cannot read the league (C4)."""` (the full N1 rewrite stays with B4)
- Create: `T:integration/GameResultReadGateIntegrationTest.java`
- Modify: `T:league/competition/controller/GameResultSchemaContributorTest.java`

**Interfaces:**
- Consumes: memoised `readableLeagueIds` (B2.1); `LeagueTestFixtures` (B1.3).
- Produces: for a game whose league is unreadable, `result = null` and `outcome` computed as for a non-league game (FORFEITED/CANCELLED from status, else SCORE_ENTERED/NOT_REPORTED from `getGameWinners`). Enum names unchanged (`CONFIRMED_WIN` rename is B4).

- [ ] **Step 1: Failing tests** (seed: UNLISTED league, PUBLIC game, captains of both teams, scores entered and result reported via `reportGameResultWithScore`):

```java
@Test void strangerOnPublicGameInUnlistedLeague_getsNullResultAndNonLeagueOutcome()
// stranger + anonymous: result null; outcome == "SCORE_ENTERED" (not REPORTED_AWAITING_CONFIRM)
@Test void member_seesResultAndReportedOutcome()
@Test void removedMemberMidSubscription_losesLeagueGatedFieldsOnNextPush()
// member subscribes gameEvents(gameId) { game { league { id } viewerLeagueRole result { reportedAt } outcome } };
// push 1 (startGame by admin) shows league/result; admin removes member; push 2 (endGame) has league, viewerLeagueRole, result null
// and outcome not in {REPORTED_AWAITING_CONFIRM, CONFIRMED_WIN}
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.GameResultReadGateIntegrationTest"` → FAIL.
- [ ] **Step 3: Implement** — collect league ids of the batch, one `readableLeagueIds` call, load result rows only for games in readable leagues, treat the rest as non-league in `outcome`.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.league.competition.controller.GameResultSchemaContributorTest" --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): read-gate Game.result and Game.outcome by league visibility`

### Task B2.3: Clear captaincy when a member departs (I11 step 0)

**Files:**
- Modify: `J:league/competition/repository/LeagueTeamRepository.java` (derived finder)
- Modify: `J:league/competition/service/impl/LeagueMembershipServiceImpl.java:121-155` (`removeMember`, `leaveLeague`; constructor `:50-65` gains `LeagueTeamRepository`, `SeasonRepository`)
- Test: `T:integration/LeagueCaptainDepartureIntegrationTest.java` (create); `T:league/competition/repository/LeagueTeamRepositoryTest.java` (add finder test)

**Interfaces:**
- Produces: `List<LeagueTeam> LeagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(Long userId, Collection<Long> seasonIds)`; private `void clearCaptaincy(Long leagueId, Long userId, Long actorId)` in `LeagueMembershipServiceImpl` — season ids via `seasonRepository.findByLeagueId`, `setCaptainUserId(null)`, `saveAll` (no bulk UPDATE: `LeagueTeam` has `@Version`), one `LeagueTeamCaptainChangedEvent(teamId, leagueId, userId, null, actorId)` per team, published beside the existing `LeagueMembershipChangedEvent`. (`LeagueServiceImpl` publishes `removedUserIds` nowhere — only `createLeague:145` — so no third call site.)

- [ ] **Step 1: Failing tests:**

```java
// LeagueTeamRepositoryTest
@Test void findByCaptainUserIdAndSeasonIdIn_returnsOnlyThatLeaguesTeams()
// LeagueCaptainDepartureIntegrationTest (seed: PUBLIC league, two captained teams, scheduled game, scores entered)
@Test void removedCaptain_isDeniedReportConfirmDispute()   // each mutation's __typename == "InsufficientLeagueRoleError"
@Test void captainWhoLeaves_teamCaptainIsCleared()          // as admin: Season.teams(first: 10) { edges { node { id captain { id } } } } → that team's captain null
@Test void removeMember_publishesCaptainChangedPerTeam()    // class annotated @RecordApplicationEvents; events.stream(LeagueTeamCaptainChangedEvent.class)
                                                            // has one event per captained team with previousCaptainUserId == removed user, newCaptainUserId null
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.LeagueCaptainDepartureIntegrationTest" --tests "com.wilton.playground.league.competition.repository.LeagueTeamRepositoryTest"` → `captainWhoLeaves…` and finder FAIL (`removedCaptain…` already passes after B1.2 — keep it as the regression pin).
- [ ] **Step 3: Implement** inside the existing `@Transactional` methods, after `membershipRepository.save(member)`.
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): clear team captaincy when a captain leaves or is removed`

### Task B2.4: Nullable, gated membership back-refs (I3), memo invalidation after own-role writes, `SchemaConventionsTest` (C4)

**Files:**
- Modify: `G:league/league.graphqls:123` → `"""Null when the viewer can no longer read the league (e.g. after leaving an UNLISTED league).""" league: League`; `G:group/group.graphqls:109` → same for `group: Group`
- Modify: `J:league/competition/controller/LeagueController.java:434-460` (`membershipLeague`: `readableLeagueIds` then load), `J:league/casual/controller/GroupMembershipController.java:154-178` (`membershipGroup`: `groupService.findReadableByIds`); both gain `@ContextValue(required = false) PlaygroundPrincipal`
- Modify (memo invalidation, B2.1 contract — add `principal.attributes().clear()` as the last statement before `return`): `J:league/competition/service/impl/LeagueMembershipServiceImpl.java` `leaveLeague :140-155`, and `removeMember :123-137`, `promoteToAdmin :110`, `demoteFromAdmin :116` when `userId.equals(principal.id())`; `J:league/casual/service/impl/GroupMembershipServiceImpl.java` `leaveGroup :143`, and `removeGroupMember :125`, `promoteToGroupAdmin :113`, `demoteFromGroupAdmin :119` when self-targeted; `J:league/competition/service/impl/OrganizationServiceImpl.java` `createOrganization :73` (creator becomes org admin), `removeOrganizationAdmin :182` when `userId.equals(principal.id())`, `leaveOrganization :201`; `J:league/casual/service/impl/GroupServiceImpl.java` `createGroup :94` (creator becomes group ADMIN; its `assertAllowed(CREATE)` memoised the pre-create roles); `J:league/shared/service/impl/InvitationServiceImpl.java` `acceptInvitation :222`; `J:league/shared/service/impl/InviteLinkServiceImpl.java` `redeemInviteLink :135` (only when a membership was created)
- Create: `T:configuration/graphql/SchemaConventionsTest.java` — package `com.wilton.playground.configuration.graphql` (the path B7/B8 run), extends `com.wilton.playground.integration.AbstractIntegrationTest`; `@Autowired GraphQlSource graphQlSource`
- Test: `T:integration/GroupIntegrationTest.java`, `T:integration/LeagueIntegrationTest.java` (add leave cases), `T:league/competition/service/impl/LeagueMembershipServiceImplTest.java` (create if absent; unit pin for the clear)

**Interfaces:**
- Produces: the memo-invalidation call sites above. After `acceptInvitation`/`redeemInviteLink` returns, the same request's field resolvers (e.g. B7's `AcceptInvitationResponse.invitation.owner`) re-load roles and see the new membership.
- Produces (for B3, B7, B8): `com.wilton.playground.configuration.graphql.SchemaConventionsTest` with constant `Map<String, String> LEAGUE_GROUP_OWNER_FIELDS` (key `"Type.field"`, value = reason, one of `"GATED"`, `"PARENT_GATED"`, `"MUTATION_RESPONSE"`, `"CONNECTION"`) and `@Nested class ReadGatedFields { @Test void everyLeagueGroupOrOwnerTypedFieldIsClassified() }` — collects every object/interface field whose unwrapped type name is `League`, `Group` or `Owner` and asserts the key set equals the map's. Initial entries: GATED — `Game.league`, `Game.group`, `LeagueMembership.league`, `GroupMembership.group`, `Query.league`, `Query.group`, `LeagueMemberAddedNotification.league`, `LeagueMemberRemovedNotification.league`, `GroupMemberAddedNotification.group`, `GroupMemberRemovedNotification.group`; PARENT_GATED — `Season.league`, `LeaguePlayer.league`, `GameSeries.group`, `GroupPlayer.group`; MUTATION_RESPONSE — `CreateLeagueResponse.league`, `UpdateLeagueResponse.league`, `ArchiveLeagueResponse.league`, `CreateGroupResponse.group`, `UpdateGroupResponse.group`, `ArchiveGroupResponse.group`; CONNECTION — `LeagueEdge.node`, `GroupEdge.node`. B7 adds `Invitation.owner`, `InviteLink.owner` as GATED.

- [ ] **Step 1: Failing tests:**

```java
// The leave and the back-ref read happen in ONE HTTP request, so the leave service's Cerbos check has already
// memoised the pre-leave roles on the same principal; these fail unless the service clears the memo.
@Test void leaveGroup_sameRequest_membershipGroupIsNull()
// as a non-admin member: leaveGroup(groupId) { ... on LeaveGroupResponse { membership { group { id } } } } → group valueIsNull()
@Test void leaveUnlistedLeague_sameRequest_membershipLeagueIsNull()
// as a non-admin member of an UNLISTED league: leaveLeague(leagueId) { ... on LeaveLeagueResponse { membership { league { id } } } } → null
@Test void leavePublicLeague_sameRequest_membershipLeagueStillResolves()   // PUBLIC stays readable → league.id == leagueId
// LeagueMembershipServiceImplTest
@Test void leaveLeague_clearsPrincipalAttributes()            // pre-seed principal.attributes() with ATTR_LEAGUE_ROLES → empty after leave
@Test void removeMember_otherUser_keepsPrincipalAttributes() // admin removes someone else → admin's attributes untouched
// T:integration/SameRequestRoleMemoIntegrationTest (create; extends AbstractIntegrationTest). No B2 GraphQL response exposes a
// field whose value differs for these three writes (a new group/org has no games or leagues yet, and OrganizationAdmin has no
// organization link), so each test drives the services with ONE PlaygroundPrincipal instance (provisioned user, fresh
// ConcurrentHashMap attributes) — exactly what a single GraphQL request shares — and reads back through the memoised gate:
@Test void createGroup_sameRequest_creatorReadsNewGroup()
// warm: groupService.findReadableByIds(Set.of(), p); create → groupService.findReadableByIds(Set.of(newId), p) contains newId
@Test void createOrganization_sameRequest_creatorIsOrgAdmin()
// warm: leaguePermissionContext.orgAdminIds(p); create → orgAdminIds(p) contains newOrgId
@Test void removeOrganizationAdmin_self_sameRequest_noLongerOrgAdmin()
// second admin exists; warm orgAdminIds(p) contains orgId; removeOrganizationAdmin(orgId, p.id(), p) → orgAdminIds(p) excludes orgId
// (B7's CreateGroupResponse.group.invitations/inviteLinks listings become the GraphQL-level pin for createGroup.)
// SchemaConventionsTest.ReadGatedFields.everyLeagueGroupOrOwnerTypedFieldIsClassified
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.GroupIntegrationTest" --tests "com.wilton.playground.integration.LeagueIntegrationTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueMembershipServiceImplTest" --tests "com.wilton.playground.integration.SameRequestRoleMemoIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` → leave and same-request cases FAIL (non-null violation / group returned); the schema test passes once the map is complete — confirm it fails first by temporarily omitting one key.
- [ ] **Step 3: Implement** SDL, resolvers and the `clear()` call sites. Implement the resolvers first and re-run the two `sameRequest` null tests: they must still fail (stale memo) until the `clear()` calls land — this proves the tests pin the invalidation.
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): null membership back-refs once the owner is unreadable; add SchemaConventionsTest`

### Task B2.5: Nullable, batched `League/Group.chatRoom` (N5)

**Files:**
- Modify: `G:league/league.graphqls:75-79`, `G:group/group.graphqls:72-76` → `"""Null when the viewer is not a member of the room (anonymous viewers and non-member org admins included).""" chatRoom: ChatRoom`
- Modify: `J:notification/repository/ChatRoomMemberRepository.java` (derived finder), `J:notification/service/ChatRoomService.java`, `J:notification/service/impl/ChatRoomServiceImpl.java`
- Modify: `J:league/competition/controller/LeagueController.java:353-373`, `J:league/casual/controller/GroupController.java:206-225`
- Test: `T:integration/LeagueIntegrationTest.java`, `T:integration/GroupIntegrationTest.java`, `T:notification/service/impl/ChatRoomServiceImplTest.java`

**Interfaces:**
- Produces: `List<ChatRoomMember> ChatRoomMemberRepository.findByChatRoomIdInAndUserId(Set<Long> chatRoomIds, Long userId)`; `Map<Long, ChatRoom> ChatRoomService.findRoomsWhereMember(Set<Long> chatRoomIds, Long userId)` (`@Transactional(readOnly = true)`; `null`/anonymous user or empty ids → empty map, no query). Resolvers no longer call `getChatRoomStrict` or catch `RuntimeException`.

- [ ] **Step 1: Failing tests:**

```java
@Test void anonymousOnPublicLeague_getsLeagueWithNullChatRoomAndNoErrors()   // errors().verify(); path("league.chatRoom").valueIsNull()
@Test void member_getsChatRoom()                                             // league and group
@Test void nonMemberOrgAdmin_getsNullChatRoom()
// ChatRoomServiceImplTest
@Test void findRoomsWhereMember_anonymous_returnsEmptyWithoutQuery()
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.LeagueIntegrationTest" --tests "com.wilton.playground.integration.GroupIntegrationTest" --tests "com.wilton.playground.notification.service.impl.ChatRoomServiceImplTest"` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): make League/Group.chatRoom nullable and batch the membership lookup`

### Task B2.6: Gate `League.members`; admin-only departed data (N8)

**Files:**
- Modify: `P:league_membership.yaml` (new rule after the read/list rule): `actions: [list_departed]`, `effect: EFFECT_ALLOW`, `derivedRoles: [league_admin]`
- Modify: `J:common/security/service/dto/PlaygroundResourceAction.java:31` (add `LIST_DEPARTED` after `LIST`)
- Modify: `J:league/shared/security/LeaguePermissionContext.java` (resource builder), `J:league/security/LeaguePrincipalAttributes.java` (memo key)
- Modify: `J:league/competition/service/LeagueMembershipService.java:41-42`, `J:league/competition/service/impl/LeagueMembershipServiceImpl.java:155-169`
- Modify: `J:league/competition/controller/LeagueController.java:312-328` (`leagueMembers`), `:471-482` (`membershipInvitedBy`), plus two new `@BatchMapping`s for `LeagueMembership.departedAt` and `LeagueMembership.departureReason`
- Modify: `G:league/league.graphqls:100-107, 121-134` (descriptions: members are visible to league members and admins, empty otherwise; DEPARTED and the three fields are league-admin only, "Null unless the viewer is a league admin")
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql:1374-1376` — add `CREATE INDEX league_membership_league_departed_idx ON league_membership(league_id, id) WHERE departed_at IS NOT NULL;`
- Create: `T:integration/LeagueMembersAccessIntegrationTest.java`

**Interfaces:**
- Produces:
  - `PermissionResource LeaguePermissionContext.leagueMembershipOwnerResource(Long leagueId, Long organizationId)` (kind `league_membership`, id = leagueId, attrs `leagueId`, `organizationId`).
  - `Window<LeagueMembership> LeagueMembershipService.findMembers(Long leagueId, LeagueRole role, MembershipState state, Scrollable scrollable, PlaygroundPrincipal principal)` — one owner-level check (`LIST` for ACTIVE, `LIST_DEPARTED` for DEPARTED) before paging; deny → `Window.from(List.of(), _ -> ScrollPosition.keyset(), false)`; no post-filtering.
  - `Set<Long> LeagueMembershipService.departedVisibleLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal)` memoised under `LeaguePrincipalAttributes.ATTR_DEPARTED_VISIBLE_LEAGUES = "league.departedVisibleLeagues"` (`ConcurrentMap<Long, Boolean>`), so `departedAt`, `departureReason` and `invitedBy` share one `isAllowedMany` per batch.

- [ ] **Step 1: Failing tests** (seed: PUBLIC league with admin, member, org admin, stranger; one removed member):

```java
@Test void anonymousOnPublicLeague_membersEmpty()                // edges hasSize(0), no errors
@Test void stranger_membersEmpty()
@Test void member_seesActiveMembers_butDepartedFieldsNullAndInvitedByNull()
@Test void member_requestingDeparted_getsEmpty()
@Test void orgAdmin_seesDepartedRowsWithReason()                 // departureReason == "REMOVED", departedAt non-null
@Test void listDepartedPolicy_allowsLeagueAdminDeniesMember()    // C11a allow + deny case for the new action
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.LeagueMembersAccessIntegrationTest"` → FAIL.
- [ ] **Step 3: Implement** (policy, enum, index, service, resolvers). Update `LeagueControllerGraphQlTest` stubs for the new `findMembers` signature.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.league.competition.controller.LeagueControllerGraphQlTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): enforce league_membership list policy; departed data is league-admin only`

### Task B2.6a: `LeagueTeam.roster` hides removed players from non-admins (PO Q2)

PO decision (recommendations-review §Q2): the member list stays members/admins-only (B2.6), and the departure history that PUBLIC rosters leak today is closed here. `LeagueTeamController.leagueTeamRoster` (`:222-230`) returns every roster row (`rosterRepository.findByTeamId`, no `removedAt` filter) to anyone who can reach a PUBLIC team.

**Files:**
- Modify: `J:league/competition/repository/LeagueTeamRosterRepository.java:17-19` (Window finder)
- Modify: `J:league/competition/service/LeagueTeamService.java`, `J:league/competition/service/impl/LeagueTeamServiceImpl.java` (new method; constructor gains `LeagueMembershipService` and `SeasonRepository` if absent)
- Modify: `J:league/competition/controller/LeagueTeamController.java:222-230` (`leagueTeamRoster` gains `@ContextValue(required = false) PlaygroundPrincipal` and calls the service; drop its direct `rosterRepository` use if nothing else needs it)
- Modify: `G:league/league-team.graphqls:24` → `"""Active roster entries. League admins (league_membership:list_departed) also see removed entries, identified by removedAt."""`; `:49-50` (`LeagueTeamRoster.removedAt`) → `"""Set when the player was removed from the team. Removed entries are returned only to league admins, so this is always null for other viewers."""`
- Test: `T:integration/LeagueTeamRosterAccessIntegrationTest.java` (create, using `LeagueTestFixtures`)

**Interfaces:**
- Consumes: `LeagueMembershipService.departedVisibleLeagueIds` (B2.6, memoised).
- Produces: `Window<LeagueTeamRoster> LeagueTeamRosterRepository.findByTeamIdAndRemovedAtIsNull(Long teamId, ScrollPosition position, Limit limit, Sort sort)`; `Window<LeagueTeamRoster> LeagueTeamService.findRoster(Long teamId, Long seasonId, Scrollable scrollable, PlaygroundPrincipal principal)` (`@Transactional(readOnly = true)`) — resolves the league via the season, then `findByTeamId` when the league is in `departedVisibleLeagueIds`, else the active-only finder (no post-filtering, so keyset paging stays correct). Mutation responses that return a `LeagueTeamRoster` (`rosterEntry`, `removedEntry`, `addedEntry` in `G:league/league-player.graphqls:94-104`) are admin-only paths and unchanged.

- [ ] **Step 1: Failing tests** (seed: PUBLIC league, team with players A and B; admin removes B via `removeLeaguePlayerFromTeam`):

```java
@Test void anonymous_seesOnlyActiveRosterEntries()        // roster edges == [A]; every removedAt null; no errors
@Test void stranger_and_member_seeOnlyActiveRosterEntries()
@Test void leagueAdmin_seesRemovedEntryWithRemovedAt()   // edges == [A, B]; B.removedAt non-null
@Test void orgAdminWithoutMembership_seesRemovedEntry()
@Test void rosterPaging_activeOnly_keysetIsContiguous()  // 3 active + 2 removed, first: 2 then after: endCursor → 3 active total, no gaps
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.LeagueTeamRosterAccessIntegrationTest"` → FAIL (removed entry returned to everyone).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.league.competition.controller.LeagueTeamControllerGraphQlTest" --tests "com.wilton.playground.integration.LeagueCompetitionIntegrationTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): hide removed roster entries from viewers who cannot list departed members`

### Task B2.7: `EMAIL_VERIFIED` authority (N9, security layer)

**Files:**
- Modify: `J:common/security/SecurityConstants.java` (add `EMAIL_VERIFIED_AUTHORITY = "EMAIL_VERIFIED"`)
- Modify: `J:configuration/security/PlaygroundPrincipalJwtAuthenticationConverter.java:39-43`
- Modify: `J:common/security/SecurityUtil.java:327-342` (`convertPlaygroundUserToPermissionPrincipal`: map only authorities starting with `SecurityConstants.ROLE_PREFIX`)
- Modify: `T:integration/AbstractIntegrationTest.java:281-286, 331-335, 406-423` (email/verified overloads)
- Test: `T:common/security/SecurityUtilExtractPrincipalTest.java` (or a new `T:configuration/security/PlaygroundPrincipalJwtAuthenticationConverterTest.java`)

**Interfaces:**
- Produces: `SecurityConstants.EMAIL_VERIFIED_AUTHORITY`; the converter adds `new SimpleGrantedAuthority("EMAIL_VERIFIED")` iff JWT claim `email_verified == true` **and** JWT `email` `equalsIgnoreCase` the persisted `playground_user.email`. Test helpers: `protected HttpGraphQlTester authenticatedTester(String keycloakSub, String username, String email, boolean emailVerified)` and `protected WebSocketGraphQlTester authenticatedWsTester(String keycloakSub, String username, String email, boolean emailVerified)`; the existing helpers delegate with `username + "@test.example.com"`, `false`.

- [ ] **Step 1: Failing unit tests:**

```java
@Test void verifiedClaimAndMatchingStoredEmail_grantsEmailVerified()
@Test void verifiedClaimWithDifferentStoredEmail_noAuthority()
@Test void unverifiedClaim_noAuthority()
@Test void emailVerifiedAuthority_isNotACerbosRole()   // convertPlaygroundUserToPermissionPrincipal roles == {"user"}
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverterTest" --tests "com.wilton.playground.common.security.SecurityUtilExtractPrincipalTest"` → FAIL.
- [ ] **Step 3: Implement.** Note: `SecurityConstants.ROLE_PREFIX` is `"ROLE-"` (hyphen), not `ROLE_` as the design writes; the filter keys on the constant.
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `feat(security): EMAIL_VERIFIED authority from a verified JWT email matching the stored email`

### Task B2.8: Recipient-bound invitation accept (N9) + identity-only accept rule

**Files:**
- Modify: `P:invitation.yaml:60-94` — replace both accept rules with two `roles: [user]` rules: (1) `has(R.attr.inviteeUserId) && R.attr.inviteeUserId != null && R.attr.inviteeUserId == P.id`; (2) `has(R.attr.tokenMatches) && R.attr.tokenMatches == true && has(R.attr.recipientMatches) && R.attr.recipientMatches == true`. No `status`/`isExpired` terms. Rewrite the `:77-80` comment (no stored hash yet; tokens are compared in plaintext until hashing ships with email delivery).
- Modify: `J:league/shared/service/impl/InvitationServiceImpl.java:220-262` (accept), `:447-460` (`invitationResourceForAccept` gains `boolean recipientMatches`), `:264-280` (decline passes `false, false`)
- Create: `J:league/exception/InvitationRecipientMismatchException.java`, `J:league/shared/controller/dto/error/InvitationRecipientMismatchError.java`
- Modify: `J:league/shared/controller/InvitationController.java:112-127`
- Modify: `G:invite/invitation.graphqls` — new type after `InvitationAlreadyRespondedError` (`:426-430`) and member of `AcceptInvitationResult` (`:494-498`)
- Modify: `T:integration/InvitationIntegrationTest.java:56-80` (`sendByEmail_acceptedByToken_transitionsToAccepted` now accepts with `authenticatedTester(sub, username, "stranger@example.com", true)`)
- Test: `T:integration/InvitationIntegrationTest.java` (new `@Nested class RecipientBinding`), `T:league/shared/controller/InvitationControllerGraphQlTest.java`

**Interfaces:**
- Consumes: `EMAIL_VERIFIED` authority + test helpers (B2.7).
- Produces: SDL `"""This invitation was sent to a different account. Fixed copy; never echoes the invited email or account.""" type InvitationRecipientMismatchError implements Error { message: String! }` (B3.2 adds `& AuthorizationError`); `record InvitationRecipientMismatchError(String message)` with fixed message `"This invitation was sent to a different account."`. `recipientMatches` = principal has `EMAIL_VERIFIED` AND `invitation.getEmail() != null` AND `principal.email().equalsIgnoreCase(invitation.getEmail())`; computed only from the persisted row and the principal. On accept deny the service logs `log.warn("invitation_accept_denied invitationId={} principalId={} outcome=InvitationRecipientMismatchError", …)` and throws `InvitationRecipientMismatchException`; lifecycle ordering is unchanged until B3.5.

- [ ] **Step 1: Failing tests** (`RecipientBinding`; create the email invitation row with the `InvitationIntegrationTest` SQL insert helpers (`:288-374`), NOT through `sendInvitations` — B7 rejects email-only recipients, and fixtures built by direct insert survive that change):

```java
@Test void otherSignedInUserHoldingToken_getsRecipientMismatch()
@Test void verifiedMatchingEmail_accepts()
@Test void acceptByToken_verifiedEmailDifferingOnlyByCase_succeeds()     // invite "Stranger@Example.com", JWT email lower-case
@Test void unverifiedMatchingEmail_getsRecipientMismatch()
@Test void storedEmailDiffersFromVerifiedJwtEmail_getsRecipientMismatch() // provision with default email, re-auth with victim email + verified
@Test void webSocketAccept_verifiedMatchingEmail_accepts()               // acceptInvitation as a WS mutation via authenticatedWsTester(..., true)
@Test void inviteeByUserId_tokenPath_accepts()                           // rule (1) still matches with a token
```

`InvitationControllerGraphQlTest`: `acceptInvitation_recipientMismatch_mapsToTypedError` (`__typename == "InvitationRecipientMismatchError"`).

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.InvitationIntegrationTest" --tests "com.wilton.playground.league.shared.controller.InvitationControllerGraphQlTest"` → FAIL.
- [ ] **Step 3: Implement** policy, resource attribute, exception mapping, SDL.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.LeagueReadAccessIntegrationTest" --tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest"` (their invitee-by-id accepts must still pass) → PASS.
- [ ] **Step 5: Commit** — `fix(invites): bind token accept to the invitee or a verified matching email`

### Task B2.9: Managed chat rooms reject manual membership changes (N6)

**Files:**
- Create: `J:notification/exception/ManagedChatRoomException.java`, `J:notification/controller/dto/error/ManagedChatRoomError.java`
- Modify: `J:notification/service/impl/ChatRoomServiceImpl.java` — private `requireNotAggregate(ChatRoom)` (`instanceof LeagueChatRoom || instanceof CasualGroupChatRoom` → throw), called right after each DM guard at `:371`, `:418`, `:474`, `:490`, `:558`
- Modify: `J:notification/controller/ChatRoomController.java:218-325` (five catches)
- Modify: `G:errors.graphqls:80-82` (new type after `DirectMessageNotAllowedError`); `G:chat.graphqls:404-408` (add `ManagedChatRoomError` to `AddChatRoomMemberResult`, `RemoveChatRoomMemberResult`, `RenameChatRoomResult`, `UpdateChatRoomMemberRoleResult`, `LeaveChatRoomResult`)
- Test: `T:notification/service/impl/ChatRoomServiceImplTest.java`, `T:notification/controller/ChatRoomControllerGraphQlTest.java`

**Interfaces:**
- Produces: SDL `type ManagedChatRoomError implements Error { message: String! }`; `record ManagedChatRoomError(String message)`; `class ManagedChatRoomException extends RuntimeException`. The guard checks entity type only (no league import). B6's `ChatRoom.viewerCan` applies the same type test for its always-false flags.

- [ ] **Step 1: Failing tests:** `ChatRoomServiceImplTest` — `@ParameterizedTest` over `{LeagueChatRoom, CasualGroupChatRoom}` × the five operations (`add`, `remove`, `rename`, `updateMemberRole`, `leave`) → `assertThatThrownBy(...).isInstanceOf(ManagedChatRoomException.class)` and `verify(chatRoomMemberRepository, never()).save(any())`; `ChatRoomControllerGraphQlTest` — one test per mutation asserting `__typename == "ManagedChatRoomError"`.
- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.notification.service.impl.ChatRoomServiceImplTest" --tests "com.wilton.playground.notification.controller.ChatRoomControllerGraphQlTest"` → FAIL.
- [ ] **Step 3: Implement.** `syncMember`/`removeSyncedMember` keep using `requireAggregateChatRoom` (`:298-306`).
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.LeagueChatSyncIntegrationTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(chat): managed league/group rooms reject manual add, remove, rename, role change and leave`

### Task B2.10: Implement `resolveInvite` previews (N4)

**Files:**
- Modify: `J:league/shared/service/impl/InvitationServiceImpl.java:288-343` (+ constructor `:86-105`)
- Modify: `J:league/shared/service/dto/InvitePreview.java` (javadoc), `J:league/competition/repository/LeagueMembershipRepository.java`, `J:league/casual/repository/GroupMembershipRepository.java`
- Modify: `J:league/shared/controller/InvitationController.java:52-58` (+ two `@BatchMapping`s; constructor gains `PlaygroundUserService`)
- Test: `T:integration/InvitationIntegrationTest.java` (new `@Nested class Preview`)

**Interfaces:**
- Produces: derived finders `long countByLeagueIdAndDepartedAtIsNull(Long)`, `List<LeagueMembership> findTop3ByLeagueIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(Long, LeagueRole)` and the `Group…` equivalents; `@BatchMapping(typeName = "InvitePreview", field = "invitedByUser")` via `BatchUserResolver.resolveBatch(…, InvitePreviewGraphQLDto::invitedByUserId, …)`; `@BatchMapping(typeName = "InvitePreview", field = "displayAdmins") Map<InvitePreviewGraphQLDto, List<UserGraphQLDto>>` (one `playgroundUserService.getUsers` call, order preserved, unreadable users dropped). Preview values: `ownerName`/`sport` from the League/Group (`LeagueRepository`/`GroupRepository` in-module); `memberCount` exact for PUBLIC leagues, else `max(5, floor(count / 5) * 5)`. `kind` and "exhausted link → null" are I5 (B7) and are not added here; `InvitePreviewGraphQLDto`/SDL keep no `ownerId`.

- [ ] **Step 1: Failing tests:**

```java
@Test void invitationToken_previewHasOwnerSportCountsInviterAndAdmins()  // PUBLIC league, 3 members: memberCount 3, displayAdmins ids == [creator]
@Test void inviteLinkToken_groupPreview_coarsensMemberCount()            // group with 7 members → 5
@Test void anonymousCaller_getsPreviewWithoutErrors()                    // displayAdmins non-null list; errors().verify()
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.InvitationIntegrationTest"` → FAIL (`displayAdmins` null-bubbles today).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `feat(invites): populate InvitePreview owner, sport, member count, inviter and admins`

### Task B2.11: Ready gate and open the PR

- [ ] **Step 1–5:** As B1.5 (build, spotless, `./gradlew test 2>&1 | tee /tmp/b2-test.txt`, Phase 4 greps vs `main`, Phase 5 checklist incl. "Flyway migrations are correct (V1 file)").
- [ ] **Step 6:** Push and `gh pr create --base main --title "0104 B2 — Read-path security: league gate memo, result/outcome gating, members, chat, invites"`. Body: SDL changes (B2 Produces), policy changes (`invitation.yaml` accept; `league_membership.yaml` `list_departed`), **"Dev DB must be dropped and recreated before deploy (V1 edited: league_membership_league_departed_idx)"**, client impact (nullable `League/Group.chatRoom`, `LeagueMembership.league`, `GroupMembership.group`; new error members; `LeagueTeam.roster` now returns active entries only to non-admins), VERIFICATION REPORT, attribution.

---

## PR B3 — Error-union convention (I6)

**Branch:** `0104-api-client-alignment/b3-error-convention` · **Depends on:** B2 merged (shares `P:invitation.yaml`) · **Paired client PR:** C2.

**Design scope:** I6 steps 1–7; C1, C2 (Rule 0 reorders listed in I6 step 6), C8 naming rule, C9; §4 policy table: `P:invitation.yaml` decline + revoke (B3 part).

### Task B3.1: Name-based default type resolver (C9)

**Files:**
- Modify (rewrite in place, keeping the class name so `T:common/graphql/AbstractGraphQlTest.java:34-39` imports need no change): `J:configuration/graphql/ResultUnionTypeResolverConfiguration.java:1-203`
- Modify: `T:configuration/graphql/SchemaConventionsTest.java` (add `@Nested class TypeResolution`)

**Interfaces:**
- Produces: `@Bean GraphQlSourceBuilderCustomizer defaultTypeResolverCustomizer()` → `builder -> builder.defaultTypeResolver(resolver)` where `ClassNameTypeResolver resolver = new ClassNameTypeResolver(); resolver.setClassNameExtractor(c -> stripSuffix(c.getSimpleName(), "GraphQLDto"))` (`org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer`, `org.springframework.graphql.execution.ClassNameTypeResolver`). All 153 `wiringBuilder.type(...)` registrations are deleted; `GraphQLConfig`'s 13 explicit resolvers are untouched. **Contract for B4–B8:** a new union, `Error` implementer or `Owner` implementer needs no registration as long as its Java class is named `<SchemaType>` or `<SchemaType>GraphQLDto` (or extends such a class).
- `SchemaConventionsTest` extension points: `Set<String> EXPLICITLY_RESOLVED = Set.of("GameParticipant", "ParticipantMetadata", "GameMetadata", "ChatRoom", "ChatMessage", "UserChatMessage", "SystemChatMessage", "GameEvent", "ChatEvent", "ChatMessageEvent", "Resource", "Notification", "GameMedia")`; `Set<String> DEFAULT_RESOLVED_INTERFACES = Set.of("Error")` (B3.2 adds `AuthorizationError`; B7 adds `Owner`); `Map<String, Supplier<Object>> EXPLICIT_RESOLVER_SAMPLES` (schema type → sample DTO, for implementers whose DTO is not `<Type>GraphQLDto`; seeded with the four `GameMedia` types built as `GameMediaGraphQLDto` with `type` set to each `MediaType`); `Set<String> UNION_MEMBERS_WITHOUT_DTO = Set.of()`.

- [ ] **Step 1: Write the failing test** `TypeResolution`:

```java
@Test void everyDefaultResolvedAbstractTypeResolvesEachMember()
// for every union not in EXPLICITLY_RESOLVED and every interface in DEFAULT_RESOLVED_INTERFACES:
//   for each possible object type T: find a main class under com.wilton.playground whose simple name minus "GraphQLDto" == T
//   (ClassPathScanningCandidateComponentProvider(false) with an accept-all TypeFilter), instantiate with
//   org.objenesis.ObjenesisStd, call schema.getCodeRegistry().getTypeResolver(abstractType).getType(
//   new TypeResolutionEnvironment(TypeResolutionParameters.newParameters().value(sample).fieldType(abstractType)
//   .schema(schema).graphQLContext(GraphQLContext.getDefault()).build())) and assert name == T.
@Test void everyImplementerOfAnExplicitlyResolvedTypeIsReturnedForSomeDto()
// same loop over EXPLICITLY_RESOLVED, samples from EXPLICIT_RESOLVER_SAMPLES or the naming convention.
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` → today the first test FAILS for any union not in the old 153-entry list whose DTO ends in `GraphQLDto` (Spring's built-in default does not strip the suffix) — record which; if none fail, temporarily remove one registration to prove the test bites. If a union member has no Java class at all (dead member), list it in `UNION_MEMBERS_WITHOUT_DTO` with a comment and name it in the PR body.
- [ ] **Step 3: Implement** the customizer.
- [ ] **Step 4: Run** Step 2 + `./gradlew test --tests "*ControllerGraphQlTest"` (all `@GraphQlTest` slices use the rewritten config) → PASS.
- [ ] **Step 5: Commit** — `refactor(graphql): resolve result unions through one name-based default type resolver`

### Task B3.2: `AuthorizationError`, `InvalidInputError`, `InvalidInputException`; naming and auth conventions

**Files:**
- Modify: `G:errors.graphqls:1-8` (header = C1/C2 rules 0–2 summary: unauthenticated → top-level UNAUTHORIZED; legacy core mutations keep top-level FORBIDDEN; league/group/invite/organization and new core mutations return a typed `AuthorizationError`; authorize before reveal; `InvalidInputError` for server-only field rules, shape-only validation stays top-level BAD_REQUEST), add after `Error`: `interface AuthorizationError implements Error { message: String! }` and `type InvalidInputError implements Error { message: String!  """Input field path, null when the rule spans fields.""" field: String  """Stable machine code, e.g. NULL_NOT_ALLOWED.""" code: String! }`; `:96-98` `InsufficientRoleError implements Error & AuthorizationError`
- Modify: `G:league/league.graphqls:263`, `G:group/group.graphqls:283`, `G:league/organization.graphqls:184`, `G:invite/invitation.graphqls` (`InvitationRecipientMismatchError`) → `implements Error & AuthorizationError`
- Create: `J:common/exception/InvalidInputException.java`, `J:common/controller/dto/error/InvalidInputError.java`
- Modify: `J:common/util/ArgumentValueUtil.java:14-15`
- Modify: `J:configuration/api/exception/GraphQLExceptionAdvice.java:91-100` (add an `InvalidInputException` handler beside the `IllegalArgumentException` one)
- Test: `T:common/util/ArgumentValueUtilTest.java`, `T:configuration/graphql/SchemaConventionsTest.java` (`@Nested class Naming`, `@Nested class MutationAuthentication`, `AuthorizationErrors`)

**Interfaces:**
- Produces:
  - `public class InvalidInputException extends RuntimeException { InvalidInputException(String field, String code); String getField(); String getCode(); }` (unchecked; message = `field + ": " + code`).
  - `public record InvalidInputError(String message, String field, String code) { static InvalidInputError from(InvalidInputException e) }` — `message` is a fixed per-code string: `NULL_NOT_ALLOWED` → `"This field cannot be cleared."`, `MUST_BE_POSITIVE` → `"Must be greater than zero."`, `MUST_BE_FUTURE` → `"Must be in the future."`, any other → `"Invalid value."`; never `e.getMessage()`.
  - `ArgumentValueUtil.callIfNotOmittedRejectNull`: the explicit-null branch (`:15`) throws `new InvalidInputException(fieldName, "NULL_NOT_ALLOWED")`; `:13` and `:27` stay `IllegalArgumentException`.
  - Advice: uncaught `InvalidInputException` → top-level `BAD_REQUEST` with the fixed message (keeps today's behaviour for `GameServiceImpl:395`, `GameParticipantServiceImpl:469`, `PlaygroundUserServiceImpl:207`, which have no `InvalidInputError` union member).
  - `SchemaConventionsTest` constants: `Set<String> RESULT_SUFFIX_ALLOWLIST = Set.of("GameResult", "SendGameInvitationItemResult", "CreateScheduledGameRowResult")` — the last entry carries `// removed in B7 (renamed CreateScheduledGameRowOutcome)`.

- [ ] **Step 1: Failing tests:**

```java
// ArgumentValueUtilTest
@Test void callIfNotOmittedRejectNull_explicitNull_throwsInvalidInputWithField()  // field "displayName", code "NULL_NOT_ALLOWED"
@Test void callIfNotOmittedRejectNull_nullArgumentValue_staysIllegalArgument()
// SchemaConventionsTest.Naming
@Test void noObjectOrInputTypeEndsInResultOutsideAllowlist()
// SchemaConventionsTest.AuthorizationErrors
@Test void everyInsufficientRoleErrorImplementsAuthorizationError()   // name matches Insufficient\w*RoleError, plus InvitationRecipientMismatchError
// SchemaConventionsTest.MutationAuthentication
@Test void everyMutationMappingCarriesPreAuthorize()                   // scan @Controller classes under com.wilton.playground; every @MutationMapping method has @PreAuthorize
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.common.util.ArgumentValueUtilTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` → FAIL (interface and exception absent).
- [ ] **Step 3: Implement.** Add `"AuthorizationError"` to `DEFAULT_RESOLVED_INTERFACES`.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.GameIntegrationTest" --tests "com.wilton.playground.integration.UserIntegrationTest"` (explicit-null paths still top-level BAD_REQUEST) → PASS.
- [ ] **Step 5: Commit** — `feat(graphql): AuthorizationError interface, InvalidInputError and InvalidInputException`

### Task B3.3: Every `*Result` union has an Error member (preferences, user, rotate)

**Files:**
- Modify: `G:user-preferences.graphqls:44` → `union UpdateUserPreferencesResult = UpdateUserPreferencesResponse | InvalidInputError`
- Modify: `G:user.graphqls:302` → `union UpdateUserResult = UpdateUserResponse | InvalidInputError`
- Modify: `G:user-ical.graphqls:5` → `union RotateIcalTokenResult = RotateIcalTokenResponse | RateLimitedError`
- Move SDL (name and fields unchanged): `type RateLimitedError implements Error { message: String!  retryAfterSeconds: Int! }` from `G:game-media.graphqls:425-432` to the shared-errors section of `G:errors.graphqls`; its description is generalised from "for link submissions" to "Rate limit exceeded. Retry after retryAfterSeconds." (description only — the live client's `RateLimitedError` selections in `W:src/app/[locale]/game/media-actions.ts` and `W:src/components/game/add-link-dialog.tsx` keep working)
- Move Java (package only, same name and shape): `J:core/controller/dto/error/RateLimitedError.java` → `J:common/controller/dto/error/RateLimitedError.java` (the `user` module may depend only on `common`); update its imports in `J:core/controller/GameMediaController.java` and `T:core/controller/GameMediaControllerGraphQlTest.java`
- Modify: `J:user/controller/UserPreferencesController.java:53-63`, `J:user/controller/UserController.java:86-93` → return `Object`, catch only `InvalidInputException` → `InvalidInputError.from(e)`
- Create: `J:user/service/IcalTokenRateLimiter.java`, `J:user/exception/IcalTokenRateLimitException.java`
- Modify: `J:user/controller/UserIcalTokenController.java` (rotate returns `Object`; constructor gains the limiter)
- Test: `T:user/controller/UserPreferencesControllerGraphQlTest.java`, `T:user/controller/UserControllerGraphQlTest.java`, `T:user/controller/UserIcalTokenControllerGraphQlTest.java`, `T:core/controller/GameMediaControllerGraphQlTest.java` (unchanged assertions), `T:configuration/graphql/SchemaConventionsTest.java` (`ResultUnions`)

**Interfaces:**
- Produces: `com.wilton.playground.common.controller.dto.error.RateLimitedError(String message, int retryAfterSeconds)` (moved record; schema type `RateLimitedError` now declared in `G:errors.graphqls`, reusable by any module); `@Component IcalTokenRateLimiter { void tryConsumeOrThrow(Long userId) }` in the **user** module — Bucket4j, a single bucket kind keyed `rotateIcalToken:{userId}`, capacity 5 refilled greedily 5 per hour (PO-approved), throwing `IcalTokenRateLimitException(long retryAfterNanos)`; the controller maps it to `new RateLimitedError(message, (int) max(1, ceil(nanos / 1e9)))`. The league `RateLimitError`/`RateLimitException` pair stays where it is (known duplicate of `RateLimitedError`, Open issue 8). Controllers never catch `IllegalArgumentException`.

- [ ] **Step 1: Failing tests:**

```java
@Test void updateUserPreferences_explicitNull_returnsInvalidInputError()   // __typename InvalidInputError, field "showGameHistory", code "NULL_NOT_ALLOWED"
@Test void updateUser_explicitNullDisplayName_returnsInvalidInputError()
@Test void rotateIcalToken_rateLimited_returnsRateLimitedError()          // limiter mock throws → __typename "RateLimitedError", retryAfterSeconds >= 1
// IcalTokenRateLimiter unit test (T:user/service/IcalTokenRateLimiterTest.java)
@Test void sixthRotationWithinAnHour_isRejected_otherUserUnaffected()
@Test void updateUserPreferences_errorFragmentSelectionValidates()         // document spreads `... on Error { message }` → no validation errors
// SchemaConventionsTest.ResultUnions
@Test void everyResultUnionHasAnErrorMember()
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.user.controller.*" --tests "com.wilton.playground.user.service.IcalTokenRateLimiterTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.core.controller.GameMediaControllerGraphQlTest" --tests "com.wilton.playground.integration.GameMediaIntegrationTest" --tests "com.wilton.playground.integration.UserPreferencesIntegrationTest" --tests "com.wilton.playground.integration.IcalFeedIntegrationTest" --tests "com.wilton.playground.ModularityTests"` → PASS.
- [ ] **Step 5: Commit** — `fix(user): typed errors on preferences, user and iCal-token mutations`

### Task B3.4: `requireReadable` + Rule 0 for league update/archive, `report` and `reportWithScore`

**Files:**
- Modify: `J:league/shared/security/LeaguePermissionContext.java:91-101` (add `requireReadable`; add the WARN log line to `assertAllowed`)
- Modify: `J:league/competition/service/impl/LeagueServiceImpl.java:156-202`
- Create: `J:league/competition/service/impl/LeagueGameReadGate.java`
- Modify: `J:league/competition/service/impl/GameResultServiceImpl.java:92-150` (`report :94-100`, `reportWithScore :101-150`; constructor gains `LeagueGameReadGate`)
- Test: `T:integration/LeagueRuleZeroIntegrationTest.java` (create)

**Interfaces:**
- Produces:
  - `void LeaguePermissionContext.requireReadable(PlaygroundPrincipal principal, PermissionResource resource, Supplier<? extends RuntimeException> notFound)` — checks `READ`; on deny logs `log.warn("authz_denied principalId={} kind={} id={} action=READ outcome=NOT_FOUND", …)` and throws `notFound.get()`. `assertAllowed` logs `outcome=DENIED` before throwing.
  - Game-targeted league read (C2 step 2) as a shared same-module component, so `GameResultServiceImpl` (B3.4, B4 confirm/dispute/void) and `LeagueScheduleServiceImpl` (B4.12a forfeit/reschedule) use one implementation: `@Component LeagueGameReadGate { Game requireReadableLeagueGame(Long gameId, PlaygroundPrincipal principal) }` — `gameService.getGame(gameId, principal)` with the enriched principal (empty or `AccessDeniedException` → `GameNotFoundException(gameId)`); a game with `leagueId == null` → `GameNotFoundException(gameId)` (no "not a league game" type leak); then `permissionContext.requireReadable(gameResultResource, () -> new GameNotFoundException(gameId))`. Returns the loaded `Game`.

- [ ] **Step 1: Failing tests** (UNLISTED league; stranger; member who is not captain):

```java
@Test void updateLeague_strangerOnUnlisted_getsLeagueNotFound()          // was InsufficientLeagueRoleError
@Test void archiveLeague_strangerOnUnlisted_getsLeagueNotFound()
@Test void updateLeague_memberOnUnlisted_getsInsufficientLeagueRole()
@Test void report_strangerOnUnlisted_getsGameNotFound()                  // reportGameResult; was InsufficientLeagueRoleError { leagueId }
@Test void report_casualGameId_getsGameNotFound()                        // was a "not a league-scoped game" error
@Test void report_nonCaptainMember_getsInsufficientLeagueRole()
@Test void reportWithScore_strangerWithForeignTeamId_getsGameNotFound()  // not ScoreValidation / TEAM_NOT_ON_GAME
@Test void reportWithScore_nonCaptainMember_getsInsufficientRoleBeforeValidation() // bad team id → InsufficientLeagueRoleError
@Test void reportWithScore_deniedCaller_writesNoScore()                  // team aggregate score unchanged
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.LeagueRuleZeroIntegrationTest"` → FAIL.
- [ ] **Step 3: Implement** order for both `report` and `reportWithScore`: `leagueGameReadGate.requireReadableLeagueGame` (replaces `requireLeagueGame`) → action (`REPORT`) → lifecycle (`requireReportableStatus`) → validate → write. `doReport` keeps its lock/winner logic; its assert moves ahead of the score writes. `LeagueServiceImpl.updateLeague/archiveLeague`: `requireById` → `requireReadable(leagueResource, () -> new LeagueNotFoundException(id))` → `assertAllowed`.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.LeagueGameResultIntegrationTest" --tests "com.wilton.playground.integration.LeagueIntegrationTest"` → PASS.
- [ ] **Step 5: Commit** — `fix(leagues): authorize before reveal on league update/archive and result reports`

### Task B3.5: Invitations — explicit `decline`, revoke without status, Rule 0, typed role errors

**Files:**
- Modify: `P:invitation.yaml:47-58` (revoke: drop the `condition`), add a `decline` action with the same two identity rules as accept (B2.8)
- Modify: `J:common/security/service/dto/PlaygroundResourceAction.java` (add `DECLINE` after `ACCEPT`)
- Modify: `J:league/shared/repository/InvitationRepository.java:15` (add `Optional<Invitation> findByToken(String token)`)
- Create: `J:league/shared/security/InvitationOwnerReadGate.java`
- Modify: `J:league/shared/service/impl/InvitationServiceImpl.java:108-115` (send), `:188-202` (resend), `:205-218` (revoke), `:220-262` (accept), `:264-280` (decline), `:349-356` (`resolveInvitation`)
- Modify: `J:league/shared/controller/InvitationController.java:60-143`
- Modify: `G:invite/invitation.graphqls:476-504` (unions), `:552-578` (mutation docs)
- Test: `T:integration/InvitationIntegrationTest.java` (`@Nested class RuleZero`), `T:league/shared/controller/InvitationControllerGraphQlTest.java`

**Interfaces:**
- Consumes: `requireReadable` (B3.4); `LeagueService.readableLeagueIds` (B1.1); `GroupService.findReadableByIds` (`J:league/casual/service/GroupService.java:53`).
- Produces:
  - `@Component InvitationOwnerReadGate { boolean isReadable(OwnerType ownerType, Long ownerId, PlaygroundPrincipal principal) }` (league → `readableLeagueIds`, group → `findReadableByIds`). Reused by B3.6 and by B7 (`Invitation/InviteLink.owner`).
  - Service order: send — owner read (`InvitationOwnerNotFoundException`) → `SEND` (deny → `InsufficientLeagueRoleException(ownerId, "LEAGUE_ADMIN")` / `InsufficientGroupRoleException` by `ownerType`) → batch cap → write. Resend/revoke — load → `invitation:read` AND `InvitationOwnerReadGate.isReadable(ownerType, ownerId, principal)` (either false → `InvitationNotFoundException`; an invitee of an UNLISTED league passes `invitation:read` but must never receive `InsufficientLeagueRoleError { leagueId }` for a league they cannot read, C2) → `SEND`/`REVOKE` (typed role exception by owner type) → lifecycle (`requireSentAndUnexpired` / `status != SENT`) → rate limit (resend) → write. Accept — by id: load → read → `ACCEPT` (deny → `InvitationRecipientMismatchException`) → lifecycle; by token: `findByToken` regardless of status (absent → not found; the found row is the read check) → `ACCEPT` → lifecycle. Decline (by id): load → read → `DECLINE` (deny → `InvitationRecipientMismatchException`) → lifecycle.
  - SDL unions: `SendInvitationsResult`, `ResendInvitationResult`, `RevokeInvitationResult` += `InsufficientLeagueRoleError | InsufficientGroupRoleError`; `DeclineInvitationResult` += `InvitationRecipientMismatchError`.
- Policy cases (C11a): `decline` allow (invitee) and deny (admin who is not invitee); `revoke` allowed on an ACCEPTED invitation at the Cerbos level, rejected by the service as `InvitationAlreadyRespondedError`.

- [ ] **Step 1: Failing tests:**

```java
@Test void revokeAccepted_byAdmin_returnsAlreadyResponded()               // was top-level FORBIDDEN from the policy term
@Test void revoke_byInviteeOfUnlistedLeague_returnsInvitationNotFound()   // invitee reads the invitation but not the league: no leagueId leak
@Test void resend_byInviteeOfUnlistedLeague_returnsInvitationNotFound()
@Test void revoke_byMemberOfPublicLeague_returnsInsufficientLeagueRole()   // member invitee of a PUBLIC league (owner readable)
@Test void revoke_byStranger_returnsInvitationNotFound()
@Test void resend_byStrangerOnUnlistedLeague_returnsInvitationNotFound()
@Test void send_byMember_returnsInsufficientLeagueRole()
@Test void send_byStrangerOnUnlistedLeague_returnsOwnerNotFound()
@Test void decline_byAdminNotInvitee_returnsRecipientMismatch()
@Test void decline_byInvitee_declines()                                     // explicit decline action
@Test void acceptByToken_expiredInvitation_returnsExpiredErrorForRecipient()
@Test void acceptByToken_alreadyAccepted_returnsAlreadyRespondedForRecipient()
@Test void acceptByToken_usedToken_foreignUser_returnsRecipientMismatch()  // no status leak
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.InvitationIntegrationTest" --tests "com.wilton.playground.league.shared.controller.InvitationControllerGraphQlTest"` → FAIL.
- [ ] **Step 3: Implement** policy, enum, repository, gate, service order, controller catches, SDL. The reordered `acceptInvitation` keeps B2.4's `principal.attributes().clear()` as its last statement.
- [ ] **Step 4: Run** Step 2 + `--tests "com.wilton.playground.integration.LeagueScheduledJobsIntegrationTest"` (invitation expiry sweep) → PASS.
- [ ] **Step 5: Commit** — `fix(invites): explicit decline action, lifecycle after authz, typed role errors`

### Task B3.6: Invite links — `CreateInviteLinkResult` members, Rule 0, mutation AuthorizationError rule

**Files:**
- Modify: `J:league/shared/service/impl/InviteLinkServiceImpl.java:83-132` (create: owner read → `CREATE` → validate; `:93` → `InvalidInputException("maxUses", "MUST_BE_POSITIVE")`, `:96` → `InvalidInputException("expiresAt", "MUST_BE_FUTURE")`; revoke `:120-132`: load → `invite_link:read` → `InviteLinkNotFoundException` → `REVOKE`)
- Modify: `J:league/shared/controller/InviteLinkController.java:37-70`
- Modify: `G:invite/invitation.graphqls:506-512` → `union CreateInviteLinkResult = CreateInviteLinkResponse | InvitationOwnerNotFoundError | InvalidInputError | RateLimitError | InsufficientLeagueRoleError | InsufficientGroupRoleError`; `union RevokeInviteLinkResult = RevokeInviteLinkResponse | InviteLinkNotFoundError | InsufficientLeagueRoleError | InsufficientGroupRoleError`
- Test: `T:league/shared/controller/InviteLinkControllerGraphQlTest.java`, `T:integration/InvitationIntegrationTest.java`, `T:configuration/graphql/SchemaConventionsTest.java` (`AuthorizationErrors`)

**Interfaces:**
- Consumes: `InvitationOwnerReadGate` (B3.5), `InvalidInputError.from` (B3.2).
- Produces: `SchemaConventionsTest` constants for the rule "every mutation whose `SourceLocation.sourceName` is under `league/`, `group/` or `invite/` returns a union with an `AuthorizationError` member". Both exemption groups are **permanent** (PO-approved, recommendations-review §A); each entry is a `Map<String mutation, String reason>` with a one-line reason the test prints on failure, and the test also fails if an exempted mutation no longer exists:
  - `SELF_SERVICE_MUTATIONS` — no role can deny: `createGroup` ("`P:group.yaml` create: `roles: [user]`"), `createOrganization` ("`P:organization.yaml` create: `roles: [user]`"), `leaveLeague` / `leaveGroup` / `leaveOrganization` ("identity rule `userId == P.id`; last-admin is a state error"), `redeemInviteLink` ("`redeem` granted to any authenticated user with a valid token").
  - `DENIAL_HANDLED_MUTATIONS` — denial already collapses to not-found, or is typed per row: `upsertOccurrenceRsvp`, `removeOccurrenceRsvp`, `withdrawFromOccurrence`, `upsertStandingRsvp`, `removeStandingRsvp`, `createGameFromSeriesOccurrence` ("not-found: `P:game_series.yaml` read ≡ act, `SeriesAccess.lockAsMember` → `GameSeriesNotFoundError`"), `reportGameIssue` ("not-found: only a game read check, collapsed by `GameIssueReportServiceImpl`"), `createScheduledGames` ("typed per row: each `CreateScheduledGameResult` row carries `InsufficientLeagueRoleError`").
  - B4–B8 add no entries: every new league/group/invite mutation carries an `AuthorizationError` member.

- [ ] **Step 1: Failing tests:**

```java
@Test void createInviteLink_rateLimited_returnsRateLimitError()        // previously failed type resolution at runtime
@Test void createInviteLink_nonPositiveMaxUses_returnsInvalidInput()   // field "maxUses", code "MUST_BE_POSITIVE"
@Test void createInviteLink_pastExpiry_returnsInvalidInput()           // field "expiresAt", code "MUST_BE_FUTURE"
@Test void createInviteLink_byGroupMember_returnsInsufficientGroupRole()
@Test void createInviteLink_strangerOnUnlistedLeague_returnsOwnerNotFound()
@Test void revokeInviteLink_byStranger_returnsNotFound()
// SchemaConventionsTest.AuthorizationErrors
@Test void everyLeagueGroupInviteMutationUnionHasAnAuthorizationErrorMember()
@Test void everyExemptedMutationStillExists()                               // stale exemption keys fail
```

- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.league.shared.controller.InviteLinkControllerGraphQlTest" --tests "com.wilton.playground.integration.InvitationIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** Step 2 → PASS.
- [ ] **Step 5: Commit** — `fix(invites): typed errors and authorize-before-reveal for invite links`

### Task B3.7: Ready gate and open the PR

- [ ] **Step 1–5:** As B1.5 (`./gradlew test 2>&1 | tee /tmp/b3-test.txt`); the Phase 4 `e.getMessage()` grep must show no new use on `IllegalArgumentException` or other non-domain exceptions (I6 step 4). No V1 change.
- [ ] **Step 6:** Push and `gh pr create --base main --title "0104 B3 — Error-union convention: AuthorizationError, InvalidInputError, default type resolver, Rule 0"`. Body: SDL diff (B3 Produces), policy changes (`invitation.yaml` decline + revoke; `DECLINE` action), behaviour changes visible to C2 (FORBIDDEN → typed errors on invitation/link mutations; `UpdateUserPreferencesResult` now accepts `errorFragment`), the `SchemaConventionsTest` constants other PRs extend, VERIFICATION REPORT, attribution.

---

## Interfaces handed to B4–B8

| Produced in | Interface | Expected consumer |
| --- | --- | --- |
| B1.1 | `LeaguePermissionContext.isAllowedMany(PlaygroundPrincipal, List<PermissionActionsOnResource>) → Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>>`; `leagueResource(Long, Long, LeagueVisibility)` | B6 league `viewerCan`, B7 listings, B8 |
| B1.1/B2.1 | `LeagueService.readableLeagueIds(Set<Long>, PlaygroundPrincipal) → Set<Long>` (memo key `LeaguePrincipalAttributes.ATTR_READABLE_LEAGUES`); `administrableLeagueIds(Set<Long>, PlaygroundPrincipal)` | B4 read-first, B6, B7 `Owner`, B8 `calendarFeed` |
| B1.2 | membership-filtered `LeagueTeamRepository.findIdsWhereCaptain(Long)`; `T:league/competition/repository/LeagueTeamRepositoryTest` (created here) | B4 dispute/void, B6; B7 Task 2 extends the test class |
| B1.3 | `league.competition.domain.LeagueGameRole`; `GameResultSchemaContributor.viewerLeagueRole` | B6 |
| B1.3 | `T:integration/LeagueTestFixtures` — the one shared league fixture | all later integration tests; B5.2 extends it instead of adding `LeagueGameFixture` |
| B2.1/B2.4 | memo invalidation: own-role-changing service methods (create group/org, leave league/group/org, accept invitation, redeem link, self-targeted remove/promote/demote incl. org-admin self-removal) end with `principal.attributes().clear()` | B7 Task 4 (`invitation.owner` readable in the accept response) |
| B2.4 | `SchemaConventionsTest.LEAGUE_GROUP_OWNER_FIELDS` | B7 adds `Invitation.owner`, `InviteLink.owner` |
| B2.6 | `PlaygroundResourceAction.LIST_DEPARTED`; `LeagueMembershipService.findMembers(…, PlaygroundPrincipal)` | C4+ members page |
| B2.7 | `SecurityConstants.EMAIL_VERIFIED_AUTHORITY`; `AbstractIntegrationTest.authenticatedTester/WsTester(sub, username, email, emailVerified)` | email-delivery PR |
| B2.9 | `ManagedChatRoomError` / `ManagedChatRoomException` | B6 `ChatRoom.viewerCan`, C3 |
| B3.1 | name-based default type resolver (`<Type>` or `<Type>GraphQLDto`); `SchemaConventionsTest.EXPLICITLY_RESOLVED`, `EXPLICIT_RESOLVER_SAMPLES`, `DEFAULT_RESOLVED_INTERFACES` | B4 (new notification cases), B5 (`GameCancelledEvent` case, `InsufficientGameRoleError`), B7 (`Owner`) |
| B3.2 | SDL `interface AuthorizationError implements Error`; `InvalidInputError`; `common.exception.InvalidInputException(String field, String code)`; `common.controller.dto.error.InvalidInputError.from(…)`; `RESULT_SUFFIX_ALLOWLIST` | B5 `InsufficientGameRoleError implements Error & AuthorizationError`; B7 removes `CreateScheduledGameRowResult` from the allowlist |
| B3.4 | `LeaguePermissionContext.requireReadable(PlaygroundPrincipal, PermissionResource, Supplier<? extends RuntimeException>)`; WARN denial logs; `LeagueGameReadGate.requireReadableLeagueGame(Long gameId, PlaygroundPrincipal) → Game` (missing, non-league or unreadable → `GameNotFoundException`) | B4 confirm/dispute/void and B4.12a forfeit/reschedule, B5 |
| B3.5 | `InvitationOwnerReadGate.isReadable(OwnerType, Long, PlaygroundPrincipal)`; `PlaygroundResourceAction.DECLINE`; `InvitationRepository.findByToken` | B7 (`owner`, listings) |
| B3.3 | `common.controller.dto.error.RateLimitedError` (moved from core; SDL now in `G:errors.graphqls`) | any module needing a rate-limit union member |
| B3.6 | `SchemaConventionsTest.SELF_SERVICE_MUTATIONS`, `DENIAL_HANDLED_MUTATIONS` (permanent, reason per entry) | every new league/group/invite mutation (no new entries) |
| B2.6a | `LeagueTeam.roster` hides removed entries from viewers without `league_membership:list_departed` | C4+ team page |

## Open issues for the design

1. **`SchemaConventionsTest` AuthorizationError rule vs existing mutations.** **Resolved (PO, recommendations-review §A):** all 14 exemptions are permanent — six self-service mutations no role can deny, and eight whose denial already collapses to not-found (`game_series` read ≡ act; `reportGameIssue` read-only) or is typed per row (`createScheduledGames`). B3.6 encodes them as two permanent reason-annotated maps.
2. **`DeclineInvitationResult` needs an authorization member.** With the explicit identity-only `decline` action, an admin who can read the invitation but is not the invitee is denied after the read step; C2 requires a typed error there. The plan adds `InvitationRecipientMismatchError` to `DeclineInvitationResult` (B3.5); the design lists it only on `AcceptInvitationResult`.
3. **`InvitationRecipientMismatchError` lands before `AuthorizationError` exists.** N9 ships in B2, the interface in B3. The plan declares it `implements Error` in B2 and adds `& AuthorizationError` in B3.2 (additive for C2).
4. **`RevokeInviteLinkResult` role errors are unreachable under Rule 0.** `P:invite_link.yaml` grants `read` and `revoke` to the same derived roles, so after the read step a reader is always allowed to revoke. The plan adds the members (design text) but they never return.
5. **`RESULT_SUFFIX_ALLOWLIST` ordering.** The `Result`-suffix rule lands in B3, the `CreateScheduledGameRowResult` rename in B7. The plan allowlists it in B3 and B7 removes the entry.
6. **`IllegalArgumentException` surfaces as `BAD_REQUEST`, not `INTERNAL_ERROR`** (`GraphQLExceptionAdvice.java:91-100`), contrary to I6 step 4's wording. Not changed here. Also, `callIfNotOmittedRejectNull` is called from core (`GameServiceImpl:395`, `GameParticipantServiceImpl:469`) and `updateAthleticProfile` (`PlaygroundUserServiceImpl:207`), whose unions have no `InvalidInputError`; the plan adds an advice handler so those stay top-level `BAD_REQUEST`.
7. **`UpdateUserResult`'s source is mis-cited.** Its throw site is `PlaygroundUserServiceImpl.java:194` (`displayName`), not `UserPreferencesService.java:68`.
8. **`rotateIcalToken` rate limit.** **Resolved (PO, recommendations-review §C):** 5 per hour per user via a user-module limiter, returning the existing core `RateLimitedError` (name unchanged; the live client already selects it). B3.3 moves its SDL to `G:errors.graphqls` and its record to `common` so `user` can use it. Known remaining duplicate: the league `RateLimitError`/`RateLimitException` pair has the same shape; it is left in place (merging needs a client migration first).
9. **`ROLE_` vs `ROLE-`.** N9 says non-`ROLE_` authorities; `SecurityConstants.ROLE_PREFIX` is `"ROLE-"`. The plan filters on the constant.
10. **Read-first for `report`, `forfeit`, `reschedule`.** C2 step 2 lists them; I6 step 6 (B3) names only `reportWithScore`. **Resolved in cross-plan review:** B3.4 also reorders `report` and ships the shared `LeagueGameReadGate`; `forfeitGame`/`rescheduleGame` use it in B4.12a.
11. **Overlap between B1 and B2 on I11 step 0.** §4 gives B1 "membership-filtered captain derivation" and B2 "I11 step 0"; the plan puts the query filter (the security guarantee) in B1 and the departure clear plus the report/confirm/dispute denial tests in B2.
12. **N4 vs I5 split.** N4's decision includes `kind` and "null for non-actionable tokens", both tagged I5 (B7). B2 implements the preview fields only; exhausted links still return a preview with status `EXPIRED` until B7.
13. **N8 hides `invitedBy`, `departedAt`, `departureReason` on the viewer's own membership** (e.g. `LeaveLeagueResponse.membership`) unless they are a league admin — a literal reading of "league-admin only". Confirm that is intended.
14. ~~After B7 rejects email-only invitations, the N9 tests can no longer use `sendInvitations`.~~ **Resolved in cross-plan review:** B2.8 builds its fixtures by direct insert from the start.
15. **Deferred perf follow-up — anonymous viewers are uncached (review #7).** HTTP-anonymous requests carry a `null` principal, so every league-gated field resolver (`Game.league`, `result`, `outcome`, `members`, later `Owner`/`calendarFeed`) builds a fresh anonymous principal: about four attribute queries plus one Cerbos call per resolver per batch, against the design's I10 "one call per distinct league" bound. Not a task in B1–B3; anonymity stays `null` (the root league/game/group queries and five resolvers key on it). Candidate fixes for a later PR: short-circuit anonymous `readableLeagueIds` to PUBLIC leagues with a policy-parity test, or a per-request anonymous principal once every `null`-only check is audited.
