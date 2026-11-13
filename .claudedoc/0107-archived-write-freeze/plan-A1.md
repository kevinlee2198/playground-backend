# 0107 Backend A1 + Client W-A1: Archived Write-Freeze Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `updateLeague`, `updateGroup` and `updateOrganization` refuse an archived entity with that aggregate's typed archived error (O2). `createLeague` refuses an archived organization, and `createScheduledGame` stops revealing the archived state to non-admins. An archived organization resolves by id or slug as its SDL promises (O1). W-A1 syncs the schema.

**Architecture:**
- Each service checks the archived state inline, after the read and action checks (C2 step 4), and throws the aggregate's existing exception. Each controller maps it to the error type that the union already declares or (for `UpdateGroupResult`) now gains.
- The freeze is checked, not locked: `@Version` already makes either side of an archive-vs-update race fail at commit (D4).
- `OrganizationService.resolveByIdOrSlug` stops hiding archived orgs. That also fixes `League.organization`, which today nulls every non-null parent of a league whose org is archived (D5).

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec:** `.claudedoc/0105-upload-hardening/plan-U4.md` O1, O2, D3, D4 and "Later PRs → League chore"; C1–C12 in `.claudedoc/0104-api-client-alignment/design.md` §2. The plan reviews `a1-plan-design-review.md` (DS-*) and `a1-plan-db-review.md` (DB-*) are applied; "Rulings" lists what was not taken. Line numbers: backend `main` @ `585ad90c`, client `main` @ `6eaaa9a`; locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `W:` = client repo root `/home/kevinlee/workspace/playground/playground-web-client/`.

## Global Constraints

- **Branches.** Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-a1`, branch `0107-archived-write-freeze/a1-backend`, from `main` @ `585ad90c`. Client: `0107-archived-write-freeze/w-a1`, from client `main` @ `6eaaa9a`.
- **Implementer rules.** `.superpowers/sdd/plan-A1/implementer-rules-a1.md` binds every backend task; the controller writes it from `../playground-backend/.superpowers/sdd/archive/u4/implementer-rules-u4.md` with this worktree, branch and trailer. Logs go under `.superpowers/sdd/plan-A1/`.
- **TDD.** Failing test first, watched to fail; the task report states the RED result. A test that passes on `main` is labelled a *guard* and its run recorded.
- **Editing.** Backend source edits with Edit/Write only (no `sed -i`, heredocs, scripts or shell redirection into source). Never `git stash`.
- **Logging.** Never log tokens, MACs, keys, URLs, filenames or header values. Denials stay logged where `assertAllowed`/`requireReadable` decide them; the archived answer is a lifecycle answer and **is not logged**.
- **No migration, no Cerbos edit.** No Flyway file, no V1 edit, `git diff main -- cerbos/policies` empty. The PR says "no DB change".
- **Module edges unchanged.** Every change is inside `league`; `J:league/package-info.java` is untouched.
- **PATCH semantics** (undefined = unchanged, null = clear) are not altered; A1 adds a refusal before any field is read.
- **Transactions.** READ COMMITTED as today. No new lock, `@Lock`, `FOR UPDATE`, `isolation =`, or bulk write (D4).
- **Git.** Stage explicit paths, never `.claudedoc/`; one commit per task, `git commit -m "<subject>" -m "Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>"`. PR bodies never link `.claudedoc` files and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline FQNs. Unit tests: `MockitoAnnotations.openMocks(this)`, `@Nested`, AssertJ. Controller tests extend `AbstractGraphQlTest`; integration tests extend `AbstractIntegrationTest` with real Cerbos.
- **Client.** Vitest and existing helpers only; json-to-graphql-query objects, never strings; copy in `messages/en.json`; capture test output to a file; run the bare `npx playwright test` (chromium + firefox + webkit) once before ready.
- **Merge order: not lockstep** (W-A1 table). A1 merges, `../playground-backend` is pulled to `main`, then W-A1 syncs (C10).

## Decisions

**D1: A frozen write answers with the aggregate's own archived error, not `InvalidInputError{TARGET_ARCHIVED}`.**
- **Evidence.** `LeagueArchivedError{message, leagueId: ID!}`, `GroupArchivedError{message, groupId: ID!}` and `OrganizationArchivedError{message, organizationId: ID!}` exist. `UpdateLeagueResult`, `UpdateOrganizationResult` and `CreateLeagueResult` already declare theirs, unproduced (F2). `GroupArchivedError` is the live answer for game-series writes (F5). All three implement `Error`, not `AuthorizationError`: archived is a lifecycle answer.
- **Why not U4's shape.** U4 used `InvalidInputError` with a null field only because the resource module has no lifecycle type (U4 D5); C1 reserves `InvalidInputError` for field-mappable argument rules.
- **SDL diff, the only union change** (`G:group/group.graphqls:307-312`):
  ```graphql
  union UpdateGroupResult =
      UpdateGroupResponse
    | GroupNotFoundError
    | GroupArchivedError
    | InvalidTimezoneError
    | InsufficientGroupRoleError
    | StaleWriteError
  ```
- **Error docs (DS-I1).** `G:group/game-series.graphqls:264` (today "its series accept no further writes") becomes `"""The Group is archived and cannot accept the requested mutation."""`; `G:league/league.graphqls:283` gains `"""The League is archived and cannot accept the requested mutation."""`. Both now match `OrganizationArchivedError` (`organization.graphqls:166-168`). `GroupArchivedError` stays where it is declared (C12: one module, cosmetic).
- **Mutation docs** (inserted above each `update*`; `<X>` League/Group/Organization, `<E>` its error; DS-M3):
  ```graphql
  """
  Edit the <X>'s settings. Once the <X> is archived every call returns <E>, an empty input included.
  Callers who may not update the <X> get the same error they would get for an active <X>.
  """
  ```
  The Organization variant says "is archived (archivedAt set)". `archiveOrganization`'s doc (`organization.graphqls:264-268`) gains `Archiving is permanent. updateOrganization then returns OrganizationArchivedError, and createLeague refuses new Leagues under it.` (final review M1: "Terminal" overstated the freeze, since admin-roster writes still succeed on an archived org.) `createLeague`'s doc (`league.graphqls:400-405`) gains `Returns OrganizationArchivedError when the Organization is archived (only to a caller who may create leagues in it).`
- **Message copy** (PO-A1-3): `"League 10 is archived"`, `"Group 99 is archived"`, new `"Organization 5 is archived"`, as `createScheduledGame` and the series writes already send.
- **Cost if wrong:** union members and controller catches swap; no data change.

**D2: The check is inline in each service, after the action check and before everything else** (C2 step 4).
- **Update order:** load → read (league only) → `UPDATE` → **archived** → `expectedVersion` → timezone → apply → save. Archived beats stale and invalid input: archive bumps `@Version`, so every form opened before it is stale, and a `StaleWriteError` first would send the client into a refetch-and-retry that can only end at the archived answer. Mirrors `updateGameSeries` (`GameSeriesServiceImpl.java:302-305`).
- **No shared helper:** three entity types, three exceptions, across `competition` and `casual`.
- **Exceptions.** Reuse `LeagueArchivedException(Long)`, `GroupArchivedException(Long)`; add `OrganizationArchivedException(Long)` in `J:league/exception/`, modelled on `LeagueArchivedException` (no getter). Every controller echoes the input id (`input.leagueId()`, `input.groupId()`, `input.organizationId()`; DS-M4).
- **Who learns what** (DS before/after): only a caller who passes the action check gets the archived answer; everyone else's answer is unchanged (F7). For PUBLIC leagues and (after D5) organizations the archived state is public through reads anyway; the property matters for UNLISTED leagues and groups, where it holds.
- **Cost if wrong:** moving one `if` per service.

**D3: An empty patch on an archived entity is refused too.** The freeze is on the entity, not the diff; `updateGameSeries` also refuses before reading any field. `archiveX` stays idempotent (F3). Cost if wrong: an "any field present" guard and a flipped test.

**D4: Checked, not locked, with no DB guard** (F9; DB review traced).
- **Guarantee.** `League`, `Group` and `Organization` carry `@Version` (default `OptimisticLockType.VERSION`), every write to the three tables goes through those entities (no `@Modifying`, native or JDBC writes), and every `archiveX` is setter + `save`, so it bumps the version. A full-row `UPDATE … WHERE id=? AND version=n` that lost the race matches 0 rows and rolls back. The guarantee rests on `@Version` alone; `@DynamicUpdate` would not weaken it (DS-M1).
- **Both directions (DB-I2).** An update that loaded before an archive committed fails at commit, so it can never write after the archive or write `ACTIVE` back. An update that commits **before the archive loads** is ordered before it. One that commits **while an archive is in flight** makes the archive fail at commit: nothing written, `archiveGroup`'s series cascade and the event rolled back; the admin retries.
- **Invariant (DB-M6).** This relies on archive being terminal: no unarchive path (`setStatus(ACTIVE)` only in create, `setArchivedAt` only `Instant.now()`). An unarchive feature must revisit D4.
- **No lock:** a `FOR UPDATE` would serialize every update and archive for no extra guarantee. **No DB guard:** a trigger or `CHECK` is redundant with `@Version` plus the check, needs an exemption for the archive write itself, and forces a V1 edit and DB reset.
- **Residuals.** A no-op update issues no UPDATE and may return the pre-archive state (nothing written). The losing update **and** the losing archive get a top-level error (O-A1-1); archive unions have no `StaleWriteError`.
- **Pinned** by Task 3 through the real services, so a bulk-update rewrite, a re-load after the check, or a dropped `@Version` breaks a test. **Cost if wrong:** an archived entity reverted to ACTIVE; Task 3's stop gate catches it.

**D5: Archived organizations become resolvable by id and slug** (O1; PO-A1-1 default A).
- **Why A.** Consistent with the type doc (`organization.graphqls:14-16`), the unconditional Cerbos `organization:read` (`P:organization.yaml:19-25`), the logo guard's `TARGET_ARCHIVED` (F12), and league/group lookups (F10).
- **It fixes a live bug (DS-I5).** `League.organization: Organization!` resolves through the same method (`LeagueController.java:335-356`). On `main` a league under an archived org that selects `organization` resolves null into a non-null field, which nulls every enclosing non-null parent up to the nearest nullable field: the whole `myLeagues`/`leagues` connection (`LeagueEdge.node: League!`, `edges: [LeagueEdge!]!`, `LeagueConnection!`), or the whole `updateLeague` response after a **committed** write (`UpdateLeagueResponse.league: League!`). The SDL says such leagues "continue to enforce their own archive state independently".
- **Change.** Drop the two `.filter(org -> org.getArchivedAt() == null)` (`OrganizationServiceImpl.java:229, 231`); fix the Javadoc (`OrganizationService.java:57`) and the self-contradicting query doc (`organization.graphqls:232-236`):
  ```graphql
  """
  Resolve a single Organization by numeric id or by slug. Returns null for an unknown id or slug.
  Archived organizations resolve, with archivedAt set. Readable without authentication — anonymous
  callers get the same PUBLIC projection as signed-in non-members.
  """
  ```
  The SQL is byte-identical (Java-side filters); `organization.slug` is a full `UNIQUE`, so an archived org keeps its slug and the lookup can never see two rows (DB review).
- **Newly visible, to anyone:** an archived org's `slug`, `name`, `description`, `logo`, `archivedAt`, `createdBy`, `admins`, `viewerIsAdmin` and its ACTIVE leagues (each still read-gated). That is the projection every active org already exposes. With D1–D3 that text is also frozen (PO-A1-4).
- **Listings unchanged:** `organizations` and `myOrganizations` keep filtering archived orgs (F11; PO-A1-6 → A2).
- **Cost if wrong (B):** restore the filters; add an `archived` attribute and an `archivedAt == null` read term to every org resource; make `League.organization` nullable (breaking), or the list breakage above stays; the logo guard and `updateOrganization` answer not-found instead of archived.

**D6: U4's D3 (attribute builders onto `LeaguePermissionContext`) is Later.** It does not fall out of A1, which touches no builder, and it adds three main files (plus `IcalFeedServiceImpl.java:391`'s copy) and three test files (`GroupServiceImplTest:463` dereferences the built resource; `LogoUploadGuardTest:282-286` asserts its attributes; the mock would need `thenCallRealMethod()` as `LeagueServiceImplTest:400-403`). A pure authorization refactor deserves its own reviewer. Cost if wrong: none at runtime.

**D7: W-A1 is a schema sync only** — no copy, no UI, no new contract test. The client calls none of these mutations, never queries `organization`, and has no league, group or organization screen (F14); the existing contract tests re-validate every real selection. Copy ships with the settings forms (Later).

**D8: Two adjacent league writes join A1 in C2 order** (DS-I2, DS-I3; PO-A1-5), in their own task (Task 2) because they change mutations other than `update*` and a reviewer can judge them apart; Task 2 consumes Task 1's `OrganizationArchivedException`.
- **`createLeague` under an archived org.** `existsById` (`LeagueServiceImpl.java:101-103`) becomes `findById(...).orElseThrow(OrganizationNotFoundException)`; after `assertAllowed(…, CREATE)` (`:112`) it throws `OrganizationArchivedException` when `archivedAt != null`. Org admins of an archived org still hold `org_admin` (`LeaguePrincipalAttributeContributor.java:55-59` does not filter), so only they learn it. The pre-authz timezone/defaults validation is left as is. **Residual (checked, not locked):** a create racing an org archive can land, because `createLeague` writes no org row and `@Version` cannot see it (same class as U4 DB-M3).
- **`createScheduledGame(s)`** moves `:146-148` (archived) below `assertLeagueAllowed(…, UPDATE)` (`:149`). Admins' answer is unchanged; non-admins stop getting `LeagueArchivedError`. No union change. The missing read step (a stranger on UNLISTED gets a role error, not not-found) stays Later (league Rule 0).
- Cost if wrong: one `if` moved back; one catch and one `findById` reverted.

**Client-visible changes (for the PR):**

| Change | Breaking? |
|---|---|
| `update{League,Group,Organization}` on an archived entity: edits → `LeagueArchivedError` / `GroupArchivedError` / `OrganizationArchivedError` | **Yes** for a caller editing archived entities; no client does (F14) |
| `createLeague` under an archived org: creates → `OrganizationArchivedError` | **Yes** likewise; no client calls it |
| `createScheduledGame(s)` by a non-admin on an archived league: `LeagueArchivedError` → `InsufficientLeagueRoleError` | **Yes** likewise; no client calls it |
| `UpdateGroupResult` += `GroupArchivedError`; error doc strings | No: additive; `... on Error` covers it |
| `organization(idOrSlug)` returns archived orgs; `League.organization` resolves them | **Yes** for a caller relying on null; no client queries either |

## Product-owner decisions needed

**Answered 2026-11-13: every recommended default below is accepted.** The user chose PO-A1-1 A (resolvable), PO-A1-4 full freeze, and for scope "two cheap fixes now, rest later" (PO-A1-2 with PO-A1-5 and D8's reorder pulled in). PO-A1-3 (copy only) was taken as its default without asking. The tasks implement these defaults and the PR lists them.

| # | Decision | Recommended default | What each answer costs | Where it lives |
|---|---|---|---|---|
| PO-A1-1 | O1: are archived orgs resolvable by id/slug (A) or hidden (B)? | **A** (D5) | **A:** two filters, two doc fixes; the archived org's public projection is readable as for any org; `League.organization` stops breaking lists and responses. **B:** a Cerbos attribute and read term on every org resource; `League.organization` must become nullable (breaking) or the list breakage stays; logo guard and `updateOrganization` answer not-found | Task 4 |
| PO-A1-2 | The ~45 other tree mutations that ignore archived state (F4): fix in A1 or follow-up A2? | **A2**, except PO-A1-5 and D8's reorder, pulled in | **Now:** ~10× diff, ~30 unions gain members, four product calls first (leave/remove from an archived league? confirm or dispute results? accept pending invitations?). **A2:** the holes stay open, notably joining an archived league or group by invite link | Later |
| PO-A1-3 | Server message for the archived errors | `"<Type> <id> is archived"` | Copy only; clients map `__typename` | the three exceptions |
| PO-A1-4 | May an admin still clear or replace `name`/`description` on an archived entity, as PO-U4-1 allows logo removal? (DS-I4) | **Full freeze**; moderation of archived content is an operator path (Later) | **Freeze:** matches the SDL's "terminal write-freeze", costs nothing; defaced text on an archived org stays publicly readable (D5) until an operator path exists (no GraphQL caller holds `system`; no unarchive or hard delete). **Allow `description: null` only:** one exemption branch per service and one test each, and D3's "freeze is on the entity" gains an exception | Task 1 |
| PO-A1-5 | Does an archived org refuse new leagues (`createLeague` → `OrganizationArchivedError`, as its union and error doc state)? (DS-I2) | **Refuse** (D8) | **Refuse:** one `findById`, one check, one catch. **Allow:** the declared member stays dead (C6), and new leagues appear on the archived org's public page | Task 2 |

## Verified facts (backend `585ad90c`, client `6eaaa9a`)

| # | Claim | Evidence |
|---|---|---|
| F1 | **Today the three updates edit archived entities.** League: `requireById` → `requireReadable` → `assertAllowed(UPDATE)` → `expectedVersion` → timezone → set → save. Group/Org: `requireById` → `assertAllowed(UPDATE)` → `expectedVersion` → (timezone, group) → set → save. None reads `status`/`archivedAt` | `LeagueServiceImpl.java:165-196`; `GroupServiceImpl.java:147-173`; `OrganizationServiceImpl.java:103-126` |
| F2 | **Declared, unproduced archived members.** `UpdateLeagueResult` ∋ `LeagueArchivedError`; `UpdateOrganizationResult` ∋ `OrganizationArchivedError`; `CreateLeagueResult` ∋ `OrganizationArchivedError`; `UpdateGroupResult` has none. Controllers catch NotFound, InvalidTimezone, AccessDenied, StaleWrite. Producers today: `LeagueScheduleController.java:200`, `GameSeriesController.java:121, 147, 340` (4 hits) | `G:league/league.graphqls:308-324`; `G:group/group.graphqls:307-312`; `G:league/organization.graphqls:198-203`; `LeagueController.java:159-200`; `GroupController.java:137-153`; `OrganizationController.java:129-144` |
| F3 | **Archive is idempotent** on an archived entity (no write, no event); `OrganizationArchivedEvent` has no listener | `LeagueServiceImpl.java:206-208`; `GroupServiceImpl.java:181-183`; `OrganizationServiceImpl.java:135-137` |
| F4 | **Freeze inventory.** `grep -rnE "LeagueStatus\.\|GroupStatus\.\|getArchivedAt\(\)" J:league` hits only the "yes" rows below and archive/discovery code | table below |
| F5 | **The domain's freeze exemplar is C2-ordered**: series writes authorize, then `requireActive` → `GroupArchivedError` | `GameSeriesServiceImpl.java:264-272, 302-305, 422-427, 467-471` |
| F6 | **`createScheduledGame` checks archived before authorizing and has no read step**: a stranger gets `LeagueArchivedError` for an archived UNLISTED league, `InsufficientLeagueRoleError` for an active one; `createScheduledGames` calls it per row | `LeagueScheduleServiceImpl.java:142-149, 208-215` |
| F7 | **Who gets what** (stranger = no membership, member = non-admin member). League: stranger on UNLISTED → `LeagueNotFoundError`; stranger on PUBLIC or member → `InsufficientLeagueRoleError`. Group (no read step in any `casual/service/impl` class): stranger and member → `InsufficientGroupRoleError`. Org (read unconditional): non-admin → `InsufficientOrganizationRoleError`. Admin on archived: `Update*Response` today, the archived error after A1; nobody else changes | F1; `LeagueRuleZeroIntegrationTest.java:62-104`; `P:league.yaml:22-57`; `P:group.yaml:20-42`; `P:organization.yaml:19-40` |
| F8 | Org admins hold `league:update` on their org's leagues and keep `org_admin` after the org is archived; leagues of an archived org stay ACTIVE | `P:derived_roles_league.yaml:24-37`; `LeaguePrincipalAttributeContributor.java:55-59`; F3 |
| F9 | **Versioned writes only.** `@Version` on all three; no `@OptimisticLock(excluded)`; no `@Modifying`/native/JDBC writes on the three tables; archive is setter + `save`. `save` on a managed entity is a no-flush `merge`, so the in-method `catch (ObjectOptimisticLockingFailureException)` is dead and a conflict surfaces at `JpaTransactionManager.doCommit`; `GraphQLExceptionAdvice` has no handler for it → top-level `INTERNAL_ERROR`. Archive unions have no `StaleWriteError` | `League.java:92-94`; `Group.java:73-75`; `Organization.java:43-45`; `LeagueServiceImpl.java:191-195, 209-210`; `GroupServiceImpl.java:168-172, 184-185`; `OrganizationServiceImpl.java:121-125, 138-139`; `league.graphqls:326-329`; `group.graphqls:314-317`; `organization.graphqls:205-208` |
| F10 | **League and group lookups resolve archived entities**, gated by a Cerbos `read` with no status term | `LeagueServiceImpl.java:215-223`; `GroupServiceImpl.java:201-213`; `P:league.yaml:22-42`; `P:group.yaml:20-26` |
| F11 | **The org lookup hides archived orgs, against its own type doc**; the query doc agrees with the code. Listings filter archived (`searchOrganizations`, `findMyOrganizations`); `myLeagues`/`myGroups` do not | `OrganizationServiceImpl.java:221-273`; `OrganizationService.java:57`; `organization.graphqls:14-16, 232-236`; `LeagueServiceImpl.java:373-392`; `GroupServiceImpl.java:230-247` |
| F12 | **`resolveByIdOrSlug` callers:** `organization(idOrSlug)` and the `League.organization` batch (null for an unresolved org into `Organization!`). `LogoUploadGuard` loads with `findById` (archived included) → read → update → `TARGET_ARCHIVED`. `Organization.logo` hangs off a resolved org | `OrganizationController.java:84-86`; `LeagueController.java:335-356`; `league.graphqls:59, 167, 171, 238-246`; `LogoUploadGuard.java:94-126`; `LogoController.java:48-50` |
| F13 | **Test seams.** Outer `TransactionTemplate` + inner `PROPAGATION_REQUIRES_NEW`; a constructed `principal(id, sub)` for direct service calls; fixtures `LeagueTestFixtures.{createOrganization, createLeague, addMember, addOrgAdmin}`, `GroupTestFixtures.{createGroup, addGroupMember}`; a series via `createGameSeries` | `ChatRoomReadOnlyPersistenceIntegrationTest.java:37-54`; `SameRequestRoleMemoIntegrationTest.java:115-131`; `GameSeriesIntegrationTest.java:86` |
| F14 | **The client has no league, group or organization UI** and selects none of these mutations or `organization`; it maps union errors by `__typename`, errors selected through `errorFragment` | `grep -rn -i "updateLeague\|updateGroup\|updateOrganization\|createLeague\|createScheduledGame\|idOrSlug\|ArchivedError" W:src W:__tests__ W:tests`: no hits; `W:src/lib/graphql-fragments.ts:555` |
| F15 | **The client schema is generated from `../playground-backend`**; `GroupArchivedError` appears on 5 lines; contract tests read `HEAD:schema.graphqls` | `W:package.json:14`; `W:__tests__/helpers/schema-contract.ts:5-12` |

**F4 freeze inventory** (every mutation writing to a League, Group or Organization tree):

| Mutations | Freeze today | Evidence |
|---|---|---|
| `updateLeague`, `updateGroup`, `updateOrganization` | **No**, edits (Task 1) | F1 |
| `archiveLeague`, `archiveGroup`, `archiveOrganization` | Idempotent | F3 |
| Logo set/replace | **Yes:** `InvalidInputError{field: null, code: TARGET_ARCHIVED}`; removal allowed (PO-U4-1) | `LogoUploadGuard.java:106-126` |
| `createScheduledGame(s)` | **Yes**, but before authorization (F6; Task 2) | `LeagueScheduleServiceImpl.java:142-149` |
| `createGameSeries`, `updateGameSeries`, `add/removeGameSeriesSkipDate` | **Yes:** `GroupArchivedError`, after authorization | F5 |
| `endGameSeries`, `createGameFromSeriesOccurrence`, occurrence and standing RSVP writes | **Indirect:** archive ends every ACTIVE series; these refuse ENDED | `GroupServiceImpl.java:187-195`; `OccurrenceRsvpServiceImpl.java:360-361`; `StandingRsvpServiceImpl.java:112-113`; `GameFromSeriesServiceImpl.java:109` |
| League and group chat | **Yes:** room marked read-only on archive | `LeagueChatRoomSyncListener.java:99-117` |
| `createLeague` under an archived org | **No**, though declared (Task 2) | `LeagueServiceImpl.java:101-112`; `league.graphqls:311` |
| `addLeagueMember`, `promote/demote`, `removeLeagueMember`, `leaveLeague` | **No**; four declare an unproduced `LeagueArchivedError` | `LeagueMembershipServiceImpl.java:120-165`; `league.graphqls:334, 341, 347, 354` |
| Season writes (4) | **No**; `CreateSeasonResult` declares an unproduced `LeagueArchivedError` | `SeasonServiceImpl.java:94-223`; `season.graphqls:181` |
| League team (5) and player (7) writes | **No** for the league; only a team's own `archivedAt` | `LeagueTeamServiceImpl.java:93-190`; `LeaguePlayerServiceImpl.java:89-260, 346-349` |
| `rescheduleGame`, `forfeitGame`, `refreshTeamInstanceFromTeam`; result writes; `reportGameIssue` | **No** | `LeagueScheduleServiceImpl.java:222-298`; `GameResultServiceImpl.java:129-342`; `GameIssueReportServiceImpl.java:36` |
| Group membership (5) and player (4) writes | **No** | `GroupMembershipServiceImpl.java:102-144`; `GroupPlayerServiceImpl.java:53-112` |
| `add/removeOrganizationAdmin`, `leaveOrganization` | **No** | `OrganizationServiceImpl.java:145-219` |
| Invitation and invite-link writes (8), `resolveInvite` | **No** owner-status check, though `resolveInvite`'s SDL promises null for an archived owner | `InvitationServiceImpl.java:141-400`; `InviteLinkServiceImpl.java:99-200`; `invitation.graphqls:410-412, 571` |

## Review Focus

1. **An empty or no-op update on an archived entity** (autosave sending only the id) → the archived error. Tests: `archived_emptyPatch_throws<X>Archived` (unit ×3), `archivedLeague_emptyPatch_returnsLeagueArchivedError` (Task 1).
2. **A non-admin or stranger writes to an archived entity** → the answer an active one gives. Tests: `archivedUnlistedLeague_stranger_returnsLeagueNotFoundError`, `archivedLeague_member_returnsInsufficientLeagueRoleError`, `archivedGroup_member_returnsInsufficientGroupRoleError`, `group_stranger_sameAnswerForArchivedAndActiveGroup`, `archivedOrganization_nonAdmin_returnsInsufficientOrganizationRoleError` (Task 1); `createScheduledGame_stranger_sameAnswerForArchivedAndActiveUnlistedLeague` (Task 2).
3. **Archived + stale `expectedVersion` + invalid timezone in one call** → the archived error. Tests: `archived_withStaleVersionAndBadTimezone_throws{League,Group}Archived`, `archived_withStaleVersion_throwsOrganizationArchived` (Task 1).
4. **Archive and update race** (two admins, two tabs) → whichever commits first stands, the loser fails, nothing is reverted. Tests: `staleUpdate_afterArchiveCommits_*_failsAndArchiveStands` and `staleArchive_afterUpdateCommits_*_failsAndUpdateStands` (Task 3).
5. **Leagues under an archived org, in a list or a mutation response** → the org with `archivedAt` set, not `data: null`. Tests: `myLeagues_withALeagueUnderAnArchivedOrganization_returnsTheConnection`, `leagueOfArchivedOrganization_staysUpdatable_andReturnsItsOrganization`, `leagueUnderArchivedOrganization_resolvesItsOrganization` (Task 4).

Also pinned: an org admin (not a member) on an archived UNLISTED league gets `LeagueArchivedError` (Task 1); an org admin creating a league under an archived org gets `OrganizationArchivedError` (Task 2).

## Rulings on review findings

All Important findings (DS-I1–I5, DB-I1–I2) are applied. Minors:

- **Applied:** DS-M1 (D4 rationale, `@Version` stop-gate grep, symmetric loser), DS-M2 (W1 checks union membership), DS-M3 (docstring wording), DS-M4 (`input.groupId()`), DS-M5 (module-scope and log greps), DS-M6 (= DB-I1), DS-M7 (parity test, widened Later), DS-M9 (A2 alternative), DS-M10 (→ A2 product input, per controller), DB-M2 (supertype, `version = v0 + 1`, `isSameAs`), DB-M3 (version-bypass grep), DB-M5 (PR "flagged" line), DB-M6 (D4 invariant).
- **DS-M8 / DB-M4 (`League.organization` via `findAllByIds`): not taken; Later.** Behaviour-neutral perf change; Task 4 stays a pure semantics change (DB-M4's preference).
- **DB-M1 (`saveAndFlush` so the update loser gets `StaleWriteError`): not taken; Later.** It changes the wire answer of every update-vs-update race in three mutations while Season, LeagueTeam and GameSeries keep the dead catch; one consistent change across all six is cleaner. Task 3's construction is agnostic to it.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O-A1-1: Race losers get a top-level error.** The losing update (not `StaleWriteError`) and, symmetrically, the losing archive (its union has no `StaleWriteError`) surface as `INTERNAL_ERROR` (F9). Data-safe; accepted residual; fix Later (DB-M1).
- **O-A1-2: Group mutations skip C2 step 2 (read).** A non-member gets `InsufficientGroupRoleError` for a real id and `GroupNotFoundError` for an unknown one. A1 keeps it: the archived check sits after the update check, and Task 1 pins parity (archived = active) rather than the deviation. Group Rule 0 across every group mutation is Later.
- **O-A1-3:** `LogoIntegrationTest.java:602`'s comment says `organization(idOrSlug)` "hides an archived organization"; Task 4 rewrites it.

## File map

- **Create (main):** `J:league/exception/OrganizationArchivedException.java`
- **Modify (main, 14):**
  - Services: `J:league/competition/service/impl/{LeagueServiceImpl,OrganizationServiceImpl,LeagueScheduleServiceImpl}.java`, `J:league/casual/service/impl/GroupServiceImpl.java`
  - Interfaces (Javadoc): `J:league/competition/service/{LeagueService,OrganizationService}.java`, `J:league/casual/service/GroupService.java`
  - Controllers: `J:league/competition/controller/{LeagueController,OrganizationController}.java`, `J:league/casual/controller/GroupController.java`
  - SDL: `G:league/{league,organization}.graphqls`, `G:group/{group,game-series}.graphqls`
- **Create (test):** `T:integration/{ArchivedWriteFreezeIntegrationTest,ArchiveUpdateRaceIntegrationTest,ArchivedOrganizationLookupIntegrationTest}.java`
- **Modify (test):** `T:league/competition/service/impl/{LeagueServiceImplTest,OrganizationServiceImplTest,LeagueScheduleServiceImplTest}.java`, `T:league/casual/service/impl/GroupServiceImplTest.java`, `T:league/competition/controller/{LeagueControllerGraphQlTest,OrganizationControllerGraphQlTest}.java`, `T:league/casual/controller/GroupControllerGraphQlTest.java`, `T:configuration/graphql/SchemaConventionsTest.java`, `T:integration/LogoIntegrationTest.java`

---

### Task 1: The three updates refuse an archived entity (D1, D2, D3)

**Seat:** `design`. Load `graphql-best-practice` and `springboot-test-driven-development` first.

**Files:**
- Create: `J:league/exception/OrganizationArchivedException.java`
- Services, check right after the `UPDATE` check: `LeagueServiceImpl.java:165-196` (after `:171-172`), `GroupServiceImpl.java:147-173` (after `:151-152`), `OrganizationServiceImpl.java:103-126` (after `:107-108`).
- Interfaces: `LeagueService.java:25` and `GroupService.java:26` gain one-line Javadocs; `OrganizationService.java:32-36` a sentence: "Refused with `<X>ArchivedException` once archived, after the read and update checks and before the version check."
- Controllers, one catch each: `LeagueController.java:183-200` `LeagueArchivedException → new LeagueArchivedError(e.getMessage(), input.leagueId())`; `GroupController.java:137-153` `GroupArchivedException → new GroupArchivedError(e.getMessage(), input.groupId())`; `OrganizationController.java:129-144` `OrganizationArchivedException → new OrganizationArchivedError(e.getMessage(), input.organizationId())`.
- SDL: the D1 union; the three `update*` docs (`league.graphqls:407`, `group.graphqls:399`, `organization.graphqls:263`); the two error docs (`game-series.graphqls:264`, `league.graphqls:283`); the `archiveOrganization` sentence.
- Test: the three service tests, the three controller tests, `SchemaConventionsTest`, `T:integration/ArchivedWriteFreezeIntegrationTest.java` (create).

**Interfaces:**
- Produces: `public class OrganizationArchivedException extends RuntimeException`, constructor `(Long organizationId)`, message `"Organization " + organizationId + " is archived"` (Task 2 consumes it).
- Changes: each `update*` throws its exception when `league.getStatus() == LeagueStatus.ARCHIVED`, `group.getStatus() == GroupStatus.ARCHIVED`, or `organization.getArchivedAt() != null`, immediately after `assertAllowed(…, UPDATE)`. Signatures unchanged.
- Consumes: `LeagueArchivedException(Long)`, `GroupArchivedException(Long)`, the three `*ArchivedError(String, Long)` records.

- [ ] **Step 1: Write the failing tests**

```java
// LeagueServiceImplTest: new @Nested class UpdateLeague (league 10, ARCHIVED, version 3)
@Test void archived_admin_throwsLeagueArchived_afterReadAndUpdate_nothingSaved() {
  // hasMessage("League 10 is archived"); InOrder: requireReadable(...) then assertAllowed(..., UPDATE); save never
}
@Test void archived_emptyPatch_throwsLeagueArchived() { /* new UpdateLeagueRequest(10L, null, null, null, null, null) */ }
@Test void archived_nonAdmin_throwsAccessDenied_notArchived() { /* doThrow(AccessDeniedException).when(assertAllowed) */ }
@Test void archived_withStaleVersionAndBadTimezone_throwsLeagueArchived() { /* expectedVersion 2L, "Mars/Olympus" */ }
@Test void active_updatesProvidedFieldsOnly() { /* guard */ }
// GroupServiceImplTest.UpdateGroup (99, ARCHIVED): the same four with GroupArchivedException, "Group 99 is archived"
// OrganizationServiceImplTest: new @Nested UpdateOrganization (5, archivedAt = now): the same with
//   OrganizationArchivedException, "Organization 5 is archived"; stale test archived_withStaleVersion_throwsOrganizationArchived

// Controller tests (mock throws; assert __typename, the echoed input id, the message)
@Test void updateLeague_archived_returnsLeagueArchivedError() { /* leagueId "10" */ }
@Test void updateGroup_archived_returnsGroupArchivedError() { /* groupId "99" */ }
@Test void updateOrganization_archived_returnsOrganizationArchivedError() { /* organizationId "5" */ }

// SchemaConventionsTest: new @Nested class ArchivedFreeze
@Test void writeUnions_carryTheirAggregatesArchivedError() {
  // UpdateLeagueResult ∋ LeagueArchivedError; UpdateGroupResult ∋ GroupArchivedError;
  // UpdateOrganizationResult ∋ OrganizationArchivedError; CreateLeagueResult ∋ OrganizationArchivedError
}
@Test void archivedErrorDocs_areGeneric() {
  // description of LeagueArchivedError, GroupArchivedError, OrganizationArchivedError each ends
  // "is archived and cannot accept the requested mutation."
}

// ArchivedWriteFreezeIntegrationTest (real Cerbos; archive through the mutations). Each "returns…Error" test also
// reads the name through JdbcTemplate and asserts it is unchanged.
@Test void archivedLeague_admin_update_returnsLeagueArchivedError_nameUnchanged() { }
@Test void archivedLeague_emptyPatch_returnsLeagueArchivedError() { /* input: { leagueId } only */ }
@Test void orgAdmin_archivedUnlistedLeague_returnsLeagueArchivedError() { /* addOrgAdmin, not a member */ }
@Test void archivedUnlistedLeague_stranger_returnsLeagueNotFoundError() { /* guard */ }
@Test void archivedLeague_member_returnsInsufficientLeagueRoleError() { /* guard */ }
@Test void archivedGroup_admin_update_returnsGroupArchivedError_nameUnchanged() { }
@Test void archivedGroup_member_returnsInsufficientGroupRoleError() { /* guard */ }
@Test void group_stranger_sameAnswerForArchivedAndActiveGroup() { /* guard; equal __typename for both (DS-M7) */ }
@Test void archivedOrganization_admin_update_returnsOrganizationArchivedError_nameUnchanged() { }
@Test void archivedOrganization_nonAdmin_returnsInsufficientOrganizationRoleError() { /* guard */ }
```

- [ ] **Step 2: Run and verify RED.** `./gradlew test --tests "com.wilton.playground.league.*ServiceImplTest" --tests "com.wilton.playground.league.*ControllerGraphQlTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.integration.ArchivedWriteFreezeIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A1/a1-t1-red.log`, with `OrganizationArchivedException` created so tests compile. Expected: archived service tests fail (no exception, `save` called); controller tests fail (top-level error); `writeUnions_…` fails on `UpdateGroupResult` only; `archivedErrorDocs_…` fails on League and Group; admin, empty-patch and org-admin integration tests get `Update*Response`; every *guard* passes.
- [ ] **Step 3: Implement** the Files list and Interfaces.
- [ ] **Step 4: Verify GREEN.** Step 2 command plus `--tests "com.wilton.playground.integration.LeagueRuleZeroIntegrationTest" --tests "com.wilton.playground.integration.GroupIntegrationTest" --tests "com.wilton.playground.integration.CalendarFeedIntegrationTest"`; then the full `./gradlew test`.
- [ ] **Step 5: Commit** `feat(leagues): updateLeague, updateGroup and updateOrganization honour the archived write-freeze`.

### Task 2: `createLeague` refuses an archived org; `createScheduledGame` authorizes first (D8, PO-A1-5)

**Seat:** `design` (C2 order, disclosure).

**Files:**
- `LeagueServiceImpl.java:98-163`: `existsById` (`:101-103`) → `organizationRepository.findById(...).orElseThrow(() -> new OrganizationNotFoundException(id))`; after `assertAllowed(…, CREATE)` (`:112`) throw `OrganizationArchivedException(org.getId())` when archived. `LeagueService.java:16-22` Javadoc gains the sentence.
- `LeagueController.java:159-181`: `catch (OrganizationArchivedException e) → new OrganizationArchivedError(e.getMessage(), input.organizationId())`.
- `LeagueScheduleServiceImpl.java:142-149`: move the archived check (`:146-148`) below `assertLeagueAllowed(principal, league, UPDATE)` (`:149`).
- SDL: the `createLeague` doc sentence (D1).
- Test: `LeagueServiceImplTest` (`CreateLeague` nest: migrate the `existsById(ORG_ID)` setUp stub and `organizationMissing_throwsOrgNotFound` to `findById`), `LeagueScheduleServiceImplTest`, `LeagueControllerGraphQlTest`, `ArchivedWriteFreezeIntegrationTest`.

**Interfaces:** Consumes `OrganizationArchivedException(Long)` (Task 1). `createLeague` / `createScheduledGame` signatures unchanged.

- [ ] **Step 1: Write the failing tests**

```java
// LeagueServiceImplTest.CreateLeague
@Test void createLeague_archivedOrg_orgAdmin_throwsOrganizationArchived_nothingSaved() {
  // InOrder: assertAllowed(..., CREATE) then throw; leagueRepository.save and chatRoomService never
}
@Test void createLeague_archivedOrg_nonAdmin_throwsAccessDenied() { }
// LeagueScheduleServiceImplTest (existing leagueArchived_throwsLeagueArchived stays green with assertAllowed allowing)
@Test void createScheduledGame_archived_nonAdmin_throwsInsufficientRole_notArchived() { }
// LeagueControllerGraphQlTest
@Test void createLeague_archivedOrg_returnsOrganizationArchivedError() { /* organizationId echoed, "Organization 5 is archived" */ }
// ArchivedWriteFreezeIntegrationTest
@Test void createLeague_underArchivedOrganization_returnsOrganizationArchivedError_noLeagueRow() { }
@Test void createLeague_underArchivedOrganization_nonAdmin_returnsInsufficientOrganizationRoleError() { /* guard */ }
@Test void createScheduledGame_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
  // two UNLISTED leagues, one archived; the stranger's createScheduledGame __typename is equal for both
}
```

- [ ] **Step 2: Verify RED.** `./gradlew test --tests "com.wilton.playground.league.competition.service.impl.LeagueServiceImplTest" --tests "com.wilton.playground.league.competition.service.impl.LeagueScheduleServiceImplTest" --tests "com.wilton.playground.league.competition.controller.LeagueControllerGraphQlTest" --tests "com.wilton.playground.integration.ArchivedWriteFreezeIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A1/a1-t2-red.log`. Expected: the archived-org create tests fail (league created); `createScheduledGame_archived_nonAdmin_…` fails with `LeagueArchivedException`; the parity test fails (`LeagueArchivedError` vs `InsufficientLeagueRoleError`); guards pass.
- [ ] **Step 3: Implement** the Files list.
- [ ] **Step 4: Verify GREEN.** Step 2 command plus `--tests "com.wilton.playground.league.competition.controller.LeagueScheduleControllerGraphQlTest" --tests "com.wilton.playground.integration.LeagueIntegrationTest" --tests "com.wilton.playground.integration.LeagueCompetitionIntegrationTest"`; then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): createLeague refuses an archived organization; createScheduledGame authorizes before the archived check`.

### Task 3: Pin D4 through the real services, in both directions

**Seat:** `database-reviewer` (`DB-R`). Load `jpa-patterns` and `postgres-patterns`.

**Files:** Test: `T:integration/ArchiveUpdateRaceIntegrationTest.java` (create). No main code.

**Interfaces:** Consumes `LeagueService`, `GroupService`, `OrganizationService` (the real `archiveX`/`updateX`), `LeagueRepository`, `GroupRepository`, `OrganizationRepository` (priming `findById`), `PlatformTransactionManager`, `JdbcTemplate`, F13's `principal(id, sub)` (a fresh one per call, so role memos are not shared) and fixtures.

**Construction (DB-I1).** The outer transaction primes its persistence context with `findById` (the update's read: ACTIVE at v0). The inner REQUIRES_NEW (own EntityManager and connection) commits the competing write. When it runs, the outer has no pending writes, so nothing blocks. The outer then calls the real service, which joins it and gets the primed, now-stale instance. Agnostic to DB-M1: with `saveAndFlush` the service call itself would throw `StaleWriteException`.

- [ ] **Step 1: Write the tests**

```java
@Test void staleUpdate_afterArchiveCommits_league_failsAndArchiveStands() {
  long v0 = jdbc.queryForObject("select version from league where id = ?", Long.class, leagueId);
  assertThatThrownBy(() -> updateTx.executeWithoutResult(s -> {
      League primed = leagueRepository.findById(leagueId).orElseThrow();                // ACTIVE @v0
      archiveTx.executeWithoutResult(i -> leagueService.archiveLeague(leagueId, principal(adminId, sub)));
      League u = leagueService.updateLeague(
              new UpdateLeagueRequest(leagueId, "Late rename", null, null, null, null), principal(adminId, sub));
      assertThat(u).isSameAs(primed);                                                   // ran on the stale instance
      assertThat(u.getStatus()).isEqualTo(LeagueStatus.ACTIVE);                         // the check saw ACTIVE
  })).isInstanceOf(OptimisticLockingFailureException.class);                            // commit-time flush
  // jdbc: status 'ARCHIVED', original name, version v0 + 1
}
// group: UpdateGroupRequest(groupId, "Late rename", null, null, null), archiveGroup; casual_group
// organization: UpdateOrganizationRequest(orgId, "Late rename", null, null), archiveOrganization; archived_at not null

@Test void staleArchive_afterUpdateCommits_league_failsAndUpdateStands() {
  // outer primes findById; inner REQUIRES_NEW runs the real updateLeague (rename, commits v0 + 1);
  // outer runs the real archiveLeague → isSameAs(primed), status ARCHIVED in memory;
  // outer commit throws OptimisticLockingFailureException; jdbc: status 'ACTIVE', new name, version v0 + 1
}
// group mirror: the fixture creates one ACTIVE series (createGameSeries); after the failed archive it is still ACTIVE
// organization mirror: archived_at IS NULL, new name, version v0 + 1
```

- [ ] **Step 2: Precheck and run.** `grep -c "@Version" src/main/java/com/wilton/playground/league/competition/domain/League.java src/main/java/com/wilton/playground/league/casual/domain/Group.java src/main/java/com/wilton/playground/league/competition/domain/Organization.java` → 1 each. Then `./gradlew test --tests "com.wilton.playground.integration.ArchiveUpdateRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A1/a1-t3.log`. Expected: all six PASS; they are *guards* for D4 (the `staleUpdate_*` ones need Task 1 only to run the check inside the window).
  - **Stop gate:** a test sees no exception, or the DB shows a reverted state (`ACTIVE`/null `archived_at` after `staleUpdate_*`, the old name after `staleArchive_*`), or the version is not `v0 + 1`: D4 is wrong. Commit nothing; report BLOCKED with the log. A `PessimisticLockingFailureException` after ~10 s means the test was built wrong (the outer flushed before the inner write), not that D4 is wrong.
- [ ] **Step 3: Run the full `./gradlew test`.** Expected: PASS.
- [ ] **Step 4: Commit** `test(leagues): pin that archive and update races never revert either write`.

### Task 4: Archived organizations resolve by id and slug (D5, PO-A1-1 default A)

**Seat:** `design` (disclosure, `League.organization` nullability).

**Files:**
- `OrganizationServiceImpl.java:221-232` (drop both filters); `OrganizationService.java:57` Javadoc: `Resolve an Organization by its numeric id or slug, archived ones included. Returns empty for an unknown id or slug.`
- `G:league/organization.graphqls:232-236` (D5 query doc).
- `T:integration/LogoIntegrationTest.java:602` comment → `/** Read through league(idOrSlug); an archived league keeps its logo. */`, plus the logo test below.
- Test: `OrganizationServiceImplTest`, `T:integration/ArchivedOrganizationLookupIntegrationTest.java` (create).

**Interfaces:** `Optional<Organization> resolveByIdOrSlug(String)` keeps its signature; `searchOrganizations` and `findMyOrganizations` untouched.

- [ ] **Step 1: Write the failing tests**

```java
// OrganizationServiceImplTest: new @Nested class ResolveByIdOrSlug
@Test void archived_byId_isReturned() { }
@Test void archived_bySlug_isReturned() { }
@Test void unknown_isEmpty() { /* guard */ }

// ArchivedOrganizationLookupIntegrationTest
@Test void archivedOrganization_resolvesByIdAndSlug_withArchivedAt() { /* anonymous and a signed-in stranger */ }
@Test void leagueUnderArchivedOrganization_resolvesItsOrganization() {
  // league(idOrSlug) { id organization { id archivedAt } } → org id, archivedAt not null, no errors
}
@Test void myLeagues_withALeagueUnderAnArchivedOrganization_returnsTheConnection() {
  // myLeagues { edges { node { id organization { id archivedAt } } } } → data.myLeagues non-null, no errors
}
@Test void leagueOfArchivedOrganization_staysUpdatable_andReturnsItsOrganization() {
  // updateLeague selecting league { name organization { id archivedAt } } → UpdateLeagueResponse, no errors (DS-M8 of U4)
}
// LogoIntegrationTest
@Test void archivedOrganization_keepsShowingItsLogo() { /* organization(idOrSlug) { logo { id } } → the resource id */ }
```

- [ ] **Step 2: Verify RED.** `./gradlew test --tests "com.wilton.playground.league.competition.service.impl.OrganizationServiceImplTest" --tests "com.wilton.playground.integration.ArchivedOrganizationLookupIntegrationTest" --tests "com.wilton.playground.integration.LogoIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A1/a1-t4-red.log`. Expected: `archived_*` unit tests empty; `organization(…)` null; the league, `myLeagues` and `updateLeague` tests get a null parent (`league`, `data.myLeagues`, or `data.updateLeague`) with a non-null-field error naming `organization` (record what is observed; the update commits regardless); `unknown_isEmpty` and existing logo tests pass.
- [ ] **Step 3: Implement** the Files list.
- [ ] **Step 4: Verify GREEN.** Step 2 command plus `--tests "com.wilton.playground.league.competition.controller.OrganizationControllerGraphQlTest" --tests "com.wilton.playground.integration.LeagueReadAccessIntegrationTest" --tests "com.wilton.playground.integration.CalendarFeedIntegrationTest"`; then the full suite.
- [ ] **Step 5: Commit** `fix(leagues): archived organizations resolve by id and slug, as the schema says`.

### Task 5: A1 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-A1/a1-all.log` → all pass, incl. `ModularityTests` and `SchemaConventionsTest`; record total and passed.
- [ ] **Step 4: Scope checks.** Each must hold:
  - `git diff main --name-only -- src/main | grep -vE '^src/main/(java/com/wilton/playground/league/|resources/graphql/)'` is empty (DS-M5).
  - `git diff main --stat -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/league/package-info.java build.gradle.kts` is empty.
  - `git diff main --name-only -- src/main` lists exactly the File map's main files (14 modified, 1 created).
  - `git diff main -- src/main | grep -nE "^\+.*(@Lock|FOR UPDATE|isolation\s*=|@Modifying|createNativeQuery|createQuery\(\"update|jdbcTemplate\.update|@OptimisticLock)"` → no hits (D4, DB-M3).
  - `git diff main -- src/main | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → no hits.
  - `grep -n "getArchivedAt() == null" src/main/java/com/wilton/playground/league/competition/service/impl/OrganizationServiceImpl.java` → only `findMyOrganizations`.
  - `grep -rn "new OrganizationArchivedError\|new GroupArchivedError\|new LeagueArchivedError" src/main` → 8 hits: `LeagueController` 2 (update, create), `GroupController` 1, `OrganizationController` 1, `LeagueScheduleController:200`, `GameSeriesController` 3.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Phase 5 diff review.** Each `update*`: load → (read) → `UPDATE` → archived → version → validate → write; `createLeague`: CREATE → archived; `createScheduledGame`: `assertLeagueAllowed` → archived. Errors echo only input ids. No new lock or bulk write. Docs match D1 and D5.
- [ ] **Step 7: PR description:** the VERIFICATION REPORT; **"No DB change"**; the client-visible changes table with "no client code calls these mutations or `organization(idOrSlug)`"; D1–D5 and D8, one line each; the PO-A1-1 to PO-A1-5 defaults; **accepted residuals:** O-A1-1 (race losers, update and archive, get a top-level error), O-A1-2 (group read step), D8's create-vs-org-archive race; **flagged, not fixed:** the remaining F4 "No" rows (A2), until A2 an issuing admin can revoke invite links by hand, D6, and the redundant `organization_slug_idx` / `casual_group_slug_idx` (drop at the next V1 edit; DB-M5). No `.claudedoc` links.
- Mark ready only when the report says READY.

---

## W-A1: Client PR

**Goal:** Commit the A1 schema. No client code calls the changed mutations or `organization(idOrSlug)` (F14), so W-A1 is a schema sync with no new test (D7).

**Merge order (not lockstep):** A1 READY (Task 5) and merged → pull `../playground-backend` to `main` → W-A1.

| Backend change | Breaks the unmodified client? | Evidence | W-A1 action |
|---|---|---|---|
| Archived refusals on `update*`, `createLeague`; `createScheduledGame` order | No. Never called | F14 grep | none |
| `UpdateGroupResult` += `GroupArchivedError`; doc strings | No. Never selected; additive | same | W1 (sync) |
| `organization(idOrSlug)` / `League.organization` resolve archived orgs | No. Never queried | same | none |

### Task W1: Sync the schema

**Files:** Modify `W:schema.graphqls` (generated).

- [ ] **Step 1: Check the source.** `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` empty; `git -C ../playground-backend rev-parse HEAD` equals `origin/main` after the A1 merge.
- [ ] **Step 2: Sync.** `npm run schema:sync`.
- [ ] **Step 3: Verify the diff is only A1** (DS-M2):
  - `grep -A6 "^union UpdateGroupResult" schema.graphqls | grep -c GroupArchivedError` = 1.
  - `grep -c "The Group is archived and cannot accept the requested mutation" schema.graphqls` = 1; same for "The League is archived …".
  - `grep -c "Archived organizations resolve, with archivedAt set" schema.graphqls` = 1; `grep -c "unknown or archived orgs" schema.graphqls` = 0.
  - `git diff --stat` shows `schema.graphqls` only.
- [ ] **Step 4: Commit** `schema.graphqls`: `chore(schema): sync schema.graphqls with backend after A1` — before Step 5, since contract tests read `HEAD:schema.graphqls`.
- [ ] **Step 5: Run** `npm test 2>&1 | tee /tmp/wa1-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wa1-tsc.txt` → all pass.

### Task W2: W-A1 ready gate

- [ ] **Step 1:** `npm run lint`, `npm run build` → pass.
- [ ] **Step 2:** `npx playwright test 2>&1 | tee /tmp/wa1-pw.txt` (bare, three browsers) → all pass.
- [ ] **Step 3:** `git diff main --stat` shows only `schema.graphqls`.
- [ ] **Step 4: PR description:** schema generated from backend `main` after A1; the client-visible changes with "no client code calls them"; archived-error copy arrives with the settings forms. No `.claudedoc` links; ends with the Claude Code line.

---

## Later

- **A2: the archived freeze across the rest of the tree** (PO-A1-2; F4 "No" rows), in priority order:
  1. **Join paths:** invitations and invite links (incl. the `resolveInvite` null its SDL promises), `addLeagueMember` / `addGroupMember` / `addOrganizationAdmin`. Weigh the alternative (DS-M9): revoke SENT invitations and active links in the existing archive listener, so accept/redeem answer with today's revoked errors (no union change) and `resolveInvite` returns null — at the cost that a future unarchive could not restore them.
  2. **Declared-but-unproduced (C6):** `createSeason`, `promoteToLeagueAdmin`, `demoteFromLeagueAdmin`, `removeLeagueMember` (`LeagueArchivedError`).
  3. **League children:** seasons, teams, players, `rescheduleGame`, `forfeitGame`, `refreshTeamInstanceFromTeam`, results; group players.
  - **Product inputs for A2:** PO-A1-6, one rule for archived rows across `myLeagues`/`myGroups`/`myOrganizations` (shown with status, or hidden; then fix the docs that disagree, e.g. `league.graphqls:42-45`); should archiving revoke outstanding invitations and invite links; the four calls in PO-A1-2.
- **League Rule 0:** a read step for `createScheduledGame(s)` (strangers get `LeagueNotFoundError` on UNLISTED) and any other league mutation lacking it.
- **Group Rule 0** across every group mutation (update, archive, membership, players) (O-A1-2).
- **Stale-write surfacing** (DB-M1): `saveAndFlush` inside the existing catch in all six services, so update losers get `StaleWriteError`; decide whether archive unions gain it (O-A1-1).
- **Moderation of archived content** (PO-A1-4): an operator/system path to clear text on archived entities.
- **Perf:** `League.organization` through one `findAllByIds` (DS-M8, DB-M4).
- **U4 D3 / D6:** attribute builders, and `IcalFeedServiceImpl`'s copy, onto `LeaguePermissionContext`.
- **V1 tidy:** drop `organization_slug_idx` and `casual_group_slug_idx` (DB-M5).
- **Client:** copy for the three archived errors (and `TARGET_ARCHIVED`) with the settings forms.

## Self-review notes

- **Spec coverage:** O2 → Task 1 (D1–D3); the copy path → D7/Later (no UI, F14). O1 → D5, PO-A1-1, Task 4; client organization pages: none. Optional D3 → D6 (Later, reason given). Reviews: DS-I1 → Task 1 docs and the doc test; DS-I2/DS-I3 → Task 2 (D8, PO-A1-5); DS-I4 → PO-A1-4; DS-I5 → D5 wording and Task 4's list and update tests; DB-I1/DB-I2 → Task 3 and D4; Minors → "Rulings". The brief's seven items → F1–F2, F4, F10–F12, F7, F9/D4, F14–F15.
- **Step scan:** every code step names file, line and signature; code appears only for the SDL, copy and the race construction.
- **Interfaces:** `OrganizationArchivedException(Long)` produced in Task 1, consumed in Task 2 (Task 2 depends on Task 1; Task 3 depends on Task 1 for the check inside the window; Task 4 is independent). The three `*ArchivedError(String, Long)` records; `resolveByIdOrSlug(String)` unchanged; test-class names in the File map match Tasks 1–4.
- **Gate counts:** 14 modified + 1 created main files (4 services, 3 interfaces, 3 controllers, 4 SDL); 8 `new *ArchivedError` hits; W1 asserts union membership, not a line count.
- **Review Focus:** each of the five lines names a test in Tasks 1–4; org-admin cases pinned in Tasks 1 and 2.
- **Commit greenness:** T1 lands the union member with its producer; T2 reuses T1's exception; T3 adds tests only; T4 changes one read path; W1 commits the schema before the contract tests.
- **Proportion:** a chore plan; the inventory is a table, bodies are signatures and assertions.
