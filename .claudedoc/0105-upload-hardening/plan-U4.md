# 0105 Backend U4 + Client W-U4: Logos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** League, group and organization logos become uploads. An admin sets, replaces or removes a logo through the upload API, and `League/Group/Organization.logo` and `Owner.logo` resolve the owner's one current logo. The unvalidated `logoResourceId` pointer (review S10) is removed everywhere. W-U4 syncs the schema.

**Architecture:**
- One `LogoUploadGuard` in the league module answers the three logo purposes through the existing `UploadTargetGuard` SPI. Its C2 order is load → read → `*:update` → not archived. With it in place, every purpose has a guard and the `isLogo` startup exemption goes.
- The generic paths now serve every `confirmedGenerically()` purpose (profile picture and logos).
  - `confirmUpload` re-runs the purpose's guard after the uploader check and before any S3 I/O.
  - `deleteResource` authorizes through the same guard (any `*:update` holder may remove a logo, even an archived owner's: PO-U4-1), takes the owner's slot lock before deleting, and accepts confirmed rows only.
  - A target refusal at request or confirm travels as `UploadTargetUnavailableException` → `InvalidInputError` with a null field.
- U3 already built replace-on-confirm, the partial unique index and `getCurrentByOwners`, so the write side needs no new storage logic. The read side is three `@BatchMapping`s in one league-module `LogoController`.

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Flyway (V1 edited in place), Cerbos 0.50, AWS SDK v2 (S3 mocked in integration tests), JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec:** `.claudedoc/0105-upload-hardening/design-review.md` is authoritative: §5 row U4, §3.4, §4.3, §4.8. Further sources, in authority order:
- `plan-U3.md` "Later PRs" (U4 bullets) and its D7 residual
- `plan-U2.md` D6 and the follow-ups (the `confirmUpload` hard-code; the advice NPE on a null field)
- `research.md` §4 and the SDL sketch at `:268-283`

The 0104 design is amended first: the N7 table row, N7, C5, C8, the `Owner` SDL, the gql-12 traceability row and the §4 B7 row all carry an "Amended in U4 (0105 upload hardening, 2026-11-09)" block. `plan-backend-B7-B8.md` carries a header note and per-line markers, and its Task 3 is marked superseded. The plan reviews `u4-plan-design-review.md` (DS-*) and `u4-plan-db-review.md` (DB-*) are applied throughout; "Rulings" lists what was not taken. Line numbers are backend `main` @ `b82af4d8` (U3 merged) and client `main` @ `dab6859`. Locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `P:` = `cerbos/policies/`, `W:` = client repo root `/home/kevinlee/workspace/playground/playground-web-client/`.

**Skill citations:** `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD`/`RES` = its `references/schema-design.md`/`resolvers.md`; `PG` = `postgres-patterns`; `JPA` = `jpa-patterns`; `CERBOS` = `cerbos-patterns`; `SEC-B` = `springboot-security`; `VER` = `springboot-verification`; `TDD` = `springboot-test-driven-development`. `DB-R` = `.claude/agents/database-reviewer.md`. `C1`–`C12`, `N7` = `.claudedoc/0104-api-client-alignment/design.md` §2 / §3.

## Global Constraints

- **Branches:**
  - Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-u4`, branch `0105-upload-hardening/u4-logos`, from `main` @ `b82af4d8`.
  - Client: `0105-upload-hardening/w-u4-logos`, from client `main` @ `dab6859`.
- **Implementer rules:** `.superpowers/sdd/plan-U4/implementer-rules-u4.md` is binding for every backend task. It covers Edit/Write only, a full `./gradlew test` before each commit, logs under `.superpowers/sdd/plan-U4/`, RED before GREEN, and never staging `.claudedoc/`.
- **Binding product decisions (do not reopen):**
  - Logos accept JPEG, PNG and WebP only, up to 2 MiB. No GIF, no SVG (`UploadPurpose`, unchanged).
  - PO-4: anyone with `league:update` may change a league logo, org admins included.
  - PO-U3-5: animated WebP and APNG are accepted, logos included.
  - PO-U3-4, applied to logos: replacing a logo deletes the previous one at confirm, with no history, and of two concurrent changes the later commit wins (DS focus 5: inherited, not a new question).
  - Setting and replacing the logo of an archived league, group or organization is refused with `TARGET_ARCHIVED`. This is spec (review §4.3, §5 "an archived league is refused"; the SDL's "terminal write-freeze"), not a PO call (D4).
  - EXIF stripping is a later PR.
- **Not lockstep.** U4 changes nothing the client sends or selects (W-U4 table). U4 merges first, then W-U4 syncs the schema, as C10 requires.
- **V1 is edited in place once,** in Task 1 (the three `logo_resource_id` columns). The PR says the dev DB must be dropped and recreated, and that this applies to every worktree pointed at the shared `localhost:5432/playground` (Flyway checksum; DB Q2).
- **No Cerbos edit.** Verified: `league:update`, `group:update` and `organization:update` exist with the right roles (Verified facts). `git diff main -- cerbos/policies` stays empty.
- **Module edges.** Only `J:league/package-info.java` changes: it gains `"resource :: domain"`, `"resource :: service"` and `"resource :: dto"`. `resource`, `core` and `notification` edges stay as they are. `ModularityTests` proves it.
- **Transactions and isolation.** READ COMMITTED everywhere, as U3 D7 requires. The guards run inside the caller's transaction and have no `@Transactional` of their own.
  - Lock order stays pending row → owner slot → current rows.
  - `deleteResource` takes owner slot → current row only, and never a pending row (D8).
  - No path takes a pending row's lock after the slot. `lockOwnerSlot`'s Javadoc says so (Task 3, DB-M5).
- **Scope fence (later, do not start):**
  - the logo UI, and any client selection of `logo`
  - EXIF stripping
  - removing the now-unconsulted `delete` rule from `P:resource_metadata.yaml` (O3)
  - making `updateLeague` / `updateGroup` / `updateOrganization` honour the archived write-freeze (O2)
  - the `GraphQLExceptionAdvice` null-field NPE (O4)
  - B7's never-built `findPermanentByIds`
  - hard-delete cleanup of an owner's logo (entities only archive today)
  - batching `ImageResource.downloadUrl`, and neutral display names for single-purpose files (Later)
- **Logging.**
  - Guard denials log once at WARN at the point of decision, in the existing shape: `authz_denied principalId={} kind={} id={} action={} outcome={}` (C2). `kind` is `league`, `group`, `organization` or (the profile-picture guard, D7) `user`; `outcome` is `NOT_FOUND` or `DENIED`.
  - An archived target is a lifecycle answer, not a denial, and is not logged.
  - Never log keys, URLs, filenames or header values.
- **Test conventions** (as `plan-U3.md`):
  - Unit tests use `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested` and AssertJ.
  - Controller tests extend `T:common/graphql/AbstractGraphQlTest`.
  - Integration tests extend `T:integration/AbstractIntegrationTest`, with real Cerbos and PostGIS, and S3 as `@MockitoBean`s through `UploadTestFixtures`.
  - Authorization is tested through real Cerbos. Mockito guard tests pin order and mapping only.
  - Every new test fails first. One that already passes on `main` is labelled a *guard* in its Step 2.
- **Backend `CLAUDE.md` rules:**
  - `@Autowired` constructors; no wildcard imports or inline FQNs.
  - `HashMap` + loop where map values may be null.
  - Derived queries over `@Query`. U4 adds no query.
  - V1 edited in place.
- **Git:** stage explicit paths and never `.claudedoc/`. No `git stash`. One commit per task, subject style `feat(resource): …` / `feat(leagues): …`.
  - Commit with `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - PR bodies end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)` and never link `.claudedoc` files.
- **Client `CLAUDE.md` rules:** capture test output to a file and read it. Run the bare three-browser Playwright suite once before marking ready.

## Decisions

**D1: `logoResourceId` is removed outright, first, and not deprecated** (review §3.4 "strongly agree"; N7 amendment). Task 1 removes it from:
- the SDL: three output fields and six input fields
- V1: three columns, with no FK and no index to drop
- the three entities, the three output DTOs, the six input DTOs and the six service request records
- the six input converters and the three output converters
- the three service writes

Why first: Task 5 then adds `logo` to types that hold no pointer, so no intermediate commit has both. Why no deprecation: no client selects or sends it (W-U4 table), and gql-16 (0104 B8 amendment) says an unselected field is deleted, not deprecated. Cost if wrong: none at runtime. A future client that wanted an id would read `logo { id }`.

**D2: Set and replace go through the upload API, and removal is `deleteResource(logo.id)`. No `removeLeagueLogo` ×3** (review §3.4, §3.2 "Removal through a guarded `deleteResource`"). This answers research §6.7's open question.
- One remove path serves every single-file purpose, and the guard is already the authorization point.
- Three per-entity mutations would add three result unions with the same semantics.
- Cost if wrong: three thin mutations later that call the same service path, with no data change.

**D3: One `LogoUploadGuard` answers all three logo purposes**, at `J:league/shared/service/impl/LogoUploadGuard.java`. Its order:
1. Load with the repository `findById`. Missing → `NotFound`.
2. Cerbos `READ`. Denied → `NotFound`.
3. Cerbos `UPDATE`. Denied → `Denied`.
4. Archived → `Unavailable("TARGET_ARCHIVED")`.

Steps 2 and 3 are one Cerbos call: `LeaguePermissionContext.isAllowedMany(principal, List.of(new PermissionActionsOnResource(resource, READ, UPDATE)))` returns both verdicts, and the guard still decides and logs in C2 order (DS-M10; this closes the former O5). No Cerbos edit is needed (Verified facts).
- The SPI allows one guard per purpose set. A single class keeps the three nearly identical checks in one file and one unit test, and the review dropped per-action variants (§4.3).
- It injects `LeagueRepository`, `GroupRepository`, `OrganizationRepository` and `LeaguePermissionContext`. None depends on `ResourceService`, as `UploadTargetGuard`'s Javadoc requires.
- Resources:
  - League uses `permissionContext.leagueResource(league)`, which carries `leagueId`, `organizationId` and `leagueVisibility`.
  - Group and organization use private builders with the same attributes as `GroupServiceImpl.attrsFor` (`:313-317`) and `OrganizationServiceImpl.ownerAttrs` (`:320-326`): `groupId`, or `organizationId`.
  - Those service helpers are private and are not refactored in U4.
- Cost if wrong: a fourth copy of the group and organization attribute set. A later chore can move all of them onto `LeaguePermissionContext`.

**D4: An archived target refuses set and replace (spec), and allows removal (PO-U4-1 default)** (review §4.3 "logos: read → `*:update` → not archived", §5 "an archived league is refused"; DS-I1).
- The states: `League.status == ARCHIVED`, `Group.status == GroupStatus.ARCHIVED`, `Organization.archivedAt != null`.
- **Set and replace are frozen by spec.** `requestUpload` and `confirmUpload` answer `TARGET_ARCHIVED`. The SDL already calls `ARCHIVED` a "terminal write-freeze" (`G:league/league.graphqls:42`, `G:group/group.graphqls:35`). No unarchive exists, so the logo an entity had when archived keeps resolving.
- **Removal is allowed** (PO-U4-1, recommended default). Nothing else can take a logo off an archived entity: no GraphQL caller holds the `system` role (`LeaguePermissionContext.buildPrincipal` hard-codes `roles: [user]`, `:80-84`), and no hard delete exists. A PUBLIC archived league with an abusive logo would otherwise serve it forever. `deleteResource` treats `Unavailable` as allowed (D7), which costs one switch arm and one test, and no SPI change: a guard answers `Unavailable` only after load, read and `*:update` have passed.
- The archived answer comes after the update check, so only an admin learns the target is archived. A non-admin gets `UploadNotPermittedError` (C2 order).
- **Checked, not locked** (DB-M3, accepted residual). The guard reads the target with a plain MVCC read, so a confirm or delete already past its guard when the archive commits still completes. The window is that request's S3 verify (about 6 s at worst). Taking `FOR SHARE` on the target would add a lock to the order and make every confirm wait on any `updateLeague`, which itself ignores the freeze (O2).
- **The leagues of an archived organization stay writable** (DS-M8). `archiveOrganization` publishes `OrganizationArchivedEvent`, which has no listener (`OrganizationServiceImpl.java:134-147`), so its leagues stay ACTIVE and their logos changeable, while the org's own logo is frozen. That matches how leagues behave today; it is not a U4 gap.
- **Organizations follow Cerbos `read`, which is unconditional** (`P:organization.yaml:19-25`), so an archived org answers `TARGET_ARCHIVED`, not not-found. Contrast `OrganizationService.resolveByIdOrSlug`, which hides archived orgs (`OrganizationServiceImpl.java:225-236`). The SDL says archived orgs "remain resolvable by id/slug" (`G:league/organization.graphqls:14-16`), so the guard follows the SDL and the policy (O1).
- Cost if wrong: one `if` per entity in the guard.

**D5: A target refusal at request or confirm is `UploadTargetUnavailableException(code)`, mapped by the controller to `InvalidInputError(message, field: null, code)`** (U2 D10; plan-U2 follow-up).
- **This reverses one sentence of review §3.2** (DS-M3a). Its `WRONG_UPLOAD_CONTEXT` row says "keep `InvalidInputError` out of `ConfirmUploadResult`". That sentence was about a wrong context, which U4 still answers with `ResourceNotFoundError`. A target lifecycle state is different: the resource module has no domain lifecycle type to return, and §3.2 itself prefers `InvalidInputError` with `field: null` for lifecycle. So `ConfirmUploadResult` gains `InvalidInputError` for `TARGET_ARCHIVED`.
- `GraphQLExceptionAdvice.handleInvalidInputException` builds `Map.of("field", ex.getField(), …)` (`:111`), which NPEs on a null field. A null-field `InvalidInputException` that escapes a controller therefore becomes an INTERNAL_ERROR, not a BAD_REQUEST.
- U2 kept that safe on `requestUpload` only because the controller catches `InvalidInputException` (`ResourceController.java:75-76`). U4 adds two more paths that could throw it.
- So the service never throws a null-field `InvalidInputException`. The decision mapper (D6) throws `UploadTargetUnavailableException`, and `requestUpload` and `confirmUpload` catch it. `deleteResource` never throws it under the PO-U4-1 default (D7). `requestUpload`'s `TARGET_NOT_ACCEPTING_MEDIA` and `TARGET_READ_ONLY` move to it as well (`ResourceServiceImpl.java:99-100`). Their wire shape is unchanged.
- `InvalidInputError.messageFor` gains `TARGET_ARCHIVED` (PO-U4-3).
- Cost if wrong: none on the wire. Two unit tests migrate.

**D6: `confirmUpload` serves every `confirmedGenerically()` purpose and re-runs the purpose's guard after the uploader check, before S3** (plan-U2 follow-up: the hard-code at `ResourceServiceImpl.java:139-140`; review §3.2 "the guard's re-check at confirm"; §4.3 "integrity comes from the confirm-time re-check").

Order:
1. Lock the pending row.
2. Check the context: `confirmedGenerically()`, otherwise `ResourceNotFoundException`, as today for game and chat rows.
3. Check the uploader: Cerbos `CONFIRM`, otherwise `ResourceNotFoundException`.
4. `authorizeTarget(purpose, pending.ownerEntityId, …)`:
   - `NotFound` → `UploadTargetNotFoundException(ownerEntityId)`
   - `Denied` → `UploadNotPermittedException`
   - `Unavailable` → `UploadTargetUnavailableException`
5. Verify and promote (U3).

What each part answers:
- **An admin who lost the role,** or a member who left the group, between request and confirm gets a typed error. The row stays REQUESTED, nothing touches S3 (C2: authorize before I/O), and the current logo is untouched. The nightly cleanup takes the orphaned pending row and object.
- **Why after the uploader check:** a stranger holding someone's resource id learns nothing about the target's state.
- **The target id at confirm** is the row's `owner_entity_id`, which the uploader supplied at `requestUpload`. Echoing it keeps C2's "caller-supplied only" rule.
- **Profile pictures:** `UserProfilePictureUploadGuard` always allows the uploader, because a profile row's owner is its uploader, so their behaviour is unchanged. The old `expectedOwnerEntityId = principal.id()` check is subsumed.
- **Game and chat confirms** keep U2 D7's inline checks. Only the generic path consults the guard.
- **Implementation:** the public `lockPendingUpload` signature is unchanged, because core and notification call it. Both it and `confirmUpload` delegate to a private `lockPending(Long, Predicate<ResourceMetadata> inContext, PlaygroundPrincipal)`.
- **Residual:** the guard's one Cerbos call runs while the pending row is locked. It takes milliseconds, and only the uploader's own double-submit waits on that lock (U3 D6).
- **Residual (TOCTOU, DS focus 2):** a demotion that commits during the S3 verify, after the guard ran, is not seen. The role memo is per request (`AuthenticationGraphQlInterceptor.java:61`), so the next request sees it.

**D7: `deleteResource` authorizes through the purpose's guard for every generic purpose, and Cerbos `resource_metadata:delete` is no longer consulted** (U2 D6; review §3.4; research §4 "any current admin can remove a logo uploaded by another admin").
- Mapping (`deleteResource` switches on the decision itself; it does not use `authorizeTarget`):
  - `NotFound` → `ResourceNotFoundException`. The caller named a resource, not a target, so an unreadable owner looks like an unknown id (C2 step 2). No `UploadTargetNotFoundError` on `DeleteResourceResult`.
  - `Denied` → `UploadNotPermittedException` → `UploadNotPermittedError` (C2 step 3).
  - `Allowed` and `Unavailable` → proceed. `Unavailable` is allowed under the PO-U4-1 default. Among generically confirmed purposes only the logo guard answers it, and only for an archived owner, after `*:update` has passed. If the PO answers "No", this arm throws `UploadTargetUnavailableException` instead and `DeleteResourceResult` gains `InvalidInputError`.
- **Profile pictures (DS-I2).** A PERMANENT profile picture is readable by anyone (`P:resource_metadata.yaml` `read`; `User.profilePicture { id }`), so a stranger's delete is a readable target with a refused action: C2 step 3, `UploadNotPermittedError`.
  - `UserProfilePictureUploadGuard.check` therefore returns `Denied` for another user's id (today `NotFound`, `:20-24`), with one WARN `authz_denied principalId={} kind=user id={} action=UPDATE outcome=DENIED`.
  - That branch is unreachable at `requestUpload` (the API always targets the caller) and at `confirmUpload` (the uploader check runs first, and a profile row's owner is its uploader), so only `deleteResource` changes.
  - A stranger's delete moves from top-level FORBIDDEN (`ResourceConfirmIntegrationTest.java:362-385`) to `UploadNotPermittedError`. An unknown or pending id stays `ResourceNotFoundError` (D8 step 1).
  - Nothing is weakened: the old Cerbos rule compared `createdBy`, the guard compares `ownerEntityId`, and for a profile row the two are equal. The only other allow in that policy is the `system` role, which no GraphQL caller has.
- **Policy:** `P:resource_metadata.yaml:31-39` keeps its `delete` action untouched (no Cerbos edit). Removing it is O3.
- **Why not keep Cerbos for profile pictures and use the guard only for logos:** two authorization rules for one mutation, and a top-level FORBIDDEN on a union that now has an `AuthorizationError` member (C1).
- Cost if wrong: one branch on `purpose` restores the Cerbos call for profile pictures.

**D8: `deleteResource` deletes confirmed rows only, and for single purposes takes the owner slot first** (U3 D7 residual "Remove during replace").

Order:
1. `findByIdAndResourceStatus(id, PERMANENT)`
2. `confirmedGenerically()`
3. the guard (D7 mapping)
4. if `single()`: `lockOwnerSlot(purpose.slotKey(owner))`, then `existsById(id)` (false → `ResourceNotFoundException`)
5. `delete(row)`, with the after-commit S3 delete

Why each part:
- **Slot after authorization:** a stranger never makes the owner's replace wait.
- **`existsById`, not `findById`** (DB-M1, verified in spring-data-jpa 4.1.1 `SimpleJpaRepository.java:369-388`). `existsById` runs a JPQL `select count(x) … where x.id = :id` and never consults the persistence context. Under READ COMMITTED that statement takes a fresh snapshot, so it sees a replace that committed while this transaction waited on the slot. `findById` (`em.find`) and `getReferenceById` would return the entity cached at step 1, and the remove would flush a 0-row DELETE (U3's top-level error). The code carries the comment: `// Must query: findById/getReferenceById return the entity cached at step 1 and miss a replace that committed while we waited on the slot.`
- **PERMANENT only (DB-I2).** A pending row cannot be deleted safely, either way:
  - **With the slot,** the delete deadlocks against that row's confirm: slot → pending row against pending row → slot (U3 D7). PG aborts one with 40P01 (verified by DB on 18.6).
  - **Without the slot,** which is today's `main` (`findById`, no status filter, `ResourceServiceImpl.java:238-253`), the DELETE waits on the confirm's row lock. The confirm then promotes the row and commits, and Postgres re-checks only `id = ?` on the new row version, so the delete removes the file the confirm just promoted (verified: `D deleted | 2 | PERMANENT`). The replace had already removed the previous file, so the owner is left with **no** current file, and both callers were told they succeeded.
  - "PERMANENT only" fixes both. `main` has the second bug today, so this is also a bug fix. Do not let a later change re-admit pending rows "without the slot, to avoid the deadlock".
  - Nothing else locks a PERMANENT single-purpose row except a replace, which also takes the slot first. Cleanup touches REQUESTED rows only, with SKIP LOCKED. So slot → current row is safe.
  - No client deletes a pending upload. The client stopped its delete-after-confirm in W-U3, so a pending row simply expires in the nightly cleanup.
- **What a losing remover sees (DB-M7).** A Remove that queues behind a replace returns `ResourceNotFoundError`, and the logo shown is the replacement. That is "the later commit wins" (PO-U3-4). The future logo UI treats it as "already changed" and refetches (Later).
- **`deleteForOwningModule` takes no slot** (DB-M6, accepted residual). It serves game and chat media only, which are multi-file. Its Javadoc gains: "Multi-file purposes only: single-purpose files are removed through `deleteResource` under the owner slot." No runtime check is added (DB-M6 calls it optional).
- Cost if wrong: a deadlock, a vanished current file, or a top-level 0-row error under a double-click on "Remove". Task 3's fixed-order race tests and the double-remove test pin each branch.

**D9: The read side is one `LogoController` with three `@BatchMapping`s, and `Owner.logo` needs no resolver of its own** (review §3.4 resolver row; `RES:61-82`).
- The class is `J:league/shared/controller/LogoController.java`, with `League.logo`, `Group.logo` and `Organization.logo`.
- Each method calls `getCurrentByOwners(<PURPOSE>, ids)` once per batch and builds a `HashMap`, because values may be null.
- GraphQL resolves an interface field on the runtime object type. `Owner` resolves to `League` or `Group` (C9), so `Owner.logo` is served by those two mappings and batches with them.
- C4: `logo` hangs off a League, Group or Organization DTO that its parent already read-gated, so it adds no check. The `LEAGUE_GROUP_OWNER_FIELDS` table is unaffected, because `logo` is `Resource`-typed.
- C3: the three DTOs are classes with identity equality (no `equals` override), so a batch key cannot be cached across subscription pushes.
- B7's `findPermanentByIds` (by id) is not built. Logos are keyed by owner.
- No new index: `getCurrentByOwners` uses the partial unique index (custom plan) or `resource_metadata_owner_idx` (generic plan), 5–7 buffers for 50 owners (DB Q3, verified on PG 18.6).
- **The batch is one query per type for the rows; `downloadUrl` stays one lookup per resource** (DB-M2, DS-M12, accepted residual). `ImageResource.downloadUrl` is a `@SchemaMapping` that calls `generateDownloadUrl(id)`, which reloads the row in its own transaction (`ResourceController.java:156-159`, `ResourceServiceImpl.java:219-233`). A page of N leagues selecting `logo { downloadUrl }` therefore adds N primary-key lookups, and a replace that commits between the batch and the URL turns that `logo` null with a top-level error. Both already apply to avatars, and no client selects `logo` yet. A batched `downloadUrl` is in Later, to land before the logo UI ships a list view.

**D10: `isLogo()` is deleted with the startup exemption.**
- After Task 4 its only reader, `UploadTargetGuards.java:30`, is gone. `single()` and `confirmedGenerically()` carry every remaining distinction.
- `UploadPurpose` loses the `logo` constructor argument, and `UploadPolicyTest.isLogo_isTrueOnlyForTheThreeLogoPurposes` (`:135-140`) goes.
- The startup rule becomes "every purpose has exactly one guard".
- Cost if wrong: a one-line accessor comes back.

**D11: The context arms follow research `:268-283`.**
- `leagueLogo: LeagueLogoUploadContextInput { leagueId: ID! }`, `groupLogo: GroupLogoUploadContextInput { groupId: ID! }`, `organizationLogo: OrganizationLogoUploadContextInput { organizationId: ID! }`.
- They are separate arms, not one `OwnerRefInput`, because `Organization` is not an `Owner` (review §3.1).
- `UploadContextInputGraphQLDto` gains three trailing components, and `ResourceController.toRequest` maps them to `(LEAGUE_LOGO, leagueId)` and the like.

**D12: Only the uploader may confirm a pending logo.**
- Admin B cannot confirm admin A's pending upload (`ResourceNotFoundError`, Cerbos `CONFIRM`, unchanged). B replaces A's logo by B's own request and confirm, which the slot replace already handles regardless of uploader (`replaceCurrent`, `ResourceServiceImpl.java:207-217`).
- Removal is open to any `*:update` holder (D7).

**D13: Client-visible changes.** The client selects and sends none of these (W-U4 table). Listed for the PR:

| Change | Breaking? |
|---|---|
| `logoResourceId` removed from `League`, `Group`, `Organization` and their Create/Update inputs | **Yes** for a caller that selects or sends it |
| `deleteResource` by someone other than a profile picture's owner: top-level FORBIDDEN → `UploadNotPermittedError` | **Yes**: an error moves from `errors` to data |
| `deleteResource` on an unconfirmed (REQUESTED) row: deleted → `ResourceNotFoundError`. This also fixes a race in which a delete during confirm removed the newly confirmed file (D8) | **Yes** for a caller that deleted pending uploads |
| `ConfirmUploadResult` += `UploadTargetNotFoundError`, `UploadNotPermittedError`, `InvalidInputError`; `DeleteResourceResult` += `UploadNotPermittedError` | No: additive. `... on Error` covers them |
| `UploadContextInput` += three arms; `logo` on four types | No: additive |

**D14: W-U4 is a schema sync; the logo UI is not in it** (DS-M3b). Review §5 lists "W-U4: the logo UI". The client has no league, group or organization screen to put it on (Verified facts), so the UI ships with those screens (0104 C4+), after U4. W-U4 commits the schema and the one contract test U4's union change leaves uncovered. Cost if wrong: none; the UI PR adds the selection when a screen exists.

## Product-owner decisions needed

**Answered 2026-11-10: every recommended default below is accepted** (PO-U4-1 removal allowed on archived owners; PO-U4-2 create then upload; PO-U4-3 the stated `TARGET_ARCHIVED` copy). The tasks implement these defaults.

Each has a recommended default. The tasks implement the defaults, and the PR lists them. Setting and replacing an archived entity's logo is frozen by spec (D4), and replace semantics inherit PO-U3-4 (Global Constraints); neither is asked again.

| # | Decision | Recommended default | What each answer costs | Where it lives |
|---|---|---|---|---|
| PO-U4-1 | Can an admin **remove** (not set or replace) the logo of an archived league, group or organization? | **Yes, removal allowed** (a takedown, not a data edit; D4) | **Yes:** `deleteResource` treats the guard's `Unavailable` as allowed, one switch arm plus `archivedLeague_admin_removesLogo`. **No:** nobody can remove it short of a manual DB row delete plus an S3 delete, because no GraphQL caller has the `system` role and no unarchive or hard delete exists, so a PUBLIC archived league serves its logo forever. The arm instead throws `UploadTargetUnavailableException`, `DeleteResourceResult` gains `InvalidInputError`, and the test becomes `archivedLeague_deleteLogo_returnsTargetArchived_rowStays` | `ResourceServiceImpl.deleteResource` (Task 3), `LogoIntegrationTest` (Task 4) |
| PO-U4-2 | Creating an entity and giving it a logo are two steps (create, then `requestUpload` → PUT → `confirmUpload`); create inputs take no logo | **Yes** (research §4 "Create flow") | **Yes:** the future create form uploads after the create succeeds. **One step:** a staged upload claimed by the create, a new state and cleanup rule | Task 1 (inputs lose the field) |
| PO-U4-3 | Server message for `TARGET_ARCHIVED` (now only at request and confirm) | `"This has been archived and can't be changed."` | Copy only. The future logo UI can map the code to its own copy | `InvalidInputError.messageFor` (Task 2) |

## Verified facts (at `b82af4d8` / client `dab6859`)

| Claim | Status | Evidence |
|---|---|---|
| `logoResourceId: ID` on three outputs and six inputs | Holds | `G:league/league.graphqls:72-73, 203, 216`; `G:group/group.graphqls:70-71, 183, 191`; `G:league/organization.graphqls:24-25, 96, 103` |
| `logo_resource_id BIGINT` with no FK and no index | Holds | `V1:1308` (organization), `V1:1354` (league), `V1:1477` (casual_group); `grep -in logo V1` has no other hit |
| Java carriers of `logoResourceId` | Entities, DTOs and requests: `League.java:77-78, 193-198`, `Group.java:69-70, 166-171`, `Organization.java:36-37, 82-87`; the three `*GraphQLDto`s; `Create/Update{League,Group,Organization}Request` and `…InputGraphQLDto`. Converters: the six input converters and the three entity→DTO converters. Service writes: `LeagueServiceImpl.java:132, 191-193`, `GroupServiceImpl.java:116, 168-170`, `OrganizationServiceImpl.java:84, 121-123` | `grep -rn -i logoResourceId src/main` |
| Tests that build the request records positionally | 6 files: `LeagueServiceImplTest`, `GroupServiceImplTest`, `OrganizationServiceImplTest`, `LeagueControllerGraphQlTest`, `OrganizationControllerGraphQlTest`, `SameRequestRoleMemoIntegrationTest`. No test references `logo` otherwise | `grep -rln "new (Create\|Update)(League\|Group\|Organization)Request(" src/test` |
| `Owner` has no `logo` | Holds (B7 ruling R0) | `G:league-common.graphqls:59-63` |
| `UploadPurpose` already has the three logos | STILL_IMAGES, 2 MiB, `confirmedGenerically`, `logo`, `single`; `isLogo()` at `:64-66` | `J:resource/domain/UploadPurpose.java:10-16` |
| The partial unique index covers the logo purposes | Holds | `V1:1054-1057` |
| Logo purposes are exempt from the startup check | Holds; `isLogo()` is read only here | `J:resource/service/impl/UploadTargetGuards.java:11-14, 29-33` |
| `confirmUpload` hard-codes the profile-picture purpose | Holds | `ResourceServiceImpl.java:139-140` |
| `lockPendingUpload` checks context, then the uploader | Holds; called by core and notification with one purpose | `ResourceServiceImpl.java:145-176` |
| `requestUpload` throws a null-field `InvalidInputException` for `Unavailable` and the controller catches it | Holds | `ResourceServiceImpl.java:93-101`; `ResourceController.java:75-76` |
| The advice NPEs on a null field | Holds: `Map.of("field", ex.getField(), …)` | `J:configuration/api/exception/GraphQLExceptionAdvice.java:105-115` |
| `deleteResource` loads by id (any status), filters generic purposes, and checks Cerbos uploader-only | Holds | `ResourceServiceImpl.java:235-256`; `P:resource_metadata.yaml:31-39` |
| `existsById` queries; `findById` does not | spring-data-jpa 4.1.1: `existsById` runs a JPQL count through `entityManager.createQuery` and never reads the persistence context; `findById` is `em.find`; `delete(entity)` is `em.remove` | `SimpleJpaRepository.java:369-388, 205-230` (DB-M1) |
| The D8 lock behaviour on PG 18.6 | Verified by DB: slot granted in queue order; replace-first → the delete's count is 0; delete-first → the replace finds no previous row; slot → pending row deadlocks (40P01); a pending-row delete without the slot deletes the just-promoted row | `u4-plan-db-review.md` "Verified" |
| Today's profile-picture guard answers `NotFound` for another user, and logs nothing | Holds | `J:resource/service/impl/UserProfilePictureUploadGuard.java:20-24`; `T:resource/service/impl/UserProfilePictureUploadGuardTest.java:27-33` |
| No GraphQL caller has the `system` role | `LeaguePermissionContext.buildPrincipal` sets `roles: [user]` | `LeaguePermissionContext.java:80-84` |
| Demotion and leaving exist as mutations | `demoteFromLeagueAdmin`, `removeLeagueMember`, `leaveGroup(groupId)` | `G:league/league.graphqls:415-416`; `G:group/group.graphqls:415` |
| `deleteForOwningModule` serves multi-file purposes only | Callers are core (game media) and notification (chat media) | `ResourceServiceImpl.java:258-268`; `GameMediaServiceImpl`, `ChatMessageServiceImpl` |
| Replace uses the final owner; confirm passes a null link owner | Holds; no uploader filter on previous rows | `ResourceServiceImpl.java:139-140, 184-186, 207-217` |
| `getCurrentByOwners` exists for single purposes; its one caller is the profile resolver | Holds | `ResourceServiceImpl.java:315-331`; `ResourceController.java:143-154` |
| Unions today | `ConfirmUploadResult = ConfirmUploadResponse \| ResourceNotFoundError \| UploadRejectedError`; `DeleteResourceResult = DeleteResourceResponse \| ResourceNotFoundError` | `G:resource.graphqls:197-199` |
| `league:update` | `derivedRoles: [league_admin]`, and `league_admin` includes org admins through `organizationId` | `P:league.yaml:51-57`; `P:derived_roles_league.yaml:24-37` |
| `group:update` / `organization:update` | `group_admin` / `org_admin` | `P:group.yaml:37-43`; `P:organization.yaml:34-40` |
| Read rules | league: PUBLIC for anyone, UNLISTED for members and admins; group: members and admins only; organization: unconditional for user and anonymous | `P:league.yaml:22-42`; `P:group.yaml:20-26`; `P:organization.yaml:19-25` |
| Archived states | `LeagueStatus.ARCHIVED` (`League.getStatus()`); `GroupStatus.ARCHIVED` (`Group.java:55`); `Organization.archivedAt` (`Organization.java:40`). The SDL calls both statuses a "terminal write-freeze" | `G:league/league.graphqls:42`; `G:group/group.graphqls:35` |
| `update*` does not enforce the archived freeze | Holds (O2) | `LeagueServiceImpl.java:166-200`; `GroupServiceImpl.java:148-177`; `OrganizationServiceImpl.java:104-130` |
| Read paths | league `LeaguePermissionContext.requireReadable` (`:122-132`) and `isAllowed` (`:158-164`), `LeagueServiceImpl.findReadableByIds` (`:248-256`); group `GroupServiceImpl.findReadableByIds` (`:259-270`); organization `OrganizationServiceImpl.resolveByIdOrSlug` (`:225-236`), which hides archived orgs, unlike its SDL (`G:league/organization.graphqls:14-16`) | code |
| `league` has no resource edge; core and notification already import `resource :: domain/service` (notification also `dto`) | Holds | `J:league/package-info.java`; `J:core/package-info.java:10-12`; `J:notification/package-info.java:17-20` |
| No Spring bean cycle | `LeaguePermissionContext` depends on `PermissionService`, `LeaguePrincipalAttributes`, `LeagueRepository`; none reaches `ResourceService` | constructors |
| The three DTOs have identity equality | Holds (no `equals`) | `LeagueGraphQLDto`, `GroupGraphQLDto`, `OrganizationGraphQLDto` |
| A league or group can be read as `Owner` through an invite link | `createInviteLink(…).inviteLink.owner` | `T:integration/InvitationOwnerIntegrationTest.java:193-201` |
| Test fixtures exist for everything U4 needs | `LeagueTestFixtures` (`createOrganization`, `createLeague`, `addMember`, `promoteToAdmin`, `addOrgAdmin`), `GroupTestFixtures` (`createGroup`, `addGroupMember`, `promoteToGroupAdmin`), `UploadTestFixtures` (`requestUpload`, `seedPendingUpload`, `typename`, `status`, `key`), `GameRowLockGate.forOwnerSlot` | those files |
| The client has no league, group or organization UI and selects neither `logoResourceId` nor `Owner` | Holds | `grep -rn "logoResourceId\|Owner\b" W:src W:__tests__ W:tests` (only unrelated `isOwner` / copy hits) |
| The client's confirm and delete selections fall back on `... on Error` | Holds | `W:src/app/[locale]/upload/actions.ts:160-190, 245-271`; `errorFragment` `W:src/lib/graphql-fragments.ts:555` |
| The client's contract tests validate against the **committed** schema | `git show HEAD:schema.graphqls`; no test validates the `deleteResource` selection | `W:__tests__/helpers/schema-contract.ts:5-12`; `W:__tests__/[locale]/upload/actions.test.ts:586-636` |

**Corrected from the brief:** the brief cites `league.yaml:52-57`, "which includes `org_admin` at `:49`". Line `:49` is the `create` rule. Org admins hold `league:update` through the `league_admin` derived role (`P:derived_roles_league.yaml:24-37`). The conclusion holds: no Cerbos change is needed.

## Review Focus

These inputs are implied by the spec, but none of its listed tests exercise them. Most likely to bite first:

1. **An admin is demoted, or a member leaves the group, between `requestUpload` and `confirmUpload`.** Expect `UploadNotPermittedError` (or `UploadTargetNotFoundError` for the group), no S3 call, the row still REQUESTED, and the current logo unchanged. Tests, each running the real sequence through the API (DS-M6): `adminDemotedAfterRequest_confirm_returnsUploadNotPermittedError_nothingVerified` and `adminLeftGroupAfterRequest_confirm_returnsUploadTargetNotFoundError` (Task 4).
2. **"Remove" pressed while another replacement commits, or pressed twice** (two tabs, two admins, a double click). Expect no top-level error, and the new logo as the only current one. Tests, each in a fixed queue order (DS-I4, DB-I1): `replaceQueuedFirst_removeIsResourceNotFound_newIsCurrent`, `removeQueuedFirst_removeSucceeds_replaceStillPromotes` and `doubleRemove_secondIsResourceNotFound_noTopLevelError` (Task 3, avatars), and the two logo orders in Task 5.
3. **Two admins confirm logos for the same league at once.** For an avatar the owner and the uploader are the same id, so no avatar test can catch a slot or previous-row lookup keyed on the uploader (DB-M4). Expect both `ConfirmUploadResponse`, and exactly one current logo, the later one. Test: `twoAdmins_confirmConcurrently_exactlyOneCurrentLogo` (Task 4).
4. **A logo request or delete for an unknown id, and for a group or UNLISTED league the caller cannot read.** Expect identical answers, with no existence oracle: `UploadTargetNotFoundError` at request, `ResourceNotFoundError` at delete (DS-M7). Tests: `unknownAndUnreadableTargets_returnIdenticalErrors` and `unknownAndUnreadableLogoDeletes_returnIdenticalErrors` (Task 4).
5. **Many leagues in one response, some without a logo, and the same league again as an invite-link `Owner`.** Expect one `getCurrentByOwners` call per type per batch, `null` for no logo, and the same logo through `Owner`. Tests: `LogoControllerTest.leagueLogo_oneLookupForTheBatch_nullWhenUnset` and `ownerLogo_resolvesThroughInviteLinkOwner` (Task 5).

The org-admin case (an org admin who is not a member sets an UNLISTED league's logo, through `league_admin`'s org clause) stays pinned by `orgAdmin_notMember_unlistedLeague_setsLogo` (Task 4).

---

## Rulings on review findings

Every Important finding (DS-I1–I4, DB-I1–I2) is applied. Every Minor is applied, except where a part is not taken as written:

- **R1 (DS-I4 "keep the 'run 5 times' step"):** not taken. The coordinator and DB-I1 drop it: each race is now two fixed-order tests, so a rerun adds nothing.
- **R2 (DB-M6, the optional `IllegalStateException` when `deleteForOwningModule` gets a single purpose):** not taken. Only the Javadoc line is added. Its callers pass game and chat media only, and a throw would guard a call no code makes (CLAUDE.md "no error handling for impossible scenarios").
- **R3 (DS-M6, alternative "rename the tests to `nonAdminsPendingRow_…`"):** the first option is taken instead (the real request → demote → confirm sequence). The seeded-row variants are kept as `nonAdminsPendingRow_confirm_…`, because they also cover a row whose uploader never had the role.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O1: An archived organization answers `TARGET_ARCHIVED`, not not-found** (D4). It follows Cerbos and the SDL, not `resolveByIdOrSlug`, which hides archived orgs. Fixing that inconsistency is outside U4 (both reviews agree; Later). No U4 test may read an archived org's logo through `organization(idOrSlug)`, which would depend on it.
- **O2: `updateLeague`, `updateGroup` and `updateOrganization` still edit archived entities,** despite the SDL's write-freeze. The logo is stricter than the name. Fixing it needs lifecycle members on three update unions and a client copy path. Flag it in the PR; do not fix it (both reviews agree; Later).
- **O3: `P:resource_metadata.yaml`'s `delete` action is no longer consulted** (D7). Remove it in a Cerbos chore, with its integration case.
- **O4: The advice NPE on a null `InvalidInputException` field stays** (D5). After U4 nothing in `src/main` throws one. Grep proof in Task 6.
- **O5 (closed):** the guard now makes one Cerbos call (D3, DS-M10).
- **O6: C6 holds at the PR boundary, not per commit** (DS-M9). After Task 2, `ConfirmUploadResult`'s three new members are unproducible until Task 4 adds the logo guard.

## File map

- **Create (main):**
  - `J:resource/service/exception/UploadTargetUnavailableException.java`
  - `J:resource/controller/dto/{League,Group,Organization}LogoUploadContextInputGraphQLDto.java`
  - `J:league/shared/service/impl/LogoUploadGuard.java`
  - `J:league/shared/controller/LogoController.java`
- **Modify (main):**
  - `V1:` (Task 1 only)
  - `J:league/**`: entities, DTOs, requests, converters and services for `logoResourceId`; `package-info.java`
  - `J:resource/domain/UploadPurpose.java`
  - `J:resource/service/{ResourceService,UploadTargetGuard}.java`
  - `J:resource/service/impl/{ResourceServiceImpl,UploadTargetGuards,UserProfilePictureUploadGuard}.java`
  - `J:resource/repository/ResourceMetadataRepository.java` (the `lockOwnerSlot` Javadoc only)
  - `J:resource/controller/ResourceController.java`, `J:resource/controller/dto/UploadContextInputGraphQLDto.java`
  - `J:common/controller/dto/error/InvalidInputError.java`
  - `G:resource.graphqls`, `G:errors.graphqls`, `G:schema.graphqls`, `G:league-common.graphqls`, `G:league/league.graphqls`, `G:league/organization.graphqls`, `G:group/group.graphqls`
  - Not modified: `P:**`, `J:core/**`, `J:notification/**`, `J:configuration/api/exception/GraphQLExceptionAdvice.java`
- **Create (test):**
  - `T:integration/LogoIntegrationTest.java`
  - `T:league/shared/service/impl/LogoUploadGuardTest.java`
  - `T:league/shared/controller/LogoControllerTest.java`
- **Modify (test):**
  - the six request-record tests (Verified facts)
  - `T:resource/domain/UploadPolicyTest.java`
  - `T:resource/service/impl/{UploadTargetGuardsTest,UserProfilePictureUploadGuardTest,ResourceServiceImplConfirmTest,ResourceServiceImplDeleteTest,ResourceServiceImplRequestUploadTest}.java`
  - `T:resource/controller/ResourceControllerGraphQlTest.java`
  - `T:integration/ResourceConfirmIntegrationTest.java`
  - `T:configuration/graphql/SchemaConventionsTest.java`
- **Client:** see W-U4.

---

### Task 1: Remove `logoResourceId` everywhere (D1)

**Seat:** `database-reviewer` for the V1 edit (`DB-R`). `design` for the SDL.

**Files:**
- Modify `V1:1308, 1354, 1477`: delete the three `logo_resource_id BIGINT,` lines.
- Modify the SDL:
  - `G:league/league.graphqls`: delete `:72-73` (doc and field), `:203` and `:216`
  - `G:group/group.graphqls`: delete `:70-71`, `:183` and `:191`
  - `G:league/organization.graphqls`: delete `:24-25`, `:96` and `:103`
- Modify the Java carriers listed in Verified facts: drop the field, getter and setter, or the record component, and every read or write of it.
- Test: the six request-record tests (drop the positional `null`); `T:configuration/graphql/SchemaConventionsTest.java`; `T:integration/LogoIntegrationTest.java` (create)

**Interfaces:**
- Changes:
  - `CreateLeagueRequest(Long organizationId, String name, SportType sportType, String sportSubtype, String description, LeagueVisibility visibility, String timezone, GameDefaults gameDefaults)`
  - `UpdateLeagueRequest(Long leagueId, String name, String description, LeagueVisibility visibility, String timezone, Long expectedVersion)`
  - `CreateGroupRequest(String name, SportType sportType, String sportSubtype, String description, GroupVisibility visibility, String timezone)`
  - `UpdateGroupRequest(Long groupId, String name, String description, String timezone, Long expectedVersion)`
  - `CreateOrganizationRequest(String name, String description)`
  - `UpdateOrganizationRequest(Long organizationId, String name, String description, Long expectedVersion)`
  - The six `…InputGraphQLDto` records lose the same component.
- Produces (test support): `LogoIntegrationTest extends AbstractIntegrationTest`, with `@Autowired JdbcTemplate`. Tasks 4 and 5 add to it.

- [ ] **Step 1: Write the failing tests**

```java
// SchemaConventionsTest: new @Nested class LogoSchema
@Test void noTypeOrInputDeclaresLogoResourceId() {
  // every GraphQLFieldsContainer and GraphQLInputObjectType in graphQlSource.schema().getAllTypesAsList()
  // (skipping "__" types): no field named "logoResourceId". Collect offenders as "Type.field"; assert empty.
}

// LogoIntegrationTest
@Test void noTableKeepsALogoResourceIdColumn() {
  // select count(*) from information_schema.columns where column_name = 'logo_resource_id' and table_schema = current_schema()
  // == 0   (S10 at the DB layer)
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.integration.LogoIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-U4/u4-t1-red.log`. Expected: both fail, listing nine `logoResourceId` fields and counting 3 columns.
- [ ] **Step 3: Implement** the Files list. `ddl-auto: validate` would fail the context if an entity kept a mapped column that V1 dropped, so the entity and V1 edits land together.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.league.*" --tests "com.wilton.playground.integration.SameRequestRoleMemoIntegrationTest" --tests "com.wilton.playground.integration.LeagueIntegrationTest" --tests "com.wilton.playground.integration.GroupIntegrationTest"`. Expected: PASS. Then run the full `./gradlew test`, as the implementer rules require.
- [ ] **Step 5: Commit** with subject `feat(leagues): remove the unvalidated logoResourceId pointer (S10)`. Stage the files from the Files list explicitly.

### Task 2: `confirmUpload` serves every generic purpose and re-checks the target (D5, D6)

**Seat:** `design` for the union members (C1 every result has an `Error` member, C6 only producible members, C9 record names) and the D6 order.

**Files:**
- Create: `J:resource/service/exception/UploadTargetUnavailableException.java`
- Modify `J:resource/service/impl/ResourceServiceImpl.java`:
  - `requestUpload` (`:93-101`) uses `authorizeTarget`.
  - `confirmUpload` (`:136-143`) becomes D6.
  - `lockPendingUpload` (`:145-176`) delegates to `lockPending`.
- Modify `J:resource/service/ResourceService.java`:
  - `requestUpload` Javadoc (`:49-50`): `@throws UploadTargetUnavailableException` (the target is not accepting media) replaces the "(no field)" part of the `InvalidInputException` line, which keeps `mimeType` and `size`.
  - `confirmUpload` Javadoc (`:56-72`): every generically confirmed purpose, the D6 order and the three new `@throws`.
- Modify `J:resource/controller/ResourceController.java`:
  - `requestUpload` (`:69-83`) adds `catch (UploadTargetUnavailableException e)`.
  - `confirmUpload` (`:110-118`) adds the catches for `UploadTargetNotFoundException`, `UploadNotPermittedException` and `UploadTargetUnavailableException`.
- Modify: `J:common/controller/dto/error/InvalidInputError.java:7-18`. Add `case "TARGET_ARCHIVED" -> "This has been archived and can't be changed.";` (PO-U4-3).
- Modify `G:resource.graphqls:198`: `union ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError | UploadRejectedError | UploadTargetNotFoundError | UploadNotPermittedError | InvalidInputError`.
- Modify `G:errors.graphqls:184-187`, the `UploadTargetNotFoundError` doc. Its last sentence becomes: `Echoes only the id the caller supplied; at confirmUpload, the target the upload was requested for.`
- Modify `G:schema.graphqls:701-708` (`confirmUpload`). After `Phase 2 of the upload flow.`, insert: `Only the uploader may confirm. Re-checks the target as requestUpload does, before reading the stored bytes: UploadTargetNotFoundError, UploadNotPermittedError, or InvalidInputError with a null field (for example TARGET_ARCHIVED).`
- Test (migrations):
  - `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java:146-156`: `unavailable_throwsInvalidInput_withNullField` becomes `unavailable_throwsUploadTargetUnavailable_withCode`.
  - `T:resource/controller/ResourceControllerGraphQlTest.java:249-271`: the mock throws `new UploadTargetUnavailableException("TARGET_READ_ONLY")`. The assertions are unchanged.
  - `T:resource/service/impl/ResourceServiceImplConfirmTest.java`: the `ConfirmUpload` nest (`:411-437`) stubs `uploadTargetGuards.forPurpose(any())` to return a mock guard that allows.
- Test (new): `ResourceServiceImplConfirmTest`, `ResourceControllerGraphQlTest`, `SchemaConventionsTest`.

**Interfaces:**
- Produces: `public class UploadTargetUnavailableException extends RuntimeException`, with constructor `(String code)`, `String getCode()`, and message `"Upload target is not accepting changes: " + code`.
- Produces (private, `ResourceServiceImpl`): `void authorizeTarget(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal, Supplier<? extends RuntimeException> notFound)`. It switches over `uploadTargetGuards.forPurpose(purpose).check(purpose, targetId, principal)`:
  - `Allowed` → return
  - `NotFound` → `throw notFound.get()`
  - `Denied` → `UploadNotPermittedException`
  - `Unavailable u` → `new UploadTargetUnavailableException(u.code())`
- Produces (private): `ResourceMetadata lockPending(Long resourceId, Predicate<ResourceMetadata> inContext, PlaygroundPrincipal principal)`. It holds today's `lockPendingUpload` body, with the purpose and owner test replaced by `!inContext.test(pending)`.
  - The public `lockPendingUpload(resourceId, expectedPurpose, expectedOwnerEntityId, principal)` passes `row -> row.getPurpose() == expectedPurpose && (expectedOwnerEntityId == null || expectedOwnerEntityId.equals(row.getOwnerEntityId()))`.
- Changes: `confirmUpload` runs:
  1. `pending = lockPending(id, row -> row.getPurpose().confirmedGenerically(), principal)`
  2. `authorizeTarget(pending.getPurpose(), pending.getOwnerEntityId(), principal, () -> new UploadTargetNotFoundException(pending.getOwnerEntityId()))`
  3. `verifyAndPromote(pending, null)`
- Produces (controller, private static): `InvalidInputError targetUnavailable(UploadTargetUnavailableException e)` returns `new InvalidInputError(InvalidInputError.messageFor(e.getCode()), null, e.getCode())`. It is used by both catches of that exception (`requestUpload` and `confirmUpload`).

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplConfirmTest.ConfirmUpload
@Test void logoRow_isConfirmedGenerically_guardRunsOnTheRowOwner_thenPromotes() {
  // requestedRow(LEAGUE_LOGO, 9L); guard allows → PERMANENT; verify(guard).check(LEAGUE_LOGO, 9L, principal)
}
@Test void notUploader_throwsNotFound_beforeGuard() { /* allowConfirm(false); verifyNoInteractions(guard); verifier never */ }
@Test void guardNotFound_throwsUploadTargetNotFound_withRowOwner_nothingVerified() { /* getTargetId()==9L; verifier never; save never */ }
@Test void guardDenied_throwsUploadNotPermitted_nothingVerified() { }
@Test void guardUnavailable_throwsUploadTargetUnavailable_withCode_nothingVerified() { /* getCode()=="TARGET_ARCHIVED" */ }
@Test void inOrder_lock_uploaderCheck_guard_verify() { /* InOrder: findWithLock… → permissionService → guard.check → uploadVerifier.verify */ }
// gameRow_throwsNotFound stays; add chatRow_throwsNotFound (CHAT_MEDIA) as a guard test

// ResourceServiceImplRequestUploadTest (migrated)
@Test void unavailable_throwsUploadTargetUnavailable_withCode() { /* code TARGET_READ_ONLY; assertNothingWritten() */ }

// ResourceControllerGraphQlTest
@Test void confirmUpload_targetNotFound_returnsUploadTargetNotFoundError() { /* __typename, targetId "9" */ }
@Test void confirmUpload_notPermitted_returnsUploadNotPermittedError() { }
@Test void confirmUpload_targetArchived_returnsInvalidInputErrorWithNullField() {
  // __typename InvalidInputError, field null, code TARGET_ARCHIVED, message "This has been archived and can't be changed."
}

// SchemaConventionsTest.UploadSchema
@Test void confirmUploadResult_hasExactlyTheDeclaredMembers() {
  // ConfirmUploadResponse, ResourceNotFoundError, UploadRejectedError, UploadTargetNotFoundError, UploadNotPermittedError, InvalidInputError
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" 2>&1 | tee .superpowers/sdd/plan-U4/u4-t2-red.log`. Expected: with `UploadTargetUnavailableException` stubbed, `logoRow_…` fails with `ResourceNotFoundException` (the hard-code), the guard tests fail (no guard call), the controller tests fail (no catch, so a top-level error), and the union test fails. `chatRow_throwsNotFound` is a guard.
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest"`. Expected: PASS. Profile-picture confirms are unchanged, and `participant_scheduledGame_returnsInvalidInputError` and `member_readOnlyRoom_returnsInvalidInputError` still pass, which proves D5's wire shape. Then run the full suite.
- [ ] **Step 5: Commit** with subject `feat(resource): confirmUpload serves every generic purpose and re-checks the target`.

### Task 3: `deleteResource` deletes confirmed rows, authorized by the guard, slot first (D7, D8)

**Seat:** `database-reviewer` for the lock order, the deadlock argument and `existsById` under READ COMMITTED (`DB-R`, `JPA`). `design` for the union.

**Files:**
- Modify: `J:resource/service/impl/ResourceServiceImpl.java:235-256` (`deleteResource`, D8 order, D7 mapping). `permissionService` stays, because `lockPending` and `getGameMedia` use it.
- Modify: `J:resource/service/impl/ResourceServiceImpl.java:258-268`. The `deleteForOwningModule` Javadoc in `ResourceService.java:136-146` gains `Multi-file purposes only: single-purpose files are removed through deleteResource under the owner slot.` (DB-M6).
- Modify `J:resource/service/impl/UserProfilePictureUploadGuard.java:20-24` (DS-I2):
  - Another user's id returns `Denied`, not `NotFound`, with one `log.warn("authz_denied principalId={} kind={} id={} action={} outcome={}", principal.id(), "user", targetId, PlaygroundResourceAction.UPDATE, "DENIED")`.
  - Add a logger. The class Javadoc says the branch is reachable only from `deleteResource` (D7).
- Modify `J:resource/service/ResourceService.java:122-134`. The Javadoc says:
  - only confirmed rows of generically confirmed purposes
  - why: a pending row cannot be deleted safely. With the owner slot it would deadlock against its confirm; without it, it would delete the file that confirm just promoted, leaving no current file (D8)
  - authorized by the purpose's guard on the row's owner (a logo by any `*:update` holder, an archived owner's included; a profile picture by its owner)
  - `@throws ResourceNotFoundException` (unknown, pending, game or chat, or an unreadable owner), `UploadNotPermittedException` (readable owner, refused)
  - no `AccessDeniedException`
- Modify `J:resource/repository/ResourceMetadataRepository.java:49-52`, the `lockOwnerSlot` Javadoc (DB-M5). Add: `Taken by replace-on-confirm (after the pending row's lock) and by deleteResource (before the current row's). Never take a pending row's lock after this lock: a pending-row delete under the slot deadlocks against its confirm (D8).`
- Modify: `J:resource/controller/ResourceController.java:121-131`. Add a catch for `UploadNotPermittedException`.
- Modify `G:resource.graphqls:199`: `union DeleteResourceResult = DeleteResourceResponse | ResourceNotFoundError | UploadNotPermittedError`. No `InvalidInputError`, because nothing produces it under the PO-U4-1 default (C6).
- Modify `G:schema.graphqls:717-719` (`deleteResource`). This is its final text; Task 4 does not touch it again (DS-M9): `Delete a confirmed file and its backing object. For profile pictures and logos; game and chat media are removed through deleteGameMedia and deleteChatMessage, and their ids return ResourceNotFoundError. An unconfirmed upload cannot be deleted (ResourceNotFoundError); it expires on its own. Authorized like an upload to the file's target: a profile picture by its owner, a logo by an admin of its league, group or organization, even an archived one. A target the caller cannot see returns ResourceNotFoundError; a refusal returns UploadNotPermittedError.`
- Test (migrations):
  - `T:resource/service/impl/ResourceServiceImplDeleteTest.java:88-112` setUp:
    - add `private static final Long OWNER = 1L` (the principal's id) and `row.setOwnerEntityId(OWNER)` (DS-M5)
    - stub `findByIdAndResourceStatus(RESOURCE_ID, PERMANENT)`, a mock guard via `uploadTargetGuards.forPurpose`, and `existsById → true`
    - drop the Cerbos stub
  - `:139`: rename to `…_throwsNotFound_beforeGuard_keepsRow`, with `verifyNoInteractions(guard)`.
  - `deleteForOwningModule` tests keep `findById`.
  - `T:resource/service/impl/UserProfilePictureUploadGuardTest.java:27-33`: `otherId_isNotFound` becomes `otherId_isDenied_andLogged`.
  - `T:integration/ResourceConfirmIntegrationTest.java:362-385`: `nonUploader_deleteProfilePicture_staysTopLevelForbidden` becomes `nonOwner_deleteProfilePicture_returnsUploadNotPermittedError_rowStays`. Its selection (`:371-377`) adds `__typename`.
- Test (new): `ResourceServiceImplDeleteTest`, `ResourceControllerGraphQlTest`, `ResourceConfirmIntegrationTest`, `SchemaConventionsTest`.

**Interfaces:**
- Consumes: Task 2 `UploadTargetUnavailableException` (only for the PO-U4-1 "No" variant).
- Changes: `deleteResource(Long, PlaygroundPrincipal)` keeps its signature. Its body is D8 steps 1–5. Step 3 switches on `uploadTargetGuards.forPurpose(purpose).check(purpose, row.getOwnerEntityId(), principal)`:
  - `Allowed _`, `Unavailable _` → proceed, with the comment `// PO-U4-1: an archived owner's logo may still be removed; only logo guards answer Unavailable for generic purposes.`
  - `NotFound _` → `new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId)`
  - `Denied _` → `new UploadNotPermittedException()`
- It uses `resourceMetadataRepository.existsById(resourceId)` after `lockOwnerSlot`, never `findById`, with D8's "Must query" comment.
- Keep `delete(row)` for the row. The slot makes a concurrent bulk delete of it impossible.
- Produces (test support, `ResourceConfirmIntegrationTest`): private `List<String> submitInQueueOrder(GameRowLockGate gate, Callable<String> first, Callable<String> second)`. It runs `hold()`, submits `first`, `awaitWaiters(1)`, submits `second`, `awaitWaiters(2)`, then `release()`, and returns the two `__typename`s in submission order. Each callable asserts no top-level errors. Task 4 copies it into `LogoIntegrationTest`, which then autowires `PlatformTransactionManager` and `ResourceMetadataRepository` for the gate.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplDeleteTest
@Test void pendingOrUnknownRow_throwsNotFound_noGuard_noSlot() { /* findByIdAndResourceStatus → empty */ }
@Test void authorizesThroughTheGuardOnTheRowOwner_notCerbos() { /* verify(guard).check(USER_PROFILE_PICTURE, OWNER, principal); verifyNoInteractions(permissionService) */ }
@Test void guardNotFound_isResourceNotFound_deletesNothing_noSlot() { }
@Test void guardDenied_isUploadNotPermitted_deletesNothing_noSlot() { }
@Test void guardUnavailable_isAllowed_deletes() { /* PO-U4-1 default: Unavailable("TARGET_ARCHIVED") → slot, existsById, delete */ }
@Test void single_inOrder_guard_slot_recheck_delete() {
  // InOrder: guard.check(USER_PROFILE_PICTURE, OWNER, principal) → repo.lockOwnerSlot("USER_PROFILE_PICTURE:" + OWNER)
  //   → repo.existsById(RESOURCE_ID) → repo.delete(row)
}
@Test void rowReplacedWhileWaitingOnTheSlot_isResourceNotFound_deletesNothing() { /* existsById → false; delete never; no synchronization */ }
// deleteResource_deletesRowNow_objectOnlyAfterCommit stays (a guard test after the migration)

// UserProfilePictureUploadGuardTest (migrated)
@Test void otherId_isDenied_andLogged() {
  // Denied; one WARN "authz_denied … kind=user … outcome=DENIED", captured as
  // ResourceServiceImplDeleteTest.cleanupStaleResources_failedKeys_areLoggedByCountAndCodeWithoutKeys does
}

// ResourceControllerGraphQlTest
@Test void deleteResource_notPermitted_returnsUploadNotPermittedError() { }

// ResourceConfirmIntegrationTest. The three races use submitInQueueOrder, so each runs one fixed branch (DS-I4, DB-I1).
@Test void nonOwner_deleteProfilePicture_returnsUploadNotPermittedError_rowStays() { /* __typename; no top-level errors; status PERMANENT */ }
@Test void pendingProfilePicture_delete_returnsResourceNotFoundError_rowStaysRequested() { }
@Test void replaceQueuedFirst_removeIsResourceNotFound_newIsCurrent() throws Exception {
  // current P, pending A; gate = forOwnerSlot(USER_PROFILE_PICTURE, userId). first = confirm(A), second = deleteResource(P).
  // → ["ConfirmUploadResponse", "ResourceNotFoundError"]; PERMANENT rows == [A]; deleteObject(P's key) exactly once (by the replace).
  // This is the order that tells existsById from findById: findById would flush a 0-row DELETE (top-level error).
}
@Test void removeQueuedFirst_removeSucceeds_replaceStillPromotes() throws Exception {
  // first = deleteResource(P), second = confirm(A) → ["DeleteResourceResponse", "ConfirmUploadResponse"];
  // PERMANENT rows == [A]; deleteObject(P's key) exactly once (by the delete)
}
@Test void doubleRemove_secondIsResourceNotFound_noTopLevelError() throws Exception {
  // first = deleteResource(P), second = deleteResource(P) → ["DeleteResourceResponse", "ResourceNotFoundError"];
  // no PERMANENT row; deleteObject(P's key) exactly once
}

// SchemaConventionsTest.UploadSchema
@Test void deleteResourceResult_hasExactlyTheDeclaredMembers() {
  // DeleteResourceResponse, ResourceNotFoundError, UploadNotPermittedError
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-U4/u4-t3-red.log`. Expected:
  - The unit tests fail: Cerbos is called, no slot lock is taken, and `findById` is used. `otherId_isDenied_andLogged` fails (`NotFound`).
  - `nonOwner_…` fails on the top-level FORBIDDEN.
  - `pendingProfilePicture_…` fails: the row is deleted.
  - **The three races fail by timing out in `awaitWaiters`** (DS-I4), not on a top-level error. On `main`, `deleteResource` never queues on the slot:
    - `replaceQueuedFirst_…`: `awaitWaiters(2)` times out, and the delete has already committed.
    - `removeQueuedFirst_…` and `doubleRemove_…`: `awaitWaiters(1)` times out.
  - The union test fails.
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest"`. Their `deleteResource` → `ResourceNotFoundError` cases are guards. No rerun step: each race is deterministic. Then run the full suite.
- [ ] **Step 5: Commit** with subject `feat(resource): deleteResource deletes confirmed files under the owner slot, authorized by the target guard`.

### Task 4: Logo upload contexts and `LogoUploadGuard`; every purpose has a guard (D3, D4, D10, D11)

**Seat:** `design` for the context arms and their docs (`SD`, review §3.1). Security reading of the guard order (`SEC-B`, C2). `ModularityTests` covers the new edge.

**Files:**
- Create: `J:league/shared/service/impl/LogoUploadGuard.java`, and the three `J:resource/controller/dto/*LogoUploadContextInputGraphQLDto.java` records.
- Modify: `J:league/package-info.java`. `allowedDependencies` += `"resource :: domain"`, `"resource :: service"`, `"resource :: dto"`. The `dto` edge is used by Task 5, and is added here so the module edge lands once.
- Modify `J:resource/controller/dto/UploadContextInputGraphQLDto.java` and `ResourceController.toRequest` (`:86-104`). Add the three arms, each an `else if` before the final chat `else`.
- Modify `J:resource/service/impl/UploadTargetGuards.java:11-14, 29-33`. Delete the exemption. The Javadoc becomes "refuses to start unless every purpose has exactly one".
- Modify `J:resource/domain/UploadPurpose.java`:
  - Delete `isLogo()` and the `logo` field and argument (D10).
  - Fix the `confirmedGenerically()` Javadoc (`:54-62`) to say "the generic `confirmUpload` and `deleteResource` serve it".
- Modify `J:resource/service/UploadTargetGuard.java:8-20`. The Javadoc says implementations run inside `requestUpload`'s transaction, and for generically confirmed purposes also inside `confirmUpload`'s and `deleteResource`'s. `purposes()` says "Each purpose has exactly one guard."
- Modify `G:resource.graphqls:95-128`. Add the three arms after `chatMedia` and the three inputs after `ChatMediaUploadContextInput`:

```graphql
  """
  Upload a logo for a league. JPEG, PNG or WebP, up to 2 MiB. Requires league admin (organization admins
  included). confirmUpload replaces the current logo; deleteResource removes it.
  """
  leagueLogo: LeagueLogoUploadContextInput
  """
  Upload a logo for a group. JPEG, PNG or WebP, up to 2 MiB. Requires group admin. confirmUpload replaces the
  current logo; deleteResource removes it.
  """
  groupLogo: GroupLogoUploadContextInput
  """
  Upload a logo for an organization. JPEG, PNG or WebP, up to 2 MiB. Requires organization admin. confirmUpload
  replaces the current logo; deleteResource removes it.
  """
  organizationLogo: OrganizationLogoUploadContextInput
```

```graphql
input LeagueLogoUploadContextInput { leagueId: ID! }
input GroupLogoUploadContextInput { groupId: ID! }
input OrganizationLogoUploadContextInput { organizationId: ID! }
```

- Modify the `G:schema.graphqls` docs:
  - `requestUpload` (`:694-695`): append `TARGET_ARCHIVED` to the code list (`TARGET_NOT_ACCEPTING_MEDIA, TARGET_READ_ONLY or TARGET_ARCHIVED`).
  - `confirmUpload` (`:706`): `Only for userProfilePicture uploads.` becomes `For userProfilePicture, leagueLogo, groupLogo and organizationLogo uploads.`
  - `confirmUpload` (`:707`): `Replaces the caller's current profile picture` becomes `Replaces the target's current file (the caller's profile picture, or the logo)`.
  - `deleteResource`: no edit; Task 3 wrote its final text (DS-M9).
- Modify `G:errors.graphqls:193-196` (`UploadNotPermittedError`): `spans games and chat rooms` becomes `spans games, chat rooms and logo owners`.
- Test:
  - Modify `T:resource/service/impl/UploadTargetGuardsTest.java:18-29` (build with all six purposes); delete `:54-67`.
  - Modify `T:resource/domain/UploadPolicyTest.java` (delete `:135-140`).
  - Modify `T:integration/ResourceConfirmIntegrationTest.java:80-86` (all purposes).
  - Create `T:league/shared/service/impl/LogoUploadGuardTest.java`.
  - Extend `T:integration/LogoIntegrationTest.java` and `T:configuration/graphql/SchemaConventionsTest.java`.

**Interfaces:**
- Consumes: Tasks 2–3 (`confirmUpload` and `deleteResource` consult the guard).
- Produces: `@Component public class LogoUploadGuard implements UploadTargetGuard`.
  - Constructor `(LeagueRepository, GroupRepository, OrganizationRepository, LeaguePermissionContext)`.
  - `public static final String TARGET_ARCHIVED = "TARGET_ARCHIVED"`.
  - `purposes()` returns `EnumSet.of(LEAGUE_LOGO, GROUP_LOGO, ORGANIZATION_LOGO)`.
  - `check` switches on the purpose to three private methods. Any other purpose throws `IllegalArgumentException`.
  - Each private method follows D3:

```text
entity = repository.findById(targetId)                     empty → NotFound (no Cerbos call)
verdicts = permissionContext.isAllowedMany(principal,
             List.of(new PermissionActionsOnResource(resource, READ, UPDATE))).get(resource)   // one call (DS-M10)
!verdicts[READ]                                            → log NOT_FOUND, NotFound
!verdicts[UPDATE]                                          → log DENIED, Denied
archived(entity)                                           → Unavailable(TARGET_ARCHIVED)
                                                           → Allowed
```

  - A missing verdict counts as `false` (`Boolean.TRUE.equals`), as in `LeaguePermissionContext.isAllowed`.

  - Resources: league → `permissionContext.leagueResource(league)`; group → kind `ResourceKinds.GROUP`, id, `{groupId}`; organization → kind `ResourceKinds.ORGANIZATION`, id, `{organizationId}` (D3).
- Produces: `record LeagueLogoUploadContextInputGraphQLDto(Long leagueId)`, `record GroupLogoUploadContextInputGraphQLDto(Long groupId)`, `record OrganizationLogoUploadContextInputGraphQLDto(Long organizationId)`. `UploadContextInputGraphQLDto` appends `leagueLogo`, `groupLogo` and `organizationLogo`.
- Produces (test support, `LogoIntegrationTest`):
  - private `Map<String, Object> requestLogo(HttpGraphQlTester t, String contextLiteral, String mimeType, long size)`. It selects `__typename`, `... on RequestUploadResponse { resourceId }`, `... on InvalidInputError { field code }`, `... on UploadTargetNotFoundError { targetId }`, asserts no top-level errors, and returns the `requestUpload` map.
  - a `@BeforeEach` that calls `fixtures.stubPresign()` and `fixtures.stubObjectPresent()`.
  - `submitInQueueOrder`, copied from Task 3's `ResourceConfirmIntegrationTest`.
  - No test reads an archived organization's logo through `organization(idOrSlug)`, which hides archived orgs (O1).

- [ ] **Step 1: Write the failing tests**

```java
// LogoUploadGuardTest pins order, mapping and the attribute keys, not policy. Build the guard over a REAL
// LeaguePermissionContext(permissionService, leaguePrincipalAttributes, leagueRepository), with those three mocked,
// and stub/capture permissionService.hasPermission(any(PermissionPrincipal.class), anyList()) (DS-M4).
// One @Nested class per purpose:
@Test void missing_isNotFound_noCerbos() { /* verifyNoInteractions(permissionService) */ }
@Test void unreadable_isNotFound() { }
@Test void readableNotAdmin_isDenied() { }
@Test void adminOfArchived_isUnavailableTargetArchived() { /* league ARCHIVED; group GroupStatus.ARCHIVED; org archivedAt = now */ }
@Test void nonAdminOfArchived_isDenied_notUnavailable() { /* C2: action before lifecycle */ }
@Test void adminOfActive_isAllowed() { }
@Test void oneCerbosCall_carriesTheDerivedRoleAttributes() {
  // captor on the List<PermissionActionsOnResource>: size 1, actions {READ, UPDATE};
  // league: kind "league", attrs leagueId, organizationId, leagueVisibility; group: kind "group", attrs groupId;
  // organization: kind "organization", attrs organizationId
}
@Test void otherPurpose_throwsIllegalArgument() { }

// UploadTargetGuardsTest
@Test void oneGuardPerPurpose_builds() { /* six purposes */ }
@ParameterizedTest @EnumSource(UploadPurpose.class) void anyPurposeWithoutGuard_failsStartup_namingIt(UploadPurpose missing) { }

// ResourceConfirmIntegrationTest
@ParameterizedTest @EnumSource(UploadPurpose.class) void everyPurposeHasAGuardInTheRealContext(UploadPurpose purpose) { }

// LogoIntegrationTest: request
@Test void leagueAdmin_leagueLogo_getsUrl_rowIsLeagueOwned() { /* purpose LEAGUE_LOGO, ownerEntityId == leagueId, key starts "league/" */ }
@Test void orgAdmin_notMember_unlistedLeague_setsLogo() { /* PO-4 */ }
@Test void leagueMember_notAdmin_returnsUploadNotPermittedError_noRow() { }
@Test void unknownAndUnreadableTargets_returnIdenticalErrors() {
  // unknown league id vs UNLISTED league (stranger), and unknown group id vs a group the caller is not in:
  // both UploadTargetNotFoundError; the maps are equal apart from targetId (Review Focus 4)
}
@Test void groupMember_notAdmin_returnsUploadNotPermittedError() { }
@Test void groupAdmin_and_orgAdmin_getUrls() { }
@Test void archivedLeague_group_and_organization_returnTargetArchived() { /* field null, code TARGET_ARCHIVED, each */ }
@Test void pdf_and_gif_returnUnsupportedFileType() { }
@Test void over2MiB_returnsFileTooLarge() { /* size 2 * 1024 * 1024 + 1, image/png */ }

// LogoIntegrationTest: confirm and delete
@Test void admin_confirmsLeagueLogo_isPermanent() { }
@Test void adminDemotedAfterRequest_confirm_returnsUploadNotPermittedError_nothingVerified() {
  // real sequence (DS-M6): promote a member of a PUBLIC league; they requestUpload(leagueLogo);
  // the creator runs demoteFromLeagueAdmin (expect DemoteFromLeagueAdminResponse); they confirm →
  // UploadNotPermittedError; status REQUESTED; verify(s3Client, never()).headObject(any(HeadObjectRequest.class))
}
@Test void adminLeftGroupAfterRequest_confirm_returnsUploadTargetNotFoundError() {
  // real sequence: a promoted group admin requests groupLogo, runs leaveGroup(groupId), then confirms →
  // UploadTargetNotFoundError, targetId == groupId; status REQUESTED
}
@Test void nonAdminsPendingRow_confirm_returnsUploadNotPermittedError() { /* seedPendingUpload for a plain member (R3) */ }
@Test void nonMembersPendingRow_confirm_returnsUploadTargetNotFoundError() { /* seedPendingUpload for a non-member of a group */ }
@Test void leagueArchivedAfterRequest_confirm_returnsTargetArchived_rowStaysRequested() { }
@Test void otherAdmin_confirmsSomeoneElsesPendingLogo_returnsResourceNotFoundError() { /* D12 */ }
@Test void twoAdmins_confirmConcurrently_exactlyOneCurrentLogo() throws Exception {
  // DB-M4. Pending A (admin 1) and B (admin 2) for one league, no current logo.
  // gate = GameRowLockGate.forOwnerSlot(..., LEAGUE_LOGO, leagueId); hold(); submit confirm(A); awaitWaiters(1);
  // submit confirm(B); awaitWaiters(2); release(). Both ConfirmUploadResponse, no top-level errors; the only
  // PERMANENT LEAGUE_LOGO row for the league is B; deleteObject(A's key) exactly once.
  // awaitWaiters(2) itself fails if the slot were keyed on the uploader: B would not queue behind the league's slot.
}
@Test void secondAdmin_deletesFirstAdminsLogo() { /* DeleteResourceResponse; row gone; deleteObject(key) after commit */ }
@Test void nonAdminMember_deleteLogo_returnsUploadNotPermittedError_rowStays() { }
@Test void unknownAndUnreadableLogoDeletes_returnIdenticalErrors() {
  // DS-M7: a non-member deletes a group's logo, and deletes an unknown resource id. Both ResourceNotFoundError,
  // no top-level errors; __typename equal, and message equal once the echoed id is replaced with a placeholder
  // (ResourceNotFoundException's message embeds the id). The group's logo row stays.
}
@Test void archivedLeague_admin_removesLogo() {
  // PO-U4-1 default: set a logo, archiveLeague, deleteResource → DeleteResourceResponse; no current logo.
  // (If the PO answers "No": archivedLeague_deleteLogo_returnsTargetArchived_rowStays instead.)
}

// SchemaConventionsTest.UploadSchema
@Test void uploadContextInput_hasTheThreeLogoArms() { /* leagueLogo, groupLogo, organizationLogo; each input's id field is ID! */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.league.shared.service.impl.LogoUploadGuardTest" --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.integration.LogoIntegrationTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" 2>&1 | tee .superpowers/sdd/plan-U4/u4-t4-red.log`. Expected:
  - With `LogoUploadGuard` stubbed to return `Allowed`, the guard-order tests fail.
  - The request tests fail on schema validation, because the arms are missing.
  - `everyPurposeHasAGuard…` fails for the logos.
  - `anyPurposeWithoutGuard_…` fails for the logos (exempt).
  - The confirm, race and delete tests fail on the missing arm (a logo row cannot be requested). The seeded-row confirms fail because the logo purposes have no guard (`IllegalStateException`, top-level error).
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest"`. Expected: PASS. Then run the full suite.
- [ ] **Step 5: Commit** with subject `feat(leagues): logo upload contexts guarded by league, group and organization update`.

### Task 5: `logo` on League, Group, Organization and `Owner` (D9)

**Seat:** `design` for `Owner.logo`, C4 and C6 (`SD:232-239`, review §3.4).

**Files:**
- Create: `J:league/shared/controller/LogoController.java`, `T:league/shared/controller/LogoControllerTest.java`
- Modify the SDL. Each type gets the same field, where `logoResourceId` was:

```graphql
  """
  Current logo, always an ImageResource. Null when no logo is set. Set it with requestUpload (leagueLogo,
  groupLogo or organizationLogo) and confirmUpload; remove it with deleteResource.
  """
  logo: Resource
```

  - `G:league/league.graphqls`, `League`, after `timezone`
  - `G:group/group.graphqls`, `Group`, after `timezone`
  - `G:league/organization.graphqls`, `Organization`, after `description`
  - `G:league-common.graphqls:59-63`, `Owner`, after `slug`, with the doc `"""Current logo. Null when no logo is set."""`
- Test: `T:integration/LogoIntegrationTest.java`, `T:configuration/graphql/SchemaConventionsTest.java` (`LogoSchema`, and `OwnerInterface`'s new test)

**Interfaces:**
- Consumes: `ResourceService.getCurrentByOwners(UploadPurpose, Collection<Long>) → Map<Long, ResourceMetadata>`, and `ConversionService` (ResourceMetadata → `ResourceGraphQLDto`).
- Produces: `@Controller public class LogoController`, constructor `(ResourceService, ConversionService)`, with:
  - `@BatchMapping(typeName = "League", field = "logo") Map<LeagueGraphQLDto, ResourceGraphQLDto> leagueLogo(List<LeagueGraphQLDto>)`
  - `@BatchMapping(typeName = "Group", field = "logo") Map<GroupGraphQLDto, ResourceGraphQLDto> groupLogo(List<GroupGraphQLDto>)`
  - `@BatchMapping(typeName = "Organization", field = "logo") Map<OrganizationGraphQLDto, ResourceGraphQLDto> organizationLogo(List<OrganizationGraphQLDto>)`
  - Each delegates to a private `<T> Map<T, ResourceGraphQLDto> resolveLogos(List<T> dtos, Function<T, Long> id, UploadPurpose purpose)`, shaped like `ResourceController.resolveProfilePictures` (`:143-154`): one call, then a `HashMap` with a `null` value when absent.
- `@Controller`, as its sibling `J:league/shared/controller/InvitationFieldController.java:36`, which also holds only `@BatchMapping`s.

- [ ] **Step 1: Write the failing tests**

```java
// LogoControllerTest (Mockito)
@Test void leagueLogo_oneLookupForTheBatch_nullWhenUnset() {
  // three DTOs ids 1,2,3; getCurrentByOwners(LEAGUE_LOGO, {1,2,3}) returns {1: row}; verify called once;
  // result has three keys, dto1 → converted, dto2/dto3 → null
}
@Test void groupLogo_and_organizationLogo_askTheirOwnPurpose() { }

// SchemaConventionsTest
@Test void leagueGroupOrganizationAndOwnerDeclareLogoAsNullableResource() { /* simplePrint == "Resource" for all four */ }

// LogoIntegrationTest
@Test void admin_setsReplacesAndRemovesLeagueLogo() {
  // set A → league(idOrSlug).logo { __typename id } == ImageResource A; replace with B → logo B, A's row gone,
  // deleteObject(A key); deleteResource(B) → logo null
}
@Test void secondAdmin_replacesFirstAdminsLogo() { /* review §5 */ }
@Test void groupLogo_and_organizationLogo_resolve() { }
@Test void ownerLogo_resolvesThroughInviteLinkOwner() {
  // createInviteLink(input: { owner: { leagueId } }) { ... on CreateInviteLinkResponse { inviteLink { owner { logo { id } } } } } == A
}
@Test void archivedLeague_keepsShowingItsLogo() { /* through league(idOrSlug), never organization(idOrSlug) (O1) */ }
@Test void logo_nullWhenUnset() { }
// The two logo races (Review Focus 2), with submitInQueueOrder on forOwnerSlot(LEAGUE_LOGO, leagueId). Current logo P
// (admin 1), pending A (admin 2). Each ends by reading league.logo { id } == A.
@Test void logoReplaceQueuedFirst_removeIsResourceNotFound_newIsCurrent() throws Exception {
  // first = admin 2 confirm(A), second = admin 1 deleteResource(P) → ["ConfirmUploadResponse", "ResourceNotFoundError"]
}
@Test void logoRemoveQueuedFirst_removeSucceeds_replaceStillPromotes() throws Exception {
  // first = admin 1 deleteResource(P), second = admin 2 confirm(A) → ["DeleteResourceResponse", "ConfirmUploadResponse"]
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.league.shared.controller.LogoControllerTest" --tests "com.wilton.playground.integration.LogoIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" 2>&1 | tee .superpowers/sdd/plan-U4/u4-t5-red.log`. Expected:
  - With `LogoController` stubbed to return an empty map, `LogoControllerTest` fails.
  - The schema test fails (no `logo`).
  - The integration queries fail validation.
  - The two logo races are guards after Task 3 apart from their final `logo` read: they fail only on validation.
- [ ] **Step 3: Implement** the Files list and Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.InvitationOwnerIntegrationTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS, including `everyDefaultResolvedAbstractTypeResolvesEachMember`. Then run the full suite.
- [ ] **Step 5: Commit** with subject `feat(leagues): League, Group, Organization and Owner logo resolved by owner (N7)`.

### Task 6: U4 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-U4/u4-all.log`. Expected: all pass, including `ModularityTests`, `SchemaConventionsTest` and every Cerbos-backed suite. Record the total and the passed count.
- [ ] **Step 4: Scope checks.** Each must hold:
  - `git diff main --stat -- cerbos/policies src/main/java/com/wilton/playground/core src/main/java/com/wilton/playground/notification src/main/java/com/wilton/playground/configuration` is empty.
  - `git diff main -- src/main/java/com/wilton/playground/resource/package-info.java build.gradle.kts` is empty.
  - `grep -rni "logoResourceId\|logo_resource_id" src/main` has no hits. (`src/test` keeps two tests that pin the absence: `LogoIntegrationTest`, `SchemaConventionsTest`.)
  - `grep -rn "isLogo" src` has no hits.
  - `grep -rn "new InvalidInputException(null" src/main` has no hits (D5, O4).
  - `grep -n "USER_PROFILE_PICTURE" src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java` has no hits (D6).
  - `grep -rn "isolation\s*=" src/main` has no hits.
- [ ] **Step 5: Phase 4 greps** (`VER`). No new hits for `System\.out\.print` or `password\s*=\s*"\|sk-\|api_key`. New `e\.getMessage()` hits appear only in `ResourceController` on the resource module's own exceptions.
- [ ] **Step 6: Phase 5 diff review** (`git diff --stat main...`). Checklist:
  - Every guard denial is logged once, and the archived answer is not.
  - No S3 call precedes `authorizeTarget` in `confirmUpload`.
  - `deleteResource` loads PERMANENT rows only, takes the slot after authorization and before the delete, and re-checks with `existsById` (with D8's "Must query" comment).
  - No path takes a slot and then a pending row; `lockOwnerSlot`'s Javadoc says so.
  - `deleteForOwningModule`'s Javadoc says "multi-file purposes only".
  - The profile-picture guard logs its denial.
  - The `LogoController` maps are `HashMap`s.
  - No wildcard imports, and no new `@Query`.
- [ ] **Step 7: PR description.** It contains:
  - the VERIFICATION REPORT
  - **Dev DB:** V1 was edited in place (three `logo_resource_id` columns dropped). Drop and recreate the dev database before running this branch, in every worktree that shares `localhost:5432/playground`.
  - The amendment: 0104 N7 is amended (logo through the upload API; `logoResourceId` removed; review S10), and B7 Task 3 is superseded. No `.claudedoc` links.
  - The D13 client-visible changes table, with "the client selects none of them".
  - D4, D6 and D7, one line each.
  - D8 in these words: "Only confirmed files can be deleted. A pending row can't be deleted safely: with the owner slot it deadlocks against its confirm (40P01); without it, as on `main` today, the delete waits on the confirm's row lock and then removes the file the confirm just promoted, leaving no current file. Confirmed-only fixes both."
  - The PO-U4-1 to PO-U4-3 defaults taken, and that logo replace inherits PO-U3-4.
  - **Accepted residuals:** an in-flight confirm or delete can change a logo just after its owner is archived (D4); `deleteForOwningModule` takes no slot (multi-file purposes only, D8); `downloadUrl` is one lookup per logo (D9).
  - **Flagged, not fixed:** O1–O4: the archived-org lookup (O1), `update*` on archived entities (O2), the unconsulted `resource_metadata` `delete` rule (O3), and the advice NPE (O4).
- Mark ready only when the report says READY.

---

## W-U4: Client PR

**Goal:** Commit the U4 schema. The client has no league, group or organization UI, never selects `logoResourceId`, `logo` or `Owner`, and sends no logo context, so W-U4 is a schema sync. It adds the one contract test the U4 union change leaves uncovered (`deleteResource`'s selection). The logo UI is a later PR (C4+).

**Merge order (not lockstep):**
1. U4 reaches READY (Task 6) and merges.
2. Pull `../playground-backend` to `main`. Per the local-only rule, that is the "deployed" gate (C10).
3. Run W-U4.

The unmodified client keeps working while it waits (table below).

**What U4 does to the unmodified client:**

| Backend change | Breaks the client? | Evidence | W-U4 action |
|---|---|---|---|
| `logoResourceId` removed from types and inputs | No. It is never selected or sent | `grep -rn logoResourceId W:src W:__tests__ W:tests`: no hits | W1 (sync) |
| `logo` on four types; three context arms | No. Additive and unselected | as above | W1 (sync) |
| `ConfirmUploadResult` / `DeleteResourceResult` gain members | No. `errorFragment` (`... on Error { message }`) covers them, and they are unreachable for the viewer's own profile picture | `W:src/app/[locale]/upload/actions.ts:160-190, 245-271` | W1 adds the `deleteResource` contract test |
| A non-owner's `deleteResource` becomes `UploadNotPermittedError` (was top-level FORBIDDEN) | No. The client only deletes the viewer's own current picture | `W:src/components/profile/profile-avatar.tsx:152` | none |
| `deleteResource` on an unconfirmed row becomes not-found | No. The client never deletes a pending upload (W-U3 removed the delete-after-confirm) | same | none |
| `TARGET_*` refusals come from another exception | No. The wire shape is unchanged | U4 Task 2 Step 4 | none |

### Task W1: Sync the schema; validate the `deleteResource` selection

Load `json-to-graphql-query-guidelines` before touching the selection test.

**Files:**
- Modify: `W:schema.graphqls` (generated)
- Modify: `W:__tests__/[locale]/upload/actions.test.ts`, in the `deleteResource` describe (`:586-636`)

- [ ] **Step 1: Write the failing test**

```ts
// __tests__/[locale]/upload/actions.test.ts, describe("deleteResource")
it("selects a deleteResource document valid against the committed schema", async () => {
  // capture the authMutate argument as the other "selects …" tests do; expect(validateOperation("mutation", selection)).toEqual([])
});
```

- [ ] **Step 2: Run it before syncing.** Run: `npm test -- --run "__tests__/[locale]/upload/actions.test.ts" 2>&1 | tee /tmp/wu4-w1-red.txt`. Expected: it passes against the pre-U4 schema, so it is a *guard*, recorded as such. It exists to catch a later union change that breaks the selection.
- [ ] **Step 3: Sync.**
  1. Check that `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty, and that `git -C ../playground-backend rev-parse HEAD` equals `origin/main` after the U4 merge.
  2. Run `npm run schema:sync`.
  3. The schema diff must show only U4: `grep -c logoResourceId schema.graphqls` is 0; `grep -c "leagueLogo: LeagueLogoUploadContextInput" schema.graphqls` is 1; `grep -c "logo: Resource" schema.graphqls` is 4.
  4. Commit `schema.graphqls` and the test together. `schema-contract.ts` validates against `HEAD:schema.graphqls`, so the commit comes before Step 4.
- [ ] **Step 4: Run** `npm test 2>&1 | tee /tmp/wu4-w1-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wu4-w1-tsc.txt`. Expected: all pass. Every upload selection is re-validated against the U4 schema (`actions.test.ts:104, 147, 641` and the new test).
- [ ] **Step 5: Commit** (with Step 3's files) with subject `chore(schema): sync schema.graphqls with backend after U4`.

### Task W2: W-U4 ready gate

- [ ] **Step 1:** `npm run lint`, `npm run build`. Expected: pass.
- [ ] **Step 2:** `npx playwright test 2>&1 | tee /tmp/wu4-pw.txt` (bare, all three browsers, once before ready). Expected: all pass.
- [ ] **Step 3:** `git diff main --stat` shows only `schema.graphqls` and `actions.test.ts`.
- [ ] **Step 4: PR description.** It says the schema was generated from backend `main` after U4 merged. It lists the D13 changes with "no client code selects them", and notes that the logo UI is a later PR. No `.claudedoc` links; it ends with the Claude Code line.

---

## Later PRs

- **Logo UI** (client, with the league and group screens, C4+, D14):
  - select `logo { downloadUrl }`; `downloadUrl` is on the `Resource` interface, so no `... on ImageResource` fragment is needed unless the UI wants `width`, `height` or `thumbnailUrl` (DS-M11)
  - map `TARGET_ARCHIVED` and `UploadNotPermittedError` to copy
  - treat `ResourceNotFoundError` on remove as "already changed" and refetch `logo` (DB-M7)
- **Resource chores:**
  - batch `ImageResource.downloadUrl` (a `@BatchMapping` over `findByIdInAndResourceStatus`, or presign from the key and MIME type the batch already read), before the logo UI ships a list view (D9, DB-M2, DS-M12)
  - expose a neutral display name for single-purpose files (`logo.png`) instead of the uploader's filename (DS-M13)
- **Cerbos chore:** remove `resource_metadata`'s unconsulted `delete` action and its test case (O3).
- **League chore** (both reviews: keep out of U4):
  - enforce the archived write-freeze in `updateLeague`, `updateGroup` and `updateOrganization`, with lifecycle members on their result unions and client copy (O2)
  - align `OrganizationService.resolveByIdOrSlug` with the SDL's "archived orgs remain resolvable", with a client check of the organization pages (O1)
  - move the group and organization Cerbos attribute builders onto `LeaguePermissionContext` (D3)
- **Common chore:** make `GraphQLExceptionAdvice.handleInvalidInputException` null-safe (O4).
- **Before anything is deployed:** the U3 items (bucket CORS and policy, the manual 403/412 check).
- **Later:** EXIF stripping for single-purpose JPEGs; `deleteAllForOwner` if League, Group or Organization are ever hard-deleted (research §4); the graphql-best-practice skill update.

## Self-review notes

- **Spec coverage** (review §5 U4, §3.4, §4.3, §4.8; plan-U3 Later; plan-U2 D6 and follow-ups; research §4):
  - logo purposes: they already exist (U2)
  - league-module guards, read → update → not archived → Task 4 (D3, D4)
  - every purpose has a guard; the exemption and `isLogo` removed → Task 4 (D10)
  - `UploadTargetNotFoundError` / `UploadNotPermittedError` on `ConfirmUploadResult` → Task 2; `UploadNotPermittedError` on `DeleteResourceResult` → Task 3 (U2 D6). `UploadTargetNotFoundError` is deliberately not on delete (D7)
  - `TARGET_ARCHIVED` at request and confirm, never as a null-field `InvalidInputException` → Tasks 2 and 4 (D4, D5); removal on an archived owner allowed → Tasks 3 and 4 (PO-U4-1 default)
  - `confirmUpload` reads `confirmedGenerically()` → Task 2 (D6)
  - a guarded, purpose-restricted `deleteResource` for single purposes, with the slot first → Task 3 (D7, D8; U3 D7 residual)
  - `League/Group/Organization.logo` + `Owner.logo` through `@BatchMapping` and `getCurrentByOwners` → Task 5 (D9)
  - `logoResourceId` removed from inputs, outputs, columns, entities, DTOs and converters → Task 1 (D1)
  - league `allowedDependencies` → Task 4
  - partial unique index: present since U3 (no V1 index edit)
  - N7 amendment, the narrowed C5 line, the gql-12 pointer, and the B7 plan's header note and per-line markers, with ruling R0 quoted inline → done before this plan
- **Plan reviews:** DS-I1 (PO-U4-1 reworded; set and replace moved to spec in D4), DS-I2 (profile-picture guard `Denied`, D7, Task 3), DS-I3 (C5 line), DS-I4 and DB-I1 (fixed-order races, double remove, RED corrected, Tasks 3 and 5), DB-I2 (D8, the `deleteResource` Javadoc, D13, Task 6) are applied. Every Minor is applied except R1–R3.
- **Review §5 U4 tests:**
  - admin sets, replaces and removes → T5
  - a second admin replaces the first admin's logo → T5
  - non-admin → `UploadNotPermittedError` → T4
  - non-member of a group → `UploadTargetNotFoundError` → T4
  - archived refused (request and confirm) → T4; archived removal allowed → T4
  - PDF rejected → T4
  - two admins confirming at once (DB-M4) → T4
  - org admin → T4 (PO-4)
  - SDL snapshot with no `logoResourceId` → T1
  - `ModularityTests` → T4, T5
- **Brief's "decide and record":**
  - remove = `deleteResource` (D2)
  - one `@BatchMapping` per concrete type serves `Owner` (D9)
  - archived: refused at request and confirm, removable at delete (D4, D5, D7, PO-U4-1)
  - confirm re-runs the guard (D6)
  - breaking changes (D13)
  - `isLogo` deleted (D10)
  - no Cerbos change (verified)
  - the brief's `:49` citation corrected (Verified facts)
- **Review Focus:** each of the five lines names a test, in T3, T4 or T5.
- **Races:** every concurrency test runs one fixed queue order through `submitInQueueOrder`; none accepts either winner, and none relies on reruns.
- **C6 per commit:** holds at the PR boundary only (O6). After Task 2, `ConfirmUploadResult`'s new members are unproducible until Task 4.
- **Type consistency:** defined once and reused by name:
  - `UploadTargetUnavailableException(code).getCode()`
  - `ResourceServiceImpl.{authorizeTarget, lockPending}` (request and confirm); `deleteResource`'s own switch (D7)
  - `ResourceController.targetUnavailable` (request and confirm only)
  - `UserProfilePictureUploadGuard` → `Denied` for another user
  - `LogoUploadGuard.TARGET_ARCHIVED`, one `isAllowedMany` call
  - `{League,Group,Organization}LogoUploadContextInputGraphQLDto`
  - `LogoController.{leagueLogo, groupLogo, organizationLogo, resolveLogos}`
  - the six request-record signatures (Task 1)
  - `LogoIntegrationTest.requestLogo`, `submitInQueueOrder` (Task 3, copied in Task 4)
  - unions: `ConfirmUploadResult` += 3 (Task 2); `DeleteResourceResult` += `UploadNotPermittedError` only (Task 3)
- **Commit greenness:**
  - T1 drops the column, the entity field and the SDL together.
  - T2 and T3 change only generic paths. Profile-picture behaviour is pinned by the existing suites, except the migrated FORBIDDEN test (now `UploadNotPermittedError`) and the guard's migrated `otherId` test.
  - T4 adds the guard in the same commit that removes the exemption, so the context always starts.
  - T5 is additive.
  - W1 commits the schema before running the contract tests.
- **Proportion:** code appears only where order or copy decides behaviour: the guard order, the SDL, and the union lines. Everything else is a signature or a test name.
