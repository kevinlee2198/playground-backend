# A1 plan — design review (backend `design` seat)

Reviewed: `.claudedoc/0107-archived-write-freeze/plan-A1.md` against backend `main` @ `585ad90c` and client `main` @ `6eaaa9a`.
Criteria: `.claude/agents/design.md`, `.claude/skills/graphql-best-practice` (SKILL + `references/schema-design.md`), 0104 `design.md` §2 C1–C12, plan-U4 O1/O2/D4.
Prefixes as in the plan (`J:`, `T:`, `G:`, `P:`, `W:`).

## Verified-facts spot check

Every row that a decision rests on was opened at the cited lines.

| Row | Result |
|---|---|
| F1 (three updates edit archived; orders) | **Holds.** `LeagueServiceImpl.java:165-196` (read → UPDATE → version → tz → set → save); `GroupServiceImpl.java:147-173` and `OrganizationServiceImpl.java:103-126` (UPDATE → version → set → save). No status read. |
| F2 (declared, unproduced members; controller catches) | **Holds.** `G:league/league.graphqls:318-324`, `G:group/group.graphqls:307-312`, `G:league/organization.graphqls:198-203`; catches at `LeagueController.java:186-200`, `GroupController.java:139-153`, `OrganizationController.java:131-144`. Producers today: `LeagueScheduleController.java:200`, `GameSeriesController.java:121,147,340` (gate grep run on main: 4 hits, as expected). |
| F3 (archive idempotent; org event has no listener) | **Holds.** `OrganizationArchivedEvent` appears only in its class, the service and the interface. |
| F5 (series exemplar is C2-ordered) | **Holds.** `GameSeriesServiceImpl.java:302-305` (`lockAsAdmin` → `requireActive` → ENDED → version), `:467-471`. |
| F6 (createScheduledGame checks archived before authz) | **Holds, and it is worse than "archived oracle"**: `LeagueScheduleServiceImpl.java:142-149` has no read step at all, so a stranger also gets an existence oracle; the archived bit is layered on top. |
| F7 (who gets what) | **Holds.** `P:league.yaml:22-57`, `P:group.yaml:20-42` (no read step in any `casual/service/impl` class: `grep requireReadable` → 0 hits), `P:organization.yaml:19-40`. |
| F9 (`@Version`, no `@DynamicUpdate`, merge-no-flush) | **Holds** (`League.java:92`, `Group.java:73`, `Organization.java:43`). The *rationale* drawn from it in D4 is partly wrong; see DS-M1. |
| F10/F11 (lookups) | **Holds.** `OrganizationServiceImpl.java:229,231` filter; `:252,255,269` listings filter; Javadoc `OrganizationService.java:57`; SDL `organization.graphqls:14-16` vs `:232-236` contradict. |
| F12 (`resolveByIdOrSlug` callers) | **Holds.** Only `OrganizationController.java:85` and `LeagueController.java:347`. No slug-availability, invite or create path uses it (create uses `existsById`, `LeagueServiceImpl.java:101`). The blast radius of the null is understated; see DS-I5. |
| F14/F15 (client) | **Holds.** `grep -rn -i "updateLeague\|updateGroup\|updateOrganization\|idOrSlug\|ArchivedError\|organization:" W:src W:__tests__ W:tests` → 0 hits; errors are selected through `errorFragment = { __typeName: "Error", message }` (`W:src/lib/graphql-fragments.ts:555`); `grep -c GroupArchivedError W:schema.graphqls` = 5 (lines 3281, 3321, 3330, 3345, 3352). |

Type resolution: `ResultUnionTypeResolverConfiguration.java:20-23` is the class-name default resolver, so `GroupArchivedError` (record `J:league/casual/controller/dto/error/GroupArchivedError.java`) resolves in `UpdateGroupResult` with no registration. `LeagueArchivedError implements CreateScheduledGameResult` (`.../dto/error/LeagueArchivedError.java:5`) does not interfere with name resolution.

## Answers to the six questions (short)

1. **Error shape.** Reusing each aggregate's `*ArchivedError` is right (D1 agreed). C1 reserves `InvalidInputError` for field-mappable argument rules; U4 used it only because the resource module has no lifecycle type. `GroupArchivedError` on `UpdateGroupResult` is additive and mirrors League/Org. All three implement `Error`, not `AuthorizationError` — correct: archived is a lifecycle answer. Id fields `ID!` are correct (only built after the caller passed update). Two doc defects (DS-I1).
2. **Order / disclosure.** Placement after UPDATE and before version/validation is right: archive bumps `@Version`, so every form opened before the archive is stale; answering `StaleWriteError` first would send the client into a refetch-and-retry that can only end at the archived answer. Per-caller before/after tables below. Leaving the group read step out is defensible (the gap is group-wide, not `updateGroup`-specific) but the plan should not add a guard that pins the deviation (DS-M7).
3. **O1.** Claim about `League.organization` is correct and the bug is larger than stated (DS-I5). No listing, slug, invitation or create path changes. Anonymous exposure equals an active org's projection. The freeze + O1 combination removes the only remaining way to change abusive text on an archived org (DS-I4).
4. **Scope.** Two items belong in A1: `createLeague` under an archived org (DS-I2) and the two-line reorder in `createScheduledGame` (DS-I3). The join paths are a real hole but need union changes and a PO answer; deferral is acceptable (DS-M9 offers a cheaper A2 design).
5. **Tasks.** Right-sized; interfaces match. Task 2 is justified only as D4's stop gate and would be worth keeping as a service-level test (DS-M6). Two gate checks are wrong as written (DS-M2, DS-M5) and the file-map count changes with DS-I1/I2/I3.
6. **Client.** "Schema sync only, not lockstep" is correct (F14 re-run). One W1 count is wrong (DS-M2).

### Before/after per caller (archived entity)

| Mutation | Stranger | Non-admin member | Admin (incl. org admin on league) |
|---|---|---|---|
| `updateLeague` UNLISTED | `LeagueNotFoundError` → same | `InsufficientLeagueRoleError` → same | `UpdateLeagueResponse` (edits!) → `LeagueArchivedError` |
| `updateLeague` PUBLIC | `InsufficientLeagueRoleError` → same | same → same | as above |
| `updateGroup` | `InsufficientGroupRoleError` → same (existence oracle, pre-existing) | `InsufficientGroupRoleError` → same | `UpdateGroupResponse` → `GroupArchivedError` |
| `updateOrganization` | `InsufficientOrganizationRoleError` → same | n/a (no non-admin org role) | `UpdateOrganizationResponse` → `OrganizationArchivedError` |

"Archived" is revealed only to a caller who passes `update`. For orgs (after O1) and PUBLIC leagues the archived state is public anyway through the read path, so the property matters only for UNLISTED leagues and groups — where it holds.

---

## Critical

None.

## Important

### DS-I1 — `GroupArchivedError`'s doc becomes false, and `LeagueArchivedError` has none
- **Plan:** D1 "SDL diff (the only union change)"; Task 1 Files (SDL list); File map "12 modified, 1 created"; Task 4 Step 4 "exactly the File map's main files".
- **Evidence:** `G:group/game-series.graphqls:264-268` — `"""The group is archived; its series accept no further writes."""`. `G:league/league.graphqls:283-286` — `LeagueArchivedError` has no description. `G:league/organization.graphqls:166-172` — `OrganizationArchivedError` is already generic ("cannot accept the requested mutation").
- **Why it matters:** A client author generating types or reading GraphiQL for `updateGroup` sees an error documented as being about *series*. The type is now the answer for the group's own settings, so the doc misdescribes it. The three sibling types also end up documented three different ways. If the implementer fixes the doc ad hoc, `game-series.graphqls` becomes a 13th modified main file and the Task 4 "exactly the File map" check fails.
- **Change:** In D1/Task 1 add: `G:group/game-series.graphqls:264` doc becomes `"""The Group is archived and cannot accept the requested mutation."""`. `G:league/league.graphqls:283` gains `"""The League is archived and cannot accept the requested mutation."""` (both match `OrganizationArchivedError`). Optionally move the `GroupArchivedError` definition next to `GroupNotFoundError` in `group.graphqls` (same module, so this is cosmetic under C12; say which you choose). Update the File map and the Task 4 count to match.

### DS-I2 — `createLeague` under an archived org belongs in A1
- **Plan:** PO-A1-2 "Later"; Later §A2 item 2; F4 row "`createLeague` under an archived org".
- **Evidence:** `LeagueServiceImpl.java:101-112` — `existsById`, then the timezone and defaults checks, then Cerbos `create`, with no `archivedAt` read. `G:league/league.graphqls:308-316` — `CreateLeagueResult` declares `OrganizationArchivedError`. `OrganizationArchivedError`'s doc (`organization.graphqls:166-168`) says it "cannot accept the requested mutation".
- **Why it matters:** This is the same C6 gap D1 uses to justify A1 (a declared member that nothing produces), and it needs nothing new: A1 creates `OrganizationArchivedException`, and the union already has the member. No product question is open: the SDL already calls the org "archived … cannot accept". O1 makes it visible too. After D5, `organization(idOrSlug: archivedOrg) { leagues }` lists ACTIVE leagues. An org admin can still create a *new* league under an archived org, and it will appear on that archived org's public page. Scenario: an org is archived because it is shutting down, and an admin in a stale tab creates "Spring 2027 League" under it. The league succeeds and shows on the archived org's page.
- **Change:** Add it to Task 1. In `createLeague`, replace `existsById` with `findById(...).orElseThrow(OrganizationNotFoundException)`. After `assertAllowed(..., CREATE)` (`:112`), add `if (org.getArchivedAt() != null) throw new OrganizationArchivedException(org.getId())`. Add `catch (OrganizationArchivedException e) → new OrganizationArchivedError(e.getMessage(), input.organizationId())` in `LeagueController.createLeague`. Tests: unit `createLeague_archivedOrg_orgAdmin_throwsOrganizationArchived_nothingSaved` and `createLeague_archivedOrg_nonAdmin_throwsAccessDenied`; integration `createLeague_underArchivedOrganization_returnsOrganizationArchivedError`. Add `OrganizationArchivedError` to `updateUnions_carryTheirAggregatesArchivedError`'s sibling assertion for `CreateLeagueResult`. Note the residual (checked, not locked): a create racing an org archive can still land, because `createLeague` writes no org row and `@Version` cannot see it. This is the same class of residual as U4 DB-M3. Accept it and say so. The ordering leaves the existing pre-authz `validateTimezone`/`GameDefaults` deviation untouched; that is out of scope.

### DS-I3 — Swap `createScheduledGame`'s archived check below authorization in A1
- **Plan:** D2 "Who learns what. Only a caller who passes UPDATE learns the entity is archived"; Later §A2 item 4; Task 4 Step 7 "flagged, not fixed: F6".
- **Evidence:** `LeagueScheduleServiceImpl.java:143-149` — `findById` → `if ARCHIVED throw LeagueArchivedException` → `assertLeagueAllowed(UPDATE)`. `createScheduledGames` calls it per row (`:208-215`).
- **Why it matters:** A1's headline property (D2) is "archived is revealed only to an updater". This PR is the one that writes that property into three mutation docs, and it would ship with a fourth league mutation that breaks it. Scenario: a stranger calls `createScheduledGame(leagueId: N, …)` for sequential N. They get `LeagueArchivedError` for archived UNLISTED leagues, `InsufficientLeagueRoleError` for active ones and `LeagueNotFoundError` for gaps. That yields a lifecycle map of every private league. The fix moves 3 lines, needs no union change (both members are already declared), and needs no PO answer: the admin's answer is unchanged, and only non-admins stop seeing `LeagueArchivedError`.
- **Change:** Add Task 1 step: move `:146-148` below `assertLeagueAllowed(...)` (`:149`). Tests: unit `createScheduledGame_archived_nonAdmin_throwsInsufficientRole_notArchived` (catches today's order), and the existing archived-admin test stays green. Remove F6 from Later and from "flagged, not fixed". The missing read step (an UNLISTED stranger gets a role error rather than not-found) stays Later under a league Rule-0 item. Add that item to Later, because it is not listed today.

### DS-I4 — The freeze plus O1 leaves no way to change abusive text on an archived entity (missing PO decision)
- **Plan:** D3 ("the freeze is on the entity"), D5 ("anyone, anonymous included, can now read an archived org"), PO table (no row).
- **Evidence:** No GraphQL caller holds `system` (U4 D4 citing `LeaguePermissionContext.buildPrincipal` `roles:[user]`); there is no unarchive and no hard delete (U4 D4). U4 kept logo *removal* allowed on archived targets specifically because "a PUBLIC archived league with an abusive logo would otherwise serve it forever" (plan-U4 D4, PO-U4-1).
- **Why it matters:** Today an admin can still fix an archived org's or league's `name`/`description`, and an archived org is hidden from id/slug. After A1, both texts are frozen forever, and an archived org's name, description and logo become publicly resolvable by id and slug. Scenario: an org is archived after its description was defaced. On `main` it is unreachable. After A1 it is publicly readable at `organization(idOrSlug: "acme")` and nobody can edit it. The logo can be removed, but the text cannot. A1 and PO-U4-1 then disagree on the same principle.
- **Change:** Add **PO-A1-4: "May an admin still clear or replace `description` (and `name`) on an archived entity, as PO-U4-1 allows logo removal?"** Recommended default: keep the full freeze for A1, because it matches the SDL's "terminal write-freeze" and costs nothing. Record moderation as needing a system/operator path (Later). Alternative: allow `description: null` only, which costs one exemption branch per service and one test each. State the default in the PR's "PO defaults taken".

### DS-I5 — The `League.organization` bug is larger than D5 says; Task 3 pins the mildest case only
- **Plan:** D5 "It also fixes a live bug … the league itself becomes null with an error"; Task 3 tests; Task 1 `leagueOfArchivedOrganization_staysUpdatable`.
- **Evidence:** `LeagueController.java:335-356` puts `null` for an unresolved org into `League.organization: Organization!` (`league.graphqls:59`). Non-null chains: `LeagueEdge.node: League!` (`:167`), `LeagueConnection.edges: [LeagueEdge!]!` (`:171`), `leagues(...)`/`myLeagues(...)`: `LeagueConnection!` (`:379-396`), `Create/Update/ArchiveLeagueResponse.league: League!` (`:238-246`), `LeaguePlayer.league: League!` (`league-player.graphqls:17`), `Season.league: League!` (`season.graphqls:30`).
- **Why it matters:**
  - (a) One league under an archived org that selects `organization` nulls the *whole* `myLeagues` or `leagues` result, so the error propagates to `data: null` and the user's entire league list disappears.
  - (b) `updateLeague` on such a league that selects `league { organization { name } }` **commits** the rename but returns `data: null` with an error. The client reports failure, and the retry with the old `expectedVersion` gets `StaleWriteError`. That flow also hits A1's own guard `leagueOfArchivedOrganization_staysUpdatable` if its selection includes `organization`: it would fail on Task 1 for a reason Task 3 fixes.
  - This strengthens PO-A1-1's default. Option B is not viable without making `League.organization` nullable, and the cost column should say so.
- **Change:**
  - D5: restate the bug as "nulls every enclosing non-null parent up to the nearest nullable field: the whole `myLeagues`/`leagues` connection, or the whole `updateLeague` response after a committed write".
  - Task 3: add `myLeagues_withALeagueUnderAnArchivedOrganization_returnsTheConnection` (`myLeagues { edges { node { id organization { id archivedAt } } } }`, with `data.myLeagues` non-null and no errors). It catches a revert of D5 on the connection path, which the single-league test does not exercise.
  - Move `leagueOfArchivedOrganization_staysUpdatable` to Task 3 and make it select `league { organization { id archivedAt } }`. It then fails on main for the right reason and passes after D5.
  - PO-A1-1 B cost: add "B also requires `League.organization` to become nullable, or the list breakage above stays".

## Minor

### DS-M1 — D4's `@DynamicUpdate` rationale is backwards, and "an update that commits first is simply ordered before the archive" is incomplete
- **Plan:** D4 "carry `@Version` and no `@DynamicUpdate`"; "Pinned by Task 2, so a future `@DynamicUpdate` …"; Task 4 Step 4 D4 grep.
- **Evidence:** Hibernate's `@DynamicUpdate` still includes `version = ?` in the `WHERE` clause and bumps the version, so optimistic locking is unchanged. It also writes only dirty columns, so a stale rename would *not* write `status` back. The guarantee rests on `@Version` (and the default `OptimisticLockType.VERSION`) alone.
- **Also:** if the archive loaded the row first and the update commits first, the *archive* fails at commit with `ObjectOptimisticLockingFailureException`, a top-level error. It is not "simply ordered after". This is the mirror case of O-A1-1.
- **Change:**
  - Reword D4: "The guarantee is `@Version` (no `@OptimisticLocking(type = NONE/DIRTY)`); `@DynamicUpdate` would not weaken it."
  - Keep or drop `@DynamicUpdate` in the gate grep, but don't cite it as the risk.
  - Add to O-A1-1: "the symmetric loser is `archiveX`, also top-level".
  - Make the Task 2 stop gate grep `@Version` presence on the three entities, rather than the absence of `@DynamicUpdate`.

### DS-M2 — W1's `GroupArchivedError` count is 7, not 6
- **Plan:** W1 Step 3 "`grep -c GroupArchivedError schema.graphqls` is 6 (F15 was 5)".
- **Evidence:** D1 adds the union line *and* the `updateGroup` docstring line "…every call returns GroupArchivedError…". `grep -c` counts lines, so 5 + 2 = 7. DS-I1's doc rewrite does not add an occurrence.
- **Change:** Expect 7. Better, assert the union membership instead: `grep -A6 "^union UpdateGroupResult" schema.graphqls | grep -c GroupArchivedError` = 1.

### DS-M3 — The mutation docstring promises a secrecy that only holds for UNLISTED leagues and groups
- **Plan:** D1 docstring "Only a caller who may update the <X> learns that".
- **Evidence:** After D5, `Organization.archivedAt` is anonymous-readable. A PUBLIC league's `status` is readable by anyone (`P:league.yaml:22-33`).
- **Change:** Replace the second line with: "Callers who may not update the <X> get the same error they would get for an active <X>." This states response behaviour without claiming secrecy.

### DS-M4 — Echo `input.groupId()` in the `updateGroup` catch
- **Plan:** Task 1 controllers, `GroupController … e.getGroupId()`.
- **Evidence:** The siblings echo the input (`input.leagueId()`, `input.organizationId()`), and every other `updateGroup` catch uses `input.groupId()` (`GroupController.java:144-152`). `e.getGroupId()` exists for the series paths, where the group id is derived (`GameSeriesController.java:121`).
- **Change:** Use `input.groupId()`. That makes Task 4's "errors echo only caller-supplied ids" check syntactic. Drop `GroupArchivedException.getGroupId()` from "Consumes".

### DS-M5 — The module-scope check omits three modules
- **Plan:** Task 4 Step 4, first bullet (`{resource,core,notification,configuration}`).
- **Evidence:** `ls J:` shows `common`, `configuration`, `core`, `league`, `notification`, `resource`, `statistic`, `user`. Ran on main: the command exits 0 with empty output, as expected, but it would also pass with edits in `common`, `statistic` or `user`.
- **Change:** Use `git diff main --name-only -- src/main | grep -vE '^src/main/(java/com/wilton/playground/league/|resources/graphql/)'` and expect it to be empty. The `package-info.java`, `cerbos` and `db` bullets stay. Also widen the log grep to `log\.(trace|debug|info|warn|error)`.

### DS-M6 — Make Task 2 drive the service, so it catches a production change and not only a Hibernate regression
- **Plan:** Task 2 "The race runs at repository level on purpose … a service-level interleaving cannot be forced without a hook."
- **Evidence:** It can be forced without a hook. In the outer `TransactionTemplate`, call `leagueRepository.findById(id)` to place ACTIVE@n in the persistence context. In `REQUIRES_NEW`, call `leagueService.archiveLeague(id, admin)`, which commits. Then call `leagueService.updateLeague(req, admin)`. It joins the outer transaction, and `requireById` returns the cached stale entity, so it passes the archived check, saves, and fails at commit. The same works for group and org.
- **Why:** The repository-level test cannot catch the realistic regression: an `update*` rewritten as a `@Modifying` JPQL `UPDATE … SET name = :n WHERE id = :id`. That bypasses `@Version` and would rename an archived row. The service-level test catches it.
- **Change:**
  - Rewrite the three tests at service level, with the same names and stop gate.
  - Assert `isInstanceOf(OptimisticLockingFailureException.class)`, the supertype, since the exception is translated at `JpaTransactionManager.doCommit`.
  - Keep "guard, passes on main".

### DS-M7 — Don't pin the group Rule-0 deviation; assert parity instead, and widen the Later item
- **Plan:** Task 1 `archivedGroup_stranger_returnsInsufficientGroupRoleError` (guard); O-A1-2; Later "Group Rule 0: a read step for `updateGroup` and `archiveGroup`".
- **Evidence:** No class under `J:league/casual/service/impl/` calls `requireReadable`. Membership and player writes skip the read step too (`GroupMembershipServiceImpl`, `GroupPlayerServiceImpl`). Only the series writes collapse to not-found, through `SeriesAccess`.
- **Change:**
  - Make the guard assert that an archived group and an active group give the stranger the *same* `__typename`. That is the no-oracle property. The group Rule-0 chore then does not have to flip an A1 test.
  - The Later item becomes "Group Rule 0 across every group mutation (update, archive, membership, players)".
  - Leaving it out of A1 is defensible: fixing only `updateGroup` would make the group surface internally inconsistent.

### DS-M8 — `League.organization` batch is N lookups; after D5 it equals `findAllByIds`
- **Plan:** D5 / Task 3.
- **Evidence:** `LeagueController.java:346-351` calls `resolveByIdOrSlug(orgId.toString())` once per distinct org. After D5, that is exactly `findAllByIds(orgIds)` (`OrganizationServiceImpl.java:236-238`), which `CalendarFeedController.java:134` already uses.
- **Change:** Optional in Task 3, otherwise Later. Use `organizationService.findAllByIds(orgIds)`: one query, no string round-trip. Behaviour is identical after D5.

### DS-M9 — A2 design note: revoke invitations and links on archive, rather than guarding every join mutation
- **Plan:** Later §A2 item 1.
- **Evidence:** `LeagueArchivedEvent`/`GroupArchivedEvent` already have a listener for the chat room (`LeagueChatRoomSyncListener.java:99-117`). `AcceptInvitationResult`/`RedeemInviteLinkResult` have no owner-archived member (`invitation.graphqls:522-558`). `resolveInvite`'s SDL already promises null for an archived owner (`:571`).
- **Change:** Add to A2 as an alternative to weigh: on archive, revoke SENT invitations and active links. Existing `InvitationAlreadyResponded`/`InviteLinkRevoked` answers then cover accept and redeem with no union change, and `resolveInvite` returns null for free. The trade-off is that unarchive (if ever added) could not restore them. Deferring the join hole out of A1 is acceptable. It needs union or PO work, and the issuing admin can revoke links by hand meanwhile. The PR should state that plainly.

### DS-M10 — The `my*` listings disagree about archived rows; Later names only `myLeagues`
- **Plan:** Later "`myLeagues` …".
- **Evidence:** `myLeagues` (`LeagueServiceImpl.java:373-392`) and `myGroups` (`GroupServiceImpl.java:230-247`) include archived rows. `myOrganizations` (`OrganizationServiceImpl.java:261-273`) excludes them. After D5, an org admin can deep-link to their archived org but cannot list it.
- **Change:** Widen the Later item to "`my*` listings: one rule for archived rows across leagues, groups and organizations (and fix whichever docs disagree)". Add it as a PO question (below).

## Task-by-task notes (no further findings)

- **Task 1 tests pin the behaviour.**
  - `archived_admin_…_afterReadAndUpdate` (InOrder) catches an archived check moved above `assertAllowed`, because `assertAllowed` is then never called.
  - `archived_nonAdmin_throwsAccessDenied_notArchived` catches the same change from the other side.
  - `archived_withStaleVersionAndBadTimezone` catches the check moved below the version check.
  - `archived_emptyPatch` catches an "only when a field is present" guard.
  - The controller tests catch a missing catch.
  - `updateUnions_carry…` catches the union member being dropped.
  - Integration `_nameUnchanged` catches a check placed after `save`.
- **Task 3 tests.** `archived_byId_isReturned`/`archived_bySlug_isReturned` catch either filter being kept. A numeric idOrSlug for an archived id returns that org without falling through to the slug, the same precedence as today.
- **Interfaces** between tasks are consistent. Task 3 does not depend on Task 1. `OrganizationArchivedException` is only produced in Task 1 (plus DS-I2's use).
- **Ready-gate greps run read-only on main.**
  - `getArchivedAt() == null` → 3 hits (`:229, :231, :269`); after Task 3 → 1 (`:269`), as the plan expects.
  - `new *ArchivedError` → 4 hits; after Task 1 → 7 (8 with DS-I2: `LeagueController.createLeague` adds an `OrganizationArchivedError`, so make the expectation "two in `LeagueController`").
  - The scope `--stat` → empty.
- **Modulith.** Every change is in `league`; `league/exception` is the existing home for the archived exceptions. No new edges.
- **Client half (W-A1).** Correct as a schema sync after merge (C10). The client selects none of these fields; additive members are absorbed by `errorFragment` on `Error`. Fix DS-M2's count.

## Verdict

**Approve with changes.** No Critical issues. D1–D5 are sound and the verified facts hold. Before implementation, fold in DS-I1 (error docs), DS-I2 (`createLeague` freeze), DS-I3 (`createScheduledGame` order) and DS-I5 (test paths and D5 wording), and add PO-A1-4 (DS-I4). Then update the File map and the Task 4 counts. The Minor items can be applied in the same pass.

## Product decisions missing from the PO table

- **PO-A1-4 (DS-I4):** May admins still clear or replace `description`/`name` on an archived entity, as PO-U4-1 allows logo removal? Or is moderation of archived content an operator-only path?
- **PO-A1-5 (DS-I2):** Confirm that an archived organization refuses new leagues (`createLeague` → `OrganizationArchivedError`), as its union and error doc already state.
- **PO-A1-6 (DS-M10):** One rule for archived rows in `myLeagues`/`myGroups`/`myOrganizations`: shown with their status, or hidden?
- **PO-A2 input (DS-M9):** Should archiving revoke outstanding invitations and invite links, rather than having each join mutation refuse?
