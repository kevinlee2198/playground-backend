# 0104 Backend B7 + B8 (League/Group Surface, Calendar Feeds) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the league/group GraphQL surface the future league UI needs (B7: parent-scoped lookups, object refs, invitation listings and `Owner`, structured recurrence) and server-computed, feed-scoped calendar URLs (B8).

**Architecture:** Schema-first changes in the league module's `.graphqls` files, backed by `@SchemaMapping` / `@BatchMapping` resolvers that call `@Transactional(readOnly = true)` services (never repositories). Read gating reuses B1–B3's `LeagueService.readableLeagueIds` / `GroupService.findReadableByIds` and `LeaguePermissionContext.isAllowedMany`. Recurrence input is mapped to the existing `RruleSubset` and stored as an RRULE string (no migration). Calendar feeds carry `v1.<userId>.<HMAC>` tokens keyed on the existing per-user `icalToken`.

**Tech Stack:** Java 25, Spring Boot 4 / Spring GraphQL, Spring Data JPA (keyset `Window`), Spring Modulith, Cerbos, PostgreSQL 18 (Flyway V1 edited in place), JUnit 5 + Mockito + AssertJ, Testcontainers.

**Spec:** `/home/kevinlee/workspace/playground/playground-backend/.claudedoc/0104-api-client-alignment/design.md` (ratified; §2 C1–C12, §3 I3/I5/I7/I8/N7, §3a, §4 B7/B8 rows, policy table, ready gate).

> **Amended in U4 (0105 upload hardening, 2026-11-09):** every `logo`, `logoResourceId` and `findPermanentByIds` reference in this plan is superseded by 0105 U4 (0104 design N7 amendment), under ruling R0 (B7, user): "adjust the existing file upload API". `logo` and `Owner.logo` are out of B7; logos become upload contexts resolved by owner. The lines are marked "[superseded by U4]".

Path shorthands as in the design: `J:` = `src/main/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `T:` = `src/test/java/com/wilton/playground/`. Line numbers were checked on 2026-10-21 against the backend working tree **before** B1–B6; B1–B3 rewrite parts of `LeagueController`, `GroupController`, `InvitationServiceImpl` and `invitation.yaml`, so locate code by method name when a line range has moved.

## Global Constraints

- Backend `CLAUDE.md` rules: `@Autowired` on every bean constructor; no `*` imports and no inline fully-qualified names; edit files only with Edit/Write (never `sed -i`, heredocs, inline scripts); `Collectors.toMap` never with possibly-null values (use `HashMap` + loop); no `Optional` fields/params; prefer derived queries, `@Query` only when a derived query cannot express it; no `@RequestScope`.
- Schema changes edit `src/main/resources/db/migration/V1__initial_schema.sql` in place (no V2). Every PR that edits V1 states in its description: "Dev DB must be dropped and recreated before deploy (Flyway checksum)." (design I11 step 7, §4). **B7 edits V1; B8 does not.**
- C1: no new mutations in B7/B8; any new `@MutationMapping` would need `@PreAuthorize("isAuthenticated()")`.
- C2: read gate before action check before lifecycle before validation before write. Typed errors echo only caller-supplied or already-readable ids. Mutation-path denials log once at WARN; advisory/read denials are not logged; iCal denials log at INFO (userId + feed kind only). Never log tokens, MACs or invitation emails.
- C3: no cached stable-key DataLoader reachable from a subscription. `@BatchMapping` keys must have identity equality when the type is reachable from `notificationEvents` / `gameEvents` payloads.
- C4: every field typed `League`, `Group` or `Owner` resolves through `LeagueService.readableLeagueIds` (or `findReadableByIds` built on it) / `GroupService.findReadableByIds`, and is listed in B2's gated-resolver allowlist test.
- C5 / N7: outputs expose objects (`logo: Resource`, `owner: Owner`), inputs keep `xxxId: ID`. Java-only carrier ids stay on DTOs but are not declared in SDL (C8). [superseded by U4 for `logo`: no `logoResourceId` input or carrier]
- C6: gated/optional outputs are nullable with "Null when …" docs; connections are `!` and return empty (never post-filtered) on deny.
- C7: child aggregates only via parent (`League.season(id)`, `League.team(id)`, `Group.series(id)`); no `node(id)`, no top-level child lookups.
- C8: shared `interface Owner implements Node { id name slug logo }` [superseded by U4: B7 ships `{ id name slug }`; `logo` joins in U4] implemented by League and Group; enums use full words (`DayOfWeek.MONDAY`); `Result` suffix only for mutation result unions; GraphQL-backing Java DTOs use the `GraphQLDto` suffix (error records keep the existing un-suffixed `*Error` names).
- C9: B3's default `ClassNameTypeResolver` (simple name minus `GraphQLDto`) resolves every `*Result` union, `Error`/`AuthorizationError` and `Owner` — do not add per-type registrations.
- C11: write the listed tests first and watch them fail. Policy behaviour = `@SpringBootTest` cases extending `T:integration/AbstractIntegrationTest` (real Cerbos); controller error branches = `@GraphQlTest` extending `T:common/graphql/AbstractGraphQlTest` with `@MockitoBean`; pure logic = JUnit 5 + Mockito (`MockitoAnnotations.openMocks`, manual constructor injection, `@Nested`, AssertJ); repository queries = `@DataJpaTest` extending `T:common/repository/AbstractDataJpaTest`; module edges = `ModularityTests.verifyModularity`.
- C12 placement: `Owner`, `CalendarFeed` → `G:league-common.graphqls`; `InviteTokenKind`, `EmailInvitationsUnavailableError` → `G:invite/invitation.graphqls`; `DayOfWeek`, `RecurrenceEndInput`, `WeeklyRecurrence(Input)`, `RecurrenceField`, `RecurrenceInvalidError` → `G:group/game-series.graphqls`.
- Cerbos: every rule uses `derivedRoles:` alone or `roles:` alone, never both; each new action gets allow and deny integration cases.
- Recurrence caps (I7, verbatim): `intervalWeeks` 1 or 2; `count ≤ 260`; `untilDate` is a group-timezone local date ≤ 5 years out (relative to dtstart, as `RruleValidator.MAX_UNTIL_YEARS`); upcoming occurrences ≤ 100 (`WeeklyRruleExpander.MAX_OCCURRENCES_PER_CALL`, unchanged). `recurrence: null` on update → `RecurrenceInvalidError(field: INTERVAL_WEEKS, code: "REQUIRED")`.
- I8 token format (verbatim): `v1.<userId>.<HMAC(serverKey, userId|kind|ownerId|icalToken)>`, HmacSHA256, MAC base64url without padding, compared with `MessageDigest.isEqual`. **Keyring per version prefix (PO, Q7):** the server key is selected by the token's version prefix (`v1.` → key `v1`), so a future key rotation ships as `v2.` without breaking existing `v1` feeds. Property `playground.ical.feed-hmac-keys` (a map `version → key`, e.g. `v1: …`; prod env `PLAYGROUND_ICAL_FEEDHMACKEYS_V1`); no default in `application.yaml`; startup fails if the map is empty, a version name is not `v<positive int>`, or any key is shorter than 32 bytes. New tokens are signed with the highest configured version; any configured version verifies.
- **Base URL (PO, D):** `playground.api-base-url`, a sibling of the existing `playground.web-base-url`. Values: `application-local.yaml` `http://localhost:8080`, `application-dev.yaml` `https://api.dev.sports-playground.fyi`, `application-prod.yaml` `https://api.sports-playground.fyi`. **No default in `application.yaml`** (startup fails if unset; deliberately unlike `web-base-url`). Never derived from request headers. Feed responses keep `Cache-Control: no-store, private`.
- **Calendar UI precondition (nginx):** the playground-infra nginx access log currently records full request URLs including `?token=`. The fix is a separate playground-infra PR. **The calendar UI ships only after the infra log-format fix is deployed** (alongside the existing hard gate: no copyable personal URL before B8 is live).
- Commit style (repo log): `feat(leagues): …`, `fix(leagues): …`, `refactor(leagues): …`, `docs(leagues): …`, `test(leagues): …`, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Branches: `0104-api-alignment/b7-league-group-surface`, `0104-api-alignment/b8-calendar-feeds`.

## Review Focus

1. **Admin listing selects `invitedBy` / `invitee` / `createdBy`** — today `Invitation.invitee/invitedBy/acceptedBy` and `InviteLink.createdBy/revokedBy` have no resolvers (DTOs carry only `*UserId`), so the non-null `invitedBy: User!` / `createdBy: User!` null-bubble the whole edge. An admin expects the listing to render names. Pinned in B7 Task 4 (`invitationUserFields_resolve`).
2. **`notificationEvents` push after accept still shows `owner: null`** — `InvitationGraphQLDto` / `InviteLinkGraphQLDto` are records (value equality), so a `@BatchMapping` on `owner` would cache across pushes on one subscription (C3). Expect re-resolution per push. Pinned in B7 Task 4 (`invitationDtos_haveIdentityEquality`).
3. **"Pending" tab shows rows reading `EXPIRED`** — a `SENT` row past `expiresAt` reads as `EXPIRED` (`InvitationToInvitationGraphQLDto`) until the hourly sweep, so `invitations(status: SENT)` would mix them in. Expect overdue rows excluded from the `SENT` listing. Pinned in B7 Task 5 (`sentListing_excludesOverdueRows`).
4. **`untilDate` before dtstart's local date** — today's validator accepts it, producing a series with zero occurrences. Expect `RecurrenceInvalidError(UNTIL_DATE, "BEFORE_DTSTART")`. Pinned in B7 Task 8 (`untilBeforeDtstart_rejected`).
5. **Logo id pointing at an unconfirmed (`REQUESTED`) or deleted resource** — `logoResourceId` is stored unchecked. Expect `logo: null`, no error. Pinned in B7 Task 3 (`logo_nullForUnconfirmedOrMissingResource`). **Superseded (2026-11-09):** Task 3 moved to 0105 U4, which removes `logoResourceId`, so this input no longer exists.

---

## PR B7

**Branch:** `0104-api-alignment/b7-league-group-surface`
**Depends on:** B3 merged (runs in parallel with B5/B6). Assumes B1–B3 as designed.
**Edits V1:** yes → PR description carries the dev-DB reset note.

**Precondition (hotfix on backend `main`, ahead of B1; review #1):** the batched `PermissionServiceImpl.hasPermission(PermissionPrincipal, List<PermissionActionsOnResource>)` (`J:common/security/service/impl/PermissionServiceImpl.java:73-106`) copies `permissionPrincipal.getAttributes()` onto the Cerbos `Principal`, as the single-resource overload does (`:45-48`). Without it every derived role that reads `request.principal.attr.*` (`league_admin`, `league_member`, `group_admin`) fails closed in batch calls, and the B7 listings and `owner` gate return empty/null. **B7 tests must not mock `LeaguePermissionContext`, `PermissionService` or `LeagueService` for these paths:** the Task 4 and Task 5 integration cases run through real `isAllowedMany` → `hasPermission(List)` → Cerbos, and at least one allow case per gate derives its role only from `leagueRoles` / `groupRoles` (a member promoted with `promoteToLeagueAdmin`/`promoteToGroupAdmin` or a plain MEMBER, never the creator or an org admin alone), so a regression of the hotfix fails them.

**Consumes from B1–B3 (exact names; adjust only if the merged code differs, and record the difference in the PR):**
- B2's memo invalidation after the caller's own membership writes (review #2): `acceptInvitation`, `redeemInviteLink`, leave league/group and self-targeted role changes call `principal.attributes().clear()` at the end of the service method, so resolvers in the same mutation response (`AcceptInvitationResponse.invitation.owner`, `RedeemInviteLinkResponse.inviteLink.owner`) gate on post-write roles. B7 Task 4 relies on this for both accept and redeem.
- `LeagueService.readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal): Set<Long>` (`@Transactional(readOnly = true)`, memoised in `principal.attributes()`), and `LeagueService.findReadableByIds(Collection<Long>, PlaygroundPrincipal): List<League>` reimplemented on it (B2).
- `GroupService.findReadableByIds(Collection<Long>, PlaygroundPrincipal): Map<Long, Group>` (existing, `J:league/casual/service/GroupService.java:53`).
- `LeaguePermissionContext.isAllowedMany(PlaygroundPrincipal, List<PermissionActionsOnResource>): Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>>` — non-throwing batch sibling of `isAllowed` (B1; return type mirrors `PermissionService.hasPermission` list overload, `J:common/security/service/PermissionService.java:31-32`).
- B3's C9 default type resolver (`ClassNameTypeResolver` via `GraphQlSourceBuilderCustomizer.defaultTypeResolver`) — `ResultUnionTypeResolverConfiguration` no longer exists.
- `SchemaConventionsTest` at `T:configuration/graphql/SchemaConventionsTest.java` (package `com.wilton.playground.configuration.graphql`; B1–B3 create it there) with its `Result`-suffix allowlist and its "every union/interface resolves for a known DTO" table; B2's C4 gated-resolver allowlist test.
- B3's `AuthorizationError` / `Insufficient*RoleError` (`implements Error & AuthorizationError`) — unchanged by B7; `InvalidInputError`/`InvalidInputException` — **not** used for recurrence (I7 has its own typed error).
- B2's N4 `resolveInvite` (enriched preview, null for non-actionable tokens) and its `@BatchMapping(typeName = "InvitePreview")` user fields.
- `T:league/competition/repository/LeagueTeamRepositoryTest.java` (created by B1.2; B7 extends it).

### Task 1: Rename `CreateScheduledGameRowResult` → `CreateScheduledGameRowOutcome`

**Files:**
- Modify: `G:league/schedule.graphqls:122,130` (field type and type name)
- Rename: `J:league/competition/controller/dto/CreateScheduledGameRowResultGraphQLDto.java` → `CreateScheduledGameRowOutcomeGraphQLDto.java` (same components `int rowIndex, CreateScheduledGameResult result`)
- Modify: `J:league/competition/controller/dto/CreateScheduledGamesBatchResponseGraphQLDto.java:5`, `J:league/competition/controller/LeagueScheduleController.java:19,104-125` (`toRowResult` return type)
- Modify: `T:configuration/graphql/SchemaConventionsTest.java` (B3) — remove `CreateScheduledGameRowResult` from the `Result`-suffix allowlist if B3 added it there temporarily

**Interfaces:**
- Produces: GraphQL `type CreateScheduledGameRowOutcome { rowIndex: Int!  result: CreateScheduledGameResult! }`; Java `CreateScheduledGameRowOutcomeGraphQLDto`.

- [ ] **Step 1: Write the failing check.** In `SchemaConventionsTest`, the allowlist is exactly `Set.of("GameResult", "SendGameInvitationItemResult")` and a new assertion `assertThat(schema.getObjectType("CreateScheduledGameRowOutcome")).isNotNull()`.
- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"` — expect FAIL (`CreateScheduledGameRowResult` ends in `Result` / outcome type missing).
- [ ] **Step 3: Rename** the SDL type and its reference, the DTO record, and its two usages.
- [ ] **Step 4: Run** the same test plus `./gradlew test --tests "*LeagueSchedule*"` — expect PASS.
- [ ] **Step 5: Commit** `refactor(leagues): rename CreateScheduledGameRowResult to CreateScheduledGameRowOutcome (C8)`.

### Task 2: I3 — parent-scoped lookups `League.season(id)`, `League.team(id)`, `Group.series(id)`

**Files:**
- Modify: `J:league/competition/repository/SeasonRepository.java` (add derived method)
- Modify: `J:league/competition/repository/LeagueTeamRepository.java` (add `@Query` method)
- Modify: `J:league/casual/repository/GameSeriesRepository.java` (add derived method)
- Modify: `J:league/competition/service/SeasonService.java` + `impl/SeasonServiceImpl.java`; `J:league/competition/service/LeagueTeamService.java` + `impl/LeagueTeamServiceImpl.java`; `J:league/casual/service/GameSeriesService.java` + `impl/GameSeriesServiceImpl.java`
- Modify: `J:league/competition/controller/SeasonController.java` (field resolvers section, after `leagueSeasons` ~`:160`), `J:league/competition/controller/LeagueTeamController.java` (after `leagueTeams` ~`:202`), `J:league/casual/controller/GameSeriesController.java` (field resolvers section ~`:190`)
- Modify: `G:league/season.graphqls` (new `extend type League`), `G:league/league-team.graphqls:72-79` (add `team` to the existing `extend type League`), `G:group/game-series.graphqls:1-6` (header) and `:83-101` (add `series` to `extend type Group`)
- Test: `T:league/competition/repository/SeasonRepositoryTest.java` (new), `T:league/competition/repository/LeagueTeamRepositoryTest.java` (extend; created by B1.2), `T:league/casual/repository/GameSeriesRepositoryTest.java` (extend), `T:integration/ParentScopedLookupIntegrationTest.java` (new)

**Interfaces:**
- Produces:
  - `Optional<Season> SeasonRepository.findByIdAndLeagueId(Long id, Long leagueId)`
  - `Optional<GameSeries> GameSeriesRepository.findByIdAndGroupId(Long id, Long groupId)`
  - `Optional<LeagueTeam> LeagueTeamRepository.findInLeague(Long teamId, Long leagueId)` with `@Query("select lt from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id = :teamId and s.leagueId = :leagueId")` — `@Query` is justified: `LeagueTeam.seasonId` is a plain column with no association.
  - `Optional<Season> SeasonService.findInLeague(Long seasonId, Long leagueId)`, `Optional<LeagueTeam> LeagueTeamService.findInLeague(Long teamId, Long leagueId)`, `Optional<GameSeries> GameSeriesService.findInGroup(Long seriesId, Long groupId)` — each `@Transactional(readOnly = true)`, no Cerbos call (parent gate is inherited, C7).
  - Resolvers: `@SchemaMapping(typeName = "League", field = "season") SeasonGraphQLDto leagueSeason(LeagueGraphQLDto source, @Argument Long id)`; `@SchemaMapping(typeName = "League", field = "team") LeagueTeamGraphQLDto leagueTeam(LeagueGraphQLDto source, @Argument Long id)`; `@SchemaMapping(typeName = "Group", field = "series") GameSeriesGraphQLDto groupSeries(GroupGraphQLDto source, @Argument Long id)` — `@SchemaMapping` because they bind `@Argument`; return `null` on empty.

- [ ] **Step 1: Write failing repository tests** (`@DataJpaTest`, private SQL/entity insert helpers in the style of `GameResultRepositoryTest`):
  - `SeasonRepositoryTest.FindByIdAndLeagueId.returnsSeasonOfThatLeague` / `returnsEmptyForAnotherLeaguesSeason` / `returnsEmptyForUnknownId`.
  - New `@Nested` in the existing `LeagueTeamRepositoryTest` (reuse its fixtures): `FindInLeague.returnsTeamFromAnySeasonOfTheLeague` (two seasons, team in the older one) / `returnsArchivedTeam` (`archivedAt` set — history links still resolve) / `returnsEmptyForTeamInAnotherLeague` / `returnsEmptyForUnknownId`.
  - `GameSeriesRepositoryTest.FindByIdAndGroupId.returnsSeriesOfThatGroup` / `returnsEmptyForAnotherGroupsSeries`.
- [ ] **Step 2: Run** `./gradlew test --tests "*SeasonRepositoryTest" --tests "*LeagueTeamRepositoryTest" --tests "*GameSeriesRepositoryTest"` — expect FAIL (methods undefined, compile error).
- [ ] **Step 3: Add the three repository methods.**
- [ ] **Step 4: Run** the same command — expect PASS.
- [ ] **Step 5: Write failing integration tests** `ParentScopedLookupIntegrationTest` (create org/league/season/team and group/series via mutations, as `LeagueIntegrationTest` / `GameSeriesIntegrationTest` do):
  - `leagueSeason_happyPath`: `league(idOrSlug){ season(id: S){ id name } }` → `season.id == S`.
  - `leagueSeason_otherLeaguesSeason_isNull` and `leagueSeason_unknownId_isNull`.
  - `leagueTeam_happyPath`, `leagueTeam_teamOfAnotherLeague_isNull`, `leagueTeam_unknownId_isNull`.
  - `groupSeries_happyPath`, `groupSeries_otherGroupsSeries_isNull` (admin of both groups), `groupSeries_unknownId_isNull`.
  - `unlistedLeague_stranger_cannotReachSeason`: stranger's `league(idOrSlug)` is null, so `season` is unreachable (pins inheritance of the entry-point gate).
- [ ] **Step 6: Run** `./gradlew test --tests "com.wilton.playground.integration.ParentScopedLookupIntegrationTest"` — expect FAIL (`FieldUndefined: season`).
- [ ] **Step 7: Add SDL** (C12 files above):
  ```graphql
  extend type League {
    """Season of THIS league. Null if unknown or in another league."""
    season(id: ID!): Season
  }
  # in the existing extend type League of league-team.graphqls:
    """Team in any season of THIS league. Null otherwise."""
    team(id: ID!): LeagueTeam
  # in extend type Group of game-series.graphqls:
    """Series of THIS group. Null if unknown or in another group."""
    series(id: ID!): GameSeries
  ```
  Rewrite the `game-series.graphqls` header (lines 1-6) to: reach a series via `Group.series(id)`, `Group.gameSeries`, `Game.sourceSeries` or occurrences; never top-level.
- [ ] **Step 8: Add the three service methods and three resolvers** (services delegate to the repository methods; resolvers call services only, never repositories; leave the existing `LeagueTeamController.leagueTeams` `seasonRepository.findById` as is per design).
- [ ] **Step 9: Run** the integration test and `./gradlew test --tests "*SeasonController*" --tests "*LeagueTeamController*" --tests "*GameSeriesController*"` — expect PASS.
- [ ] **Step 10: Commit** `feat(leagues): parent-scoped League.season/team and Group.series lookups (I3)`.

### Task 3: N7 — `logo: Resource` on League, Group and Organization

> **Superseded by 0105 U4 (2026-11-09). Do not implement this task.** Ruling R0 (B7, user): "adjust the existing file upload API". `logo` and `Owner.logo` are out of B7; logos become upload contexts resolved by owner. B7 shipped `Owner` without `logo`. 0105 U4 (`.claudedoc/0105-upload-hardening/plan-U4.md`) delivers `logo` and `Owner.logo` resolved by owner, written through the upload API, and removes `logoResourceId` instead of keeping it as a pointer (0104 design N7 amendment; 0105 review S10). The text below is kept for the record.

**Files:**
- Modify: `J:resource/repository/ResourceMetadataRepository.java` (the repo declaring `findByIdAndResourceStatus` at `:34`), `J:resource/service/ResourceService.java`, `J:resource/service/impl/ResourceServiceImpl.java`
- Modify: `J:league/package-info.java` (`allowedDependencies` += `"resource :: domain"`, `"resource :: dto"`, `"resource :: service"`)
- Create: `J:league/shared/controller/LogoController.java`
- Modify: `G:league/league.graphqls:72-73`, `G:group/group.graphqls:69-70`, `G:league/organization.graphqls:24-25` (replace output `logoResourceId: ID` with `logo: Resource`; inputs keep `logoResourceId`)
- Keep (Java-only carrier, not in SDL, C8): `logoResourceId` on `LeagueGraphQLDto`, `GroupGraphQLDto`, `OrganizationGraphQLDto`
- Test: `T:resource/service/impl/ResourceServiceImplTest.java` (extend, or create a `@Nested FindPermanentByIds`), `T:integration/LogoIntegrationTest.java` (new), `T:configuration/graphql/SchemaConventionsTest.java` (C5 assertions)

**Interfaces:**
- Produces:
  - `List<ResourceMetadata> ResourceMetadataRepository.findByIdInAndResourceStatus(Collection<Long> ids, ResourceStatus status)`
  - `List<ResourceMetadata> ResourceService.findPermanentByIds(Collection<Long> ids)` (`@Transactional(readOnly = true)`; empty input → empty list without a query)
  - `@BatchMapping(typeName = "League", field = "logo") Map<LeagueGraphQLDto, ResourceGraphQLDto> leagueLogo(List<LeagueGraphQLDto>)`, same for `"Group"` (`GroupGraphQLDto`) and `"Organization"` (`OrganizationGraphQLDto`) — one `findPermanentByIds` call per batch, `HashMap` + loop (null values), convert via `ConversionService` to `ResourceGraphQLDto` (resolved by the explicit `Resource` resolver in `GraphQLConfig`).

- [ ] **Step 1: Write failing tests.**
  - `ResourceServiceImplTest.FindPermanentByIds.returnsOnlyPermanentRows` (repository stub returns rows; assert pass-through) and `emptyIds_skipsRepository` (`verify(repo, never())`).
  - `LogoIntegrationTest.leagueGroupOrganization_logoResolves` — insert a `PERMANENT` `resource_metadata` row via `runInSession` (columns per V1:1027-1043), create league/group/org with `logoResourceId`, query `logo { __typename id filename }` → `ImageResource`/`FileResource` per mime type, matching id.
  - `LogoIntegrationTest.logo_nullForUnconfirmedOrMissingResource` (Review Focus 5): a `REQUESTED` row and a nonexistent id → `logo == null`, `errors` empty.
  - `LogoIntegrationTest.logo_nullWhenUnset`.
  - `SchemaConventionsTest`: `League`, `Group`, `Organization` declare `logo` of type `Resource` and no field `logoResourceId`.
- [ ] **Step 2: Run** `./gradlew test --tests "*ResourceServiceImplTest" --tests "*LogoIntegrationTest" --tests "*SchemaConventionsTest"` — expect FAIL.
- [ ] **Step 3: Implement** the repository/service method, the `allowedDependencies` edge, `LogoController` (constructor: `ResourceService`, `ConversionService`), and the SDL swap (`"""Logo resource. Null when no logo is set or its upload was never confirmed."""`).
- [ ] **Step 4: Run** the step-2 command plus `./gradlew test --tests "com.wilton.playground.ModularityTests"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): League/Group/Organization.logo object refs (N7)`.

### Task 4: I5 — `Owner` interface, `Invitation/InviteLink.owner`, user fields

**Files:**
- Modify: `G:league-common.graphqls` (add `Owner` next to `enum OwnerType` at `:53-56`; rewrite the `OwnerType` doc's "polymorphic `ownerId`" sentence to point at `owner`)
- Modify: `G:league/league.graphqls:57` (`type League implements Owner & Node`), `G:group/group.graphqls:55` (`type Group implements Owner & Node`)
- Modify: `G:invite/invitation.graphqls:44-96` (Invitation: remove `ownerId`, add `owner`; fix the "Aggregate Admins of `ownerId`" doc), `:163-205` (InviteLink: remove `ownerId`, add `owner`)
- Modify: `J:league/shared/controller/dto/InvitationGraphQLDto.java`, `InviteLinkGraphQLDto.java` — keep `ownerId` as Java-only carrier; override `equals`/`hashCode` to identity (C3; see Review Focus 2) with a javadoc citing C3
- Create: `J:league/shared/controller/InvitationFieldController.java` (owner + user field batch mappings for Invitation and InviteLink)
- Modify: B2's C4 gated-resolver allowlist (add `Invitation.owner`, `InviteLink.owner`); `SchemaConventionsTest` known-DTO table (add `Owner` → `LeagueGraphQLDto`, `GroupGraphQLDto`)
- Test: `T:league/shared/controller/dto/InvitationGraphQLDtoTest.java` (new), `T:integration/InvitationOwnerIntegrationTest.java` (new), `T:configuration/graphql/SchemaConventionsTest.java`

**Interfaces:**
- Consumes: Task 3 (`logo` on League/Group) [superseded by U4: Task 3 is not built]; `LeagueService.findReadableByIds`, `GroupService.findReadableByIds` (real batch path; precondition hotfix); B2's `principal.attributes().clear()` at the end of `acceptInvitation` and `redeemInviteLink` (without it the response's `owner` gates on the caller's pre-accept roles and stays null); `BatchUserResolver.resolveBatch(List<S>, Function<S, Long>, PlaygroundPrincipal, PlaygroundUserService, ConversionService)` (`J:league/competition/controller/BatchUserResolver.java:27`).
- Produces:
  ```graphql
  """A League or Group that owns invitations, invite links and (later) managed chat rooms."""
  interface Owner implements Node {
    id: ID!
    name: String!
    slug: String!
    # [superseded by U4: the two lines below are not in B7's Owner; `logo` joins in 0105 U4]
    """Logo resource. Null when no logo is set or its upload was never confirmed."""
    logo: Resource
  }
  # Invitation and InviteLink:
  """The League or Group this belongs to. Null when the viewer cannot read the owner."""
  owner: Owner
  ```
  - `@BatchMapping(typeName = "Invitation", field = "owner") Map<InvitationGraphQLDto, Object> invitationOwner(List<InvitationGraphQLDto>, @ContextValue(required = false) PlaygroundPrincipal)` and the `InviteLink` twin: group ids by `ownerType`, one `leagueService.findReadableByIds` + one `groupService.findReadableByIds` call per batch (anonymous → `SecurityUtil.getAnonymousUser()`), values are `LeagueGraphQLDto` / `GroupGraphQLDto` (C9 resolves `Owner` by class name) or `null`.
  - User fields via `BatchUserResolver`: `Invitation.invitee` (`inviteeUserId`), `Invitation.invitedBy` (`invitedByUserId`), `Invitation.acceptedBy` (`acceptedByUserId`), `InviteLink.createdBy` (`createdByUserId`), `InviteLink.revokedBy` (`revokedByUserId`).

- [ ] **Step 1: Write failing tests.**
  - `InvitationGraphQLDtoTest.invitationDtos_haveIdentityEquality`: two `InvitationGraphQLDto` (and two `InviteLinkGraphQLDto`) built with identical components → `isNotEqualTo` each other; a DTO equals itself.
  - `InvitationOwnerIntegrationTest.adminSeesLeagueOwner`: admin `sendInvitations` (userId recipient) response `invitations { owner { __typename id name slug logo { id } ... on League { organization { slug } } } }` → `__typename == "League"`, matching id/slug. [superseded by U4: no `logo { id }` selection in B7]
  - `groupInvitation_ownerIsGroup` (same, Group arm).
  - `unlistedLeague_inviteeSeesNullOwnerBeforeAccept_andLeagueAfter`: invitee's `notifications` → `... on InvitationReceivedNotification { invitation { owner { id } } }` is null (use `awaitNotificationCount`); after `acceptInvitation(input: { invitationId })`, `AcceptInvitationResponse.invitation.owner.id` equals the league id.
  - `unlistedLeague_redeemResponse_ownerIsLeague` and `group_redeemResponse_ownerIsGroup`: a non-member redeems an admin-created link; `RedeemInviteLinkResponse.inviteLink.owner { __typename id }` is the League/Group in the **same** response (pins B2's post-write memo clear for redeem, as the accept case does for accept).
  - `unlistedLeague_promotedAdmin_seesOwner_viaLeagueRoles`: a MEMBER promoted with `promoteToLeagueAdmin` (not the creator, not an org admin) sends an invitation; the response `owner` is the League. The read can only come from `leagueRoles` through the batch `hasPermission(List)` path, so it fails if the precondition hotfix regresses. No mocks.
  - `inviteLinkOwner_resolvesForAdmin` via `createInviteLink` response.
  - `invitationUserFields_resolve` (Review Focus 1): the same send response selects `invitee { id } invitedBy { id } acceptedBy { id }` → ids match, `acceptedBy` null, no `errors`; `createInviteLink` response selects `createdBy { id } revokedBy { id }`.
  - `SchemaConventionsTest`: `Owner` is an interface whose implementations are exactly {League, Group}; `Invitation`/`InviteLink` have no `ownerId`; no field named `token` exists on `Invitation`, `InviteLink` or `InvitePreview` (InviteLink keeps `tokenPreview`); `Owner` resolves for `LeagueGraphQLDto` and `GroupGraphQLDto`.
- [ ] **Step 2: Run** `./gradlew test --tests "*InvitationGraphQLDtoTest" --tests "*InvitationOwnerIntegrationTest" --tests "*SchemaConventionsTest"` — expect FAIL.
- [ ] **Step 3: Implement** the SDL, DTO identity overrides, `InvitationFieldController`, and allowlist/table entries.
- [ ] **Step 4: Run** step-2 command plus `./gradlew test --tests "*Invitation*" --tests "*InviteLink*"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): Owner interface and read-gated Invitation/InviteLink.owner (I5, N7)`.

### Task 5: I5 — admin invitation and invite-link listings

**Files:**
- Modify: `P:invitation.yaml` (add a `list` rule), `P:invite_link.yaml` (add a `list` rule)
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql:1608` (replace `invitation_owner_idx`)
- Modify: `J:league/shared/repository/InvitationRepository.java`, `J:league/shared/repository/InviteLinkRepository.java` (`extends JpaSpecificationExecutor<InviteLink>`)
- Modify: `J:league/shared/service/InvitationService.java` + `impl/InvitationServiceImpl.java`; `J:league/shared/service/InviteLinkService.java` + `impl/InviteLinkServiceImpl.java`
- Modify: `J:league/shared/security/LeaguePermissionContext.java:130-147` (memoised overload), `J:league/security/LeaguePrincipalAttributes.java` (new key)
- Modify: `J:league/shared/controller/InvitationController.java`, `InviteLinkController.java` (four `@SchemaMapping`s)
- Modify: `G:invite/invitation.graphqls` (add `extend type League` / `extend type Group` blocks after the Query/Mutation extensions)
- Test: `T:league/shared/repository/InvitationRepositoryTest.java` (extend), `T:league/shared/repository/InviteLinkRepositoryTest.java` (new), `T:integration/InvitationListingIntegrationTest.java` (new)

**Interfaces:**
- Consumes: `LeaguePermissionContext.isAllowedMany` (B1); `GraphQLScrollUtil.defaultKeysetPosition/defaultLimit`.
- Produces:
  ```graphql
  extend type League {   # and identically on Group
    """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
    Ordered newest first (id DESC); page with first/after."""
    invitations(status: InvitationStatus = SENT, first: Int, after: String, last: Int, before: String): InvitationConnection!
    """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
    Excludes revoked/expired/exhausted links unless includeInactive. Ordered newest first (id DESC); page with first/after."""
    inviteLinks(includeInactive: Boolean = false, first: Int, after: String, last: Int, before: String): InviteLinkConnection!
  }
  ```
  (Until I2 phase 2 ships, `viewerCan.manageInvitations` does not exist; keep the text as the design wrote it — it is the contract the phase-2 PR fulfils. Add "(today: `viewerIsAdmin`)" after it.)
  - Policies (derivedRoles only):
    ```yaml
    - actions: [list]
      effect: EFFECT_ALLOW
      derivedRoles: [league_admin, group_admin]
    ```
    in both files; `PlaygroundResourceAction.LIST` already exists.
  - V1: `CREATE INDEX invitation_owner_status_idx ON invitation(owner_type, owner_id, status, id);` replaces `invitation_owner_idx`; `invite_link_owner_idx` stays.
  - `Window<Invitation> InvitationRepository.findByOwnerTypeAndOwnerIdAndStatusAndExpiresAtAfter(OwnerType, Long, InvitationStatus, Instant, ScrollPosition, Limit, Sort)` (used for `SENT`, Review Focus 3), `Window<Invitation> findByOwnerTypeAndOwnerIdAndStatus(OwnerType, Long, InvitationStatus, ScrollPosition, Limit, Sort)` (other statuses), `Window<Invitation> findByOwnerTypeAndOwnerId(OwnerType, Long, ScrollPosition, Limit, Sort)` (explicit `status: null` = all statuses).
  - Active-link filter is a `Specification<InviteLink>` (owner match; unless `includeInactive`: `revokedAt is null AND (expiresAt is null OR expiresAt > now) AND (usesRemaining is null OR usesRemaining > 0)`), executed with `inviteLinkRepository.findBy(spec, q -> q.sortBy(sort).limit(n).scroll(position))` as `GameServiceImpl.java:240-244` does — a derived query cannot express the ORs and string `@Query` does not support keyset scrolling.
  - `Window<Invitation> InvitationService.listForOwner(OwnerType ownerType, Long ownerId, InvitationStatus status, Scrollable scrollable, PlaygroundPrincipal principal)` and `Window<InviteLink> InviteLinkService.listForOwner(OwnerType ownerType, Long ownerId, boolean includeInactive, Scrollable scrollable, PlaygroundPrincipal principal)` — `@Transactional(readOnly = true)`; ONE owner-level `list` check through `isAllowedMany` (resource kind `invitation` / `invite_link`, no id, owner attributes) before paging; deny → `Window.from(List.of(), ScrollPosition::keyset, false)`, no post-filtering, no logging (advisory read).
  - `Map<String, PermissionAttribute> LeaguePermissionContext.ownerAttributes(OwnerType ownerType, Long ownerId, PlaygroundPrincipal principal)` — memoised under `LeaguePrincipalAttributes.ATTR_OWNER_ATTRIBUTES = "league.ownerAttributes"` (a `ConcurrentMap<String, Map<String, PermissionAttribute>>` keyed `ownerType + ":" + ownerId`); the two-arg overload stays for existing callers.
  - Resolvers: `@SchemaMapping(typeName = "League", field = "invitations")`, `(typeName = "Group", field = "invitations")` in `InvitationController`; `inviteLinks` twins in `InviteLinkController`; `Sort.by("id").descending()`; principal via `@ContextValue(required = false)` (null → anonymous).

- [ ] **Step 1: Write failing repository tests.**
  - `InvitationRepositoryTest.ListForOwner.sentListing_newestFirst_keysetPages` (5 rows, limit 2, three pages, ids strictly descending, no overlap), `sentListing_excludesOverdueRows` (Review Focus 3), `otherOwnerRowsExcluded`.
  - `InviteLinkRepositoryTest.ActiveSpec.excludesRevokedExpiredAndExhausted`, `includeInactive_returnsAll`, `unlimitedLinks_areActive` (`usesRemaining` null).
- [ ] **Step 2: Run** `./gradlew test --tests "*InvitationRepositoryTest" --tests "*InviteLinkRepositoryTest"` — expect FAIL.
- [ ] **Step 3: Implement** the repository methods and the V1 index swap.
- [ ] **Step 4: Run** the same — expect PASS.
- [ ] **Step 5: Write failing integration tests** `InvitationListingIntegrationTest` (real Cerbos):
  - All cases run through real `isAllowedMany` → `hasPermission(List)` → Cerbos; nothing in the authorization path is mocked.
  - `leagueAdmin_seesInvitationsAndLinks` (a MEMBER promoted with `promoteToLeagueAdmin`, not the creator, on an UNLISTED league, so `league_admin` derives only from `leagueRoles`), `orgAdmin_seesLeagueListings` (org admin, no membership), `groupAdmin_seesGroupListings` (a member promoted with `promoteToGroupAdmin`, so `group_admin` derives from `groupRoles`) — `list` allow cases.
  - `member_getsEmptyConnections`, `stranger_getsEmptyConnections` (PUBLIC league), `anonymous_getsEmptyConnections` — `list` deny cases; assert `edges` empty and `pageInfo.hasNextPage == false`.
  - `statusFilter_defaultsToSent_andExplicitNullListsAll` (send, revoke one; default → 1 row; `status: REVOKED` → 1; `status: null` → 2).
  - `inviteLinks_excludeInactiveByDefault` (revoke one link) / `includeInactive_true_listsRevoked`.
  - `firstAfter_pagesNewestFirst` over 3 invitations with `first: 2`.
- [ ] **Step 6: Run** `./gradlew test --tests "*InvitationListingIntegrationTest"` — expect FAIL (`FieldUndefined: invitations`).
- [ ] **Step 7: Implement** the policies, memoised `ownerAttributes`, both service methods and four resolvers, and the SDL.
- [ ] **Step 8: Run** step-6 command plus `./gradlew test --tests "*InvitationIntegrationTest" --tests "*InviteLink*"` — expect PASS.
- [ ] **Step 9: Commit** `feat(leagues): admin invitation and invite-link listings with list policy actions (I5)`.

### Task 6: I5 — `InvitePreview.kind`

**Files:**
- Create: `J:league/shared/domain/InviteTokenKind.java` (`INVITATION`, `INVITE_LINK`)
- Modify: `J:league/shared/service/dto/InvitePreview.java` (add `InviteTokenKind kind`), `J:league/shared/service/impl/InvitationServiceImpl.java` (`resolveInvite`, set per branch), `J:league/shared/controller/dto/InvitePreviewGraphQLDto.java` + `controller/converter/InvitePreviewToInvitePreviewGraphQLDto.java`
- Modify: `G:invite/invitation.graphqls:112-161` (enum + field; document `status` as always `SENT`)
- Test: `T:integration/InvitationIntegrationTest.java` (extend)

**Interfaces:**
- Consumes: B2's N4 `resolveInvite`.
- Produces: `enum InviteTokenKind { INVITATION INVITE_LINK }`; `InvitePreview.kind: InviteTokenKind!` (`"""Which mutation acts on this token: acceptInvitation (INVITATION) or redeemInviteLink (INVITE_LINK)."""`); `InvitePreview.status` doc: `"""Always SENT: resolveInvite returns null for every non-actionable token."""`. No `ownerId`, `owner` or invitation id on the preview.

- [ ] **Step 1: Write failing tests** in `InvitationIntegrationTest`: `resolveInvite_invitationToken_kindInvitation` (token from `loadInvitationToken`), `resolveInvite_linkToken_kindInviteLink` (token from `createInviteLink`), `resolveInvite_exhaustedLink_isNull` (link `maxUses: 1`, redeem once, resolve → null; if B2 already returns null this assertion passes on first run — keep it as the I5 regression pin).
- [ ] **Step 2: Run** `./gradlew test --tests "*InvitationIntegrationTest"` — expect FAIL on `kind`.
- [ ] **Step 3: Implement** the enum, record component, per-branch value, DTO/converter, SDL.
- [ ] **Step 4: Run** the same — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): InvitePreview.kind routes token landing pages (I5)`.

### Task 7: I5 — reject email-only invitation recipients

**Files:**
- Create: `J:league/exception/EmailInvitationsUnavailableException.java`, `J:league/shared/controller/dto/error/EmailInvitationsUnavailableError.java` (`record EmailInvitationsUnavailableError(String message)`)
- Modify: `J:league/shared/service/impl/InvitationServiceImpl.java` (`sendInvitations`, `:108-186`), `J:league/shared/controller/InvitationController.java:60-78`
- Modify: `G:invite/invitation.graphqls:476-480` (union member + type), `:224-239` (`InvitationRecipientInput.email` doc: rejected until email delivery ships)
- Modify tests that send email invitations through the API: `T:integration/InvitationIntegrationTest.java:61,147,263-284` (replace `sendInvitationByEmailAndReturnToken` with a SQL `insertEmailInvitation(Long leagueId, Long invitedById, String email): String token` helper using `runInSession`) (B2.8's N9 tests already insert email invitations by SQL; leave them untouched)
- Test: `T:league/shared/service/impl/InvitationServiceImplTest.java` (extend or create), `T:league/shared/controller/InvitationControllerGraphQlTest.java` (extend), `T:integration/InvitationIntegrationTest.java`

**Interfaces:**
- Produces: `type EmailInvitationsUnavailableError implements Error { message: String! }` (`"""Email invitations are not available yet. Invite existing users by id or share an invite link."""`), member of `SendInvitationsResult`. Service rule (C2 step 5, after the `send` authz and the batch-cap check, before rate-limit consumption and any write): if any recipient has an `email`, throw `EmailInvitationsUnavailableException` and persist nothing. Controller maps it to `new EmailInvitationsUnavailableError(FIXED_MESSAGE)` — never `e.getMessage()`. Unconditional, no feature flag (the email-delivery PR deletes the branch).

- [ ] **Step 1: Write failing tests.**
  - `InvitationServiceImplTest.SendInvitations.emailRecipient_rejectedBeforeAnyWrite` (mixed userId + email batch → throws; `verify(invitationRepository, never()).save(any())`, `verify(rateLimiter, never()).tryConsumeOrThrow(any(), anyInt())`) and `emailRecipient_nonAdmin_getsAccessDeniedNotEmailError` (authz first).
  - `InvitationControllerGraphQlTest.sendInvitations_emailUnavailable_mapsTypedError` → `__typename == "EmailInvitationsUnavailableError"`, fixed message.
  - `InvitationIntegrationTest.sendInvitations_emailOnly_returnsEmailInvitationsUnavailableError_andNoRow` (SQL count of `invitation` rows unchanged).
- [ ] **Step 2: Run** `./gradlew test --tests "*InvitationServiceImplTest" --tests "*InvitationControllerGraphQlTest" --tests "*InvitationIntegrationTest"` — expect FAIL.
- [ ] **Step 3: Implement** exception, error record, service branch, controller catch, SDL; migrate the email-sending test helpers to `insertEmailInvitation`.
- [ ] **Step 4: Run** the step-2 command plus `./gradlew test --tests "com.wilton.playground.integration.*Invitation*"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): reject email-only invitations until email delivery ships (I5)`.

### Task 8: I7 — structured recurrence model, mapping and caps

**Files:**
- Create: `J:league/casual/rrule/WeeklyRecurrence.java`, `J:league/casual/rrule/RecurrenceField.java`, `J:league/casual/rrule/WeeklyRecurrences.java`, `J:league/exception/RecurrenceInvalidException.java`
- Modify: `J:league/casual/rrule/RruleSubset.java` (add `toRrule()`), `J:league/casual/rrule/RruleValidator.java` (split parse, add structured validation)
- Test: `T:league/casual/rrule/RruleValidatorTest.java` (extend), `T:league/casual/rrule/WeeklyRecurrencesTest.java` (new), `T:league/casual/rrule/RruleSubsetTest.java` (new)

**Interfaces:**
- Produces:
  - `record WeeklyRecurrence(int intervalWeeks, Set<DayOfWeek> byDay, LocalDate untilDate, Integer count)` (`java.time.DayOfWeek`; compact constructor copies `byDay` with `Set.copyOf`, null → empty).
  - `enum RecurrenceField { INTERVAL_WEEKS, BY_DAY, UNTIL_DATE, COUNT, DTSTART }` (binds to the GraphQL enum by name).
  - `RecurrenceInvalidException(RecurrenceField field, String code)` (unchecked) with getters; codes: `"REQUIRED"`, `"OUT_OF_RANGE"`, `"TOO_FAR"`, `"BEFORE_DTSTART"`.
  - `String RruleSubset.toRrule()` → `FREQ=WEEKLY;INTERVAL=<n>[;BYDAY=MO,WE…(MO→SU order)][;UNTIL=<yyyyMMdd'T'HHmmss'Z'>|;COUNT=<n>]`; must round-trip through `RruleValidator.parse`.
  - `RruleSubset RruleValidator.parse(String rrule)` — today's `validate` body minus the 5-year UNTIL bound (still throws `RRuleInvalidException`; stored rules are server-written, so a failure is a data bug). `validate(String, Instant)` keeps its behaviour (parse + bound) for `SeriesOccurrenceCalculator`.
  - `void RruleValidator.validate(RruleSubset rule, Instant dtstart, ZoneId zone, RecurrenceField untilField)` — throws `RecurrenceInvalidException`: interval ∉ {1,2} → `(INTERVAL_WEEKS, OUT_OF_RANGE)`; count ∉ [1, 260] → `(COUNT, OUT_OF_RANGE)`; until after `dtstart.atZone(UTC).plusYears(5)` → `(untilField, TOO_FAR)`; until's local date (in `zone`) before dtstart's local date → `(untilField, BEFORE_DTSTART)` (Review Focus 4).
  - `static RruleSubset WeeklyRecurrences.toSubset(WeeklyRecurrence recurrence, ZoneId zone)` — `untilDate` → `ZonedDateTime.of(untilDate, LocalTime.of(23, 59, 59), zone).toInstant()`.
  - `static WeeklyRecurrence WeeklyRecurrences.fromSubset(RruleSubset rule, ZonedDateTime dtstart)` — `untilDate = until.atZone(dtstart.getZone()).toLocalDate()`; `byDay` = rule's days, or `{dtstart's weekday}` when empty (effective days, never empty on output).

- [ ] **Step 1: Write failing unit tests.**
  - `WeeklyRecurrencesTest.untilDate_dstSpringForward_convertsToEndOfLocalDay`: `untilDate 2026-03-08`, `America/New_York` → `Instant.parse("2026-03-09T03:59:59Z")`; `fromSubset` returns `2026-03-08`.
  - `untilDate_dstFallBack_convertsToEndOfLocalDay`: `2026-11-01` → `2026-11-02T04:59:59Z`, round-trips.
  - `fromSubset_emptyByDay_reportsDtstartWeekday` (dtstart a Tuesday in New York but Wednesday in UTC → `{TUESDAY}`).
  - `RruleSubsetTest.toRrule_roundTripsThroughParse` (`@ParameterizedTest` over: interval 1 no BYDAY; interval 2 `{MONDAY, WEDNESDAY}`; COUNT 260; UNTIL) — `parse(rule.toRrule())` equals `rule`.
  - `RruleValidatorTest.Structured`: `intervalThree_outOfRange_onIntervalWeeks`, `countZero_and_count261_outOfRange_onCount`, `count260_accepted`, `untilFiveYearsOneDayOut_tooFar_onGivenField` (assert field is the passed `untilField`, both `UNTIL_DATE` and `DTSTART`), `untilBeforeDtstart_rejected` (`BEFORE_DTSTART`), `untilOnDtstartDay_accepted`.
  - `RruleValidatorTest.Parse.untilBeyondFiveYears_parsesWithoutBound` (parse only).
- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.league.casual.rrule.*"` — expect FAIL.
- [ ] **Step 3: Implement** the types and methods above.
- [ ] **Step 4: Run** the same — expect PASS (existing `RruleValidatorTest` cases unchanged).
- [ ] **Step 5: Commit** `feat(leagues): structured weekly recurrence model and caps (I7)`.

### Task 9: I7 — `WeeklyRecurrenceInput` replaces the `rrule` input

**Files:**
- Modify: `G:group/game-series.graphqls` — `:17-21` (delete the SOFTBALL/SWIM sentence from the `GameSeries` doc), `:25-30` (`rrule` doc: output-only, derived from `recurrence`), `:107-133` (inputs), `:187-191` (delete `RRuleInvalidError`), `:233-250` (union members); add the new types (C12)
- Create: `J:league/casual/controller/dto/WeeklyRecurrenceInputGraphQLDto.java` (`Integer intervalWeeks, List<DayOfWeek> byDay, RecurrenceEndInputGraphQLDto end`), `RecurrenceEndInputGraphQLDto.java` (`LocalDate untilDate, Integer count`), `WeeklyRecurrenceGraphQLDto.java` (`int intervalWeeks, List<DayOfWeek> byDay, LocalDate untilDate, Integer count`), `controller/dto/error/RecurrenceInvalidError.java` (`String message, RecurrenceField field, String code`), `controller/converter/WeeklyRecurrenceInputs.java` (static `WeeklyRecurrence toWeeklyRecurrence(WeeklyRecurrenceInputGraphQLDto)`, like `GameSeriesCoordinates`)
- Delete: `J:league/casual/controller/dto/error/RRuleInvalidError.java`
- Modify: `CreateGameSeriesInputGraphQLDto` / `UpdateGameSeriesInputGraphQLDto` (replace `String rrule` with `WeeklyRecurrenceInputGraphQLDto recurrence` / `ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence`), their converters, `service/dto/CreateGameSeriesRequest.java` (`WeeklyRecurrence recurrence`), `service/dto/UpdateGameSeriesRequest.java` (`ArgumentValue<WeeklyRecurrence> recurrence`, precedent `J:core/service/dto/UpdateGameRequest.java`)
- Modify: `J:league/casual/service/impl/GameSeriesServiceImpl.java:250-340` (`createGameSeries`, `updateGameSeries`), `J:league/casual/controller/GameSeriesController.java:99-148` (error mapping) and field resolvers (add `recurrence`)
- Modify tests using `rrule:` in GraphQL documents → `recurrence: {}`: `T:integration/GameSeriesIntegrationTest.java:84,352`, `LeagueNotificationIntegrationTest.java:421`, `IcalFeedIntegrationTest.java:115`, `LeaguePersonaJourneyIntegrationTest.java:243`, `OccurrenceRsvpIntegrationTest.java:382`, `LeagueScheduledJobsIntegrationTest.java:403`, `T:league/casual/controller/GameSeriesControllerGraphQlTest.java:130` (+ its `RRuleInvalidError` cases), `T:league/casual/controller/converter/GameSeriesConvertersTest.java`, `T:league/casual/service/impl/GameSeriesServiceImplTest.java`
- Test: `T:integration/GameSeriesIntegrationTest.java` (extend)

**Interfaces:**
- Consumes: Task 8 (`WeeklyRecurrence`, `WeeklyRecurrences`, `RruleValidator.parse/validate(RruleSubset, …)`, `RecurrenceInvalidException`, `RecurrenceField`, `RruleSubset.toRrule`).
- Produces (SDL, verbatim from I7 plus docs):
  ```graphql
  enum DayOfWeek { MONDAY TUESDAY WEDNESDAY THURSDAY FRIDAY SATURDAY SUNDAY }
  input RecurrenceEndInput @oneOf { untilDate: Date  count: Int }
  input WeeklyRecurrenceInput {
    """1 or 2. Week parity for 2 anchors on dtstart."""
    intervalWeeks: Int! = 1
    """Empty or omitted = dtstart's weekday."""
    byDay: [DayOfWeek!]
    """Omitted = open-ended. untilDate is a group-timezone local date ≤ 5 years out; count ≤ 260."""
    end: RecurrenceEndInput
  }
  type WeeklyRecurrence { intervalWeeks: Int!  byDay: [DayOfWeek!]!  untilDate: Date  count: Int }
  enum RecurrenceField { INTERVAL_WEEKS BY_DAY UNTIL_DATE COUNT DTSTART }
  type RecurrenceInvalidError implements Error { message: String!  field: RecurrenceField!  code: String! }
  # CreateGameSeriesInput.recurrence: WeeklyRecurrenceInput!   (rrule removed)
  # UpdateGameSeriesInput.recurrence: WeeklyRecurrenceInput    (rrule removed; doc: omitted = unchanged;
  #   supplied = replaces the whole rule (omitted byDay = dtstart's weekday, omitted end = open-ended);
  #   null = RecurrenceInvalidError(INTERVAL_WEEKS, "REQUIRED"))
  # GameSeries.recurrence: WeeklyRecurrence!   ("""byDay lists the effective days (dtstart's weekday when the rule names none).""")
  # CreateGameSeriesResult / UpdateGameSeriesResult: RRuleInvalidError → RecurrenceInvalidError
  ```
  - Service create (after the existing authz + `requireActive`, C2 step 5): `rule = WeeklyRecurrences.toSubset(request.recurrence(), ZoneId.of(group.getTimezone()))`; `rruleValidator.validate(rule, request.dtstart(), zone, RecurrenceField.UNTIL_DATE)`; `series.setRrule(rule.toRrule())`.
  - Service update (after `lockAsAdmin`, `requireActive`, ENDED and stale checks): `recurrence.isEmpty()` → `throw new RecurrenceInvalidException(INTERVAL_WEEKS, "REQUIRED")`; if `recurrence.isPresent()` or `dtstart != null`: `dtstart' = request.dtstart() ?? series.getDtstart()`; `rule = isPresent ? toSubset(value, zone) : rruleValidator.parse(series.getRrule())`; `validate(rule, dtstart', zone, isPresent ? UNTIL_DATE : DTSTART)`; set `rrule = rule.toRrule()` and `dtstart'`.
  - Controller maps `RecurrenceInvalidException` → `new RecurrenceInvalidError(messageFor(field, code), field, code)` with fixed copy per (field, code) — never `e.getMessage()`: REQUIRED "A recurrence is required."; INTERVAL_WEEKS/OUT_OF_RANGE "Repeat every 1 or 2 weeks."; COUNT/OUT_OF_RANGE "Occurrence count must be between 1 and 260."; UNTIL_DATE/TOO_FAR "The end date must be within 5 years of the first game."; DTSTART/TOO_FAR "This start date puts the end date more than 5 years out."; UNTIL_DATE/BEFORE_DTSTART "The end date must not be before the first game."
  - `@BatchMapping(typeName = "GameSeries", field = "recurrence") Map<GameSeriesGraphQLDto, WeeklyRecurrenceGraphQLDto> recurrence(List<GameSeriesGraphQLDto>)` in `GameSeriesController`: one `groupService.findAllByIds` for timezones (as `seriesGroup` at `:211-224`), `rruleValidator.parse(dto.getRrule())`, `WeeklyRecurrences.fromSubset(rule, dto.getDtstart().atZone(zone))`, `byDay` sorted MONDAY→SUNDAY.

- [ ] **Step 1: Write failing tests.**
  - `GameSeriesIntegrationTest.create_structuredRecurrence_roundTrips`: `recurrence: { intervalWeeks: 2, byDay: [MONDAY, WEDNESDAY], end: { untilDate: "<dtstart local date + 60 days>" } }` → `series { rrule recurrence { intervalWeeks byDay untilDate count } }` → `intervalWeeks 2`, `byDay [MONDAY, WEDNESDAY]`, same `untilDate`, `count null`, `rrule` starts with `FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;UNTIL=`.
  - `create_emptyRecurrence_defaultsToWeeklyOnDtstartDay` (`recurrence: {}` → `intervalWeeks 1`, `byDay [<dtstart weekday in group tz>]`).
  - `create_countOutOfRange_returnsRecurrenceInvalidError` (`count: 261` → `field COUNT`, `code OUT_OF_RANGE`) and `create_intervalThree_returnsRecurrenceInvalidError` (`INTERVAL_WEEKS`).
  - `create_oneOfBothEnds_isValidationError`: `end: { untilDate: "…", count: 3 }` → top-level `errors` (validation), no `data.createGameSeries`.
  - `update_nullRecurrence_returnsRequired` (`recurrence: null` → `INTERVAL_WEEKS`, `REQUIRED`; series unchanged).
  - `update_omittedRecurrence_leavesRuleUnchanged` and `update_suppliedRecurrence_replacesWholeRule` (old rule had `count: 5`; update `{ intervalWeeks: 1 }` → `count null`).
  - `update_dtstartOnly_pastFiveYears_returnsDtstartTooFar` (stored `untilDate` ~4y11m out; move dtstart 2 months earlier → `field DTSTART`, `code TOO_FAR`).
  - `GameSeriesControllerGraphQlTest.createGameSeries_recurrenceInvalid_mapsTypedError` (mocked service throws `RecurrenceInvalidException(COUNT, "OUT_OF_RANGE")` → fixed message, field, code).
- [ ] **Step 2: Run** `./gradlew test --tests "*GameSeriesIntegrationTest" --tests "*GameSeriesControllerGraphQlTest"` — expect FAIL.
- [ ] **Step 3: Implement** SDL, DTOs, converters, service changes, controller mapping and the `recurrence` batch resolver; delete `RRuleInvalidError` (keep `RRuleInvalidException` as the internal stored-rule parse failure).
- [ ] **Step 4: Migrate** every listed `rrule:` test document to `recurrence: {}` (same rule as `FREQ=WEEKLY`) and the unit tests to the new request records.
- [ ] **Step 5: Run** `./gradlew test --tests "com.wilton.playground.integration.*" --tests "com.wilton.playground.league.casual.*"` — expect PASS.
- [ ] **Step 6: Commit** `feat(leagues): WeeklyRecurrenceInput replaces raw RRULE input (I7)`.

### Task 10: I7 — sport-defaults discoverability

**Files:**
- Modify: `G:game.graphqls:71-74` (SportType doc), `G:league/game-defaults.graphqls:19-25` (`gameDefaults: GameMetadataInput!`)
- Modify: `T:league/competition/controller/LeagueControllerGraphQlTest.java` (`createLeague_schedulableSportWithoutDefaults_returnsGameDefaultsRequiredError`, ~`:66`)
- Test: `T:league/shared/service/dto/GameDefaultsTest.java` (extend)

**Interfaces:**
- Produces: SportType doc `"""Sports supported by Playground. Every value supports league and series gameDefaults."""`; `extend input CreateLeagueInput { gameDefaults: GameMetadataInput! }` (service-required: `GameDefaults.requireMatching` throws on null, `J:league/shared/service/dto/GameDefaults.java:80-88`).

- [ ] **Step 1: Write failing tests.**
  - `GameDefaultsTest.everySportType_isSupported`: `assertThat(GameDefaults.SUPPORTED_SPORTS).isEqualTo(EnumSet.allOf(SportType.class))` (passes today; it pins the invariant the SDL doc now promises).
  - Replace the `LeagueControllerGraphQlTest` "without defaults" case with `createLeague_withoutGameDefaults_isValidationError` (top-level `errors`, service never called).
- [ ] **Step 2: Run** `./gradlew test --tests "*GameDefaultsTest" --tests "*LeagueControllerGraphQlTest"` — expect FAIL on the controller case.
- [ ] **Step 3: Edit** both SDL files.
- [ ] **Step 4: Run** the same plus `./gradlew test --tests "com.wilton.playground.integration.League*"` — expect PASS.
- [ ] **Step 5: Commit** `docs(leagues): every SportType supports gameDefaults; CreateLeagueInput.gameDefaults required (I7)`.

### Task 11: B7 ready gate

**Files:** none new (PR description only).

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply` then `git status --porcelain` → no new diff.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee build/b7-test-output.txt` → BUILD SUCCESSFUL, 0 failures (includes `ModularityTests`, `SchemaConventionsTest`, all `AbstractIntegrationTest` suites with Cerbos). Read the file; do not re-run to grep.
- [ ] **Step 4: Phase 4 greps** (springboot-verification): `grep -rn "System\.out\.print" src/main/ --include="*.java"` → none; `grep -rn "e\.getMessage()" src/main/ --include="*.java"` → no new hits on non-domain exceptions in files this PR touched (the new `RecurrenceInvalidError`, `EmailInvitationsUnavailableError` mappings use fixed copy); secrets greps clean.
- [ ] **Step 5: Phase 5 diff review** (`git diff --stat main...`): no debug logs, no wildcard imports, transactions on new service methods, "Flyway migrations are correct (V1 file)" — only `invitation_owner_idx` → `invitation_owner_status_idx`.
- [ ] **Step 6: Open the PR** with the VERIFICATION REPORT (template from `springboot-verification`), the policy-table rows below, and: "**Dev DB must be dropped and recreated before deploy** — this PR edits `V1__initial_schema.sql` (Flyway checksum)." Pair note for the client: no consumer yet (C4+); client regenerates `schema.graphqls` after deploy (C10).

B7 policy-table rows (§4):

| Policy | Change | Action enum |
| --- | --- | --- |
| `P:invitation.yaml` | new `list` → derivedRoles [league_admin, group_admin] | existing `LIST` |
| `P:invite_link.yaml` | new `list` → derivedRoles [league_admin, group_admin] | existing `LIST` |

---

## PR B8

**Branch:** `0104-api-alignment/b8-calendar-feeds`
**Depends on:** B7 merged (touches the same League/Group SDL and `IcalFeedIntegrationTest`).
**Edits V1:** no.

**Precondition:** the same `PermissionServiceImpl.hasPermission(List)` attribute-copy hotfix as B7 (review #1). `readableLeagueIds` fills cache misses through that batch path, so without it an UNLISTED league is unreadable to its own members and `calendarFeed` is null.

**External precondition (not blocking B8 itself):** the playground-infra nginx log-format fix, which stops logging `?token=`, must be deployed before the client calendar UI ships.

**Consumes:** `LeagueService.readableLeagueIds(Set<Long>, PlaygroundPrincipal): Set<Long>` (B1/B2); `GroupMembershipService.findActiveForUserByGroups(Collection<Long>, Long): Map<Long, GroupMembership>` (`J:league/casual/service/GroupMembershipService.java:53`); `UserIcalTokenService.getOrCreateIcalToken(Long)` (`J:user/service/UserIcalTokenService.java`); `OwnerType` (`J:league/shared/domain`); B3's `SchemaConventionsTest`.

### Task 1: `playground.api-base-url` and `playground.ical.feed-hmac-keys` with fail-fast validation

**Files:**
- Create: `J:league/ical/config/IcalProperties.java`, `J:league/ical/config/ApiBaseUrlProperties.java`, `J:league/ical/config/IcalFeedConfiguration.java` (`@Configuration @EnableConfigurationProperties({IcalProperties.class, ApiBaseUrlProperties.class})` — `@ConfigurationPropertiesScan` in `J:configuration/properties/PlaygroundConfigurationPropertiesScan.java` only scans its own package)
- Modify: `src/main/resources/application-local.yaml` (`playground.api-base-url: 'http://localhost:8080'`; `playground.ical.feed-hmac-keys.v1: '<≥32-char local-only value>'`), `src/main/resources/application-dev.yaml` (`api-base-url: 'https://api.dev.sports-playground.fyi'` next to `web-base-url` at `:25`; `ical.feed-hmac-keys.v1: '<≥32-char dev value>'`), `src/main/resources/application-prod.yaml` (`api-base-url: 'https://api.sports-playground.fyi'` next to `web-base-url` at `:16`; no key — it is a secret, bound from env `PLAYGROUND_ICAL_FEEDHMACKEYS_V1`). `application.yaml` gets neither property.
- Modify: `T:integration/AbstractIntegrationTest.java:83-89` (`@DynamicPropertySource` adds `playground.api-base-url = "https://api.playground.test"` and `playground.ical.feed-hmac-keys.v1 = "integration-test-ical-feed-hmac-key-0123456789"`)
- Test: `T:league/ical/config/IcalPropertiesTest.java` (new, `ApplicationContextRunner`)

**Interfaces:**
- Produces:
  - `@Validated @ConfigurationProperties(prefix = "playground") record ApiBaseUrlProperties(@NotNull URI apiBaseUrl)`. Binds only `playground.api-base-url`; coexists with `PlaygroundConfigurationProperties` on the same prefix. The compact constructor rejects a URL that is not absolute, has a scheme other than `https` (plain `http` is allowed only for host `localhost`/`127.0.0.1`), or carries a query or fragment. It strips a trailing `/`.
  - `@Validated @ConfigurationProperties(prefix = "playground.ical") record IcalProperties(@NotEmpty Map<String, String> feedHmacKeys)`. The compact constructor throws `IllegalArgumentException` naming the property and version, never echoing a key, when:
    - a map key does not match `^v[1-9][0-9]*$`;
    - a value is shorter than 32 bytes in UTF-8.
  - The record exposes:
    - `String currentVersion()`: the highest version by its numeric part.
    - `Optional<byte[]> keyFor(String version)`.

- [ ] **Step 1: Write failing tests** (`ApplicationContextRunner` with `IcalFeedConfiguration`):
  - `validProperties_bind` (trailing slash stripped; `currentVersion() == "v1"`)
  - `twoVersions_currentIsHighest` (`v1` and `v2` → `"v2"`; `v10` beats `v9` numerically)
  - `missingKeyring_failsStartup`
  - `badVersionName_failsStartup` (`"1"`, `"v0"`, `"vx"`)
  - `shortKey_failsStartup` (31 bytes) and `failureMessage_doesNotContainKey`
  - `missingApiBaseUrl_failsStartup` (nothing in the test environment defaults it)
  - `httpNonLocalhost_failsStartup`, `httpLocalhost_binds`
- [ ] **Step 2: Run** `./gradlew test --tests "*IcalPropertiesTest"` — expect FAIL.
- [ ] **Step 3: Implement** the records, the configuration class and the yaml/test properties.
- [ ] **Step 4: Run** the same plus `./gradlew test --tests "com.wilton.playground.PlaygroundApplicationTests"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): playground.api-base-url and versioned iCal HMAC keyring, fail-fast (I8)`.

### Task 2: Feed token codec and URL builder

**Files:**
- Create: `J:league/ical/IcalFeedPaths.java` (shared path constants), `J:league/ical/service/IcalFeedTokenCodec.java`, `J:league/ical/service/IcalUrlBuilder.java`
- Modify: `J:league/ical/controller/IcalFeedController.java:25,39,47` (use `IcalFeedPaths` constants; drop the class-level `@RequestMapping("/ical")`)
- Test: `T:league/ical/service/IcalFeedTokenCodecTest.java`, `T:league/ical/service/IcalUrlBuilderTest.java`

**Interfaces:**
- Consumes: `IcalProperties.currentVersion()/keyFor(String)` and `ApiBaseUrlProperties.apiBaseUrl()` (Task 1).
- Produces:
  - `final class IcalFeedPaths { static final String LEAGUE = "/ical/league/{orgSlug}/{leagueSlug}.ics"; static final String GROUP = "/ical/group/{groupSlug}.ics"; }`
  - `@Component IcalFeedTokenCodec`:
    - `String issue(Long userId, OwnerType kind, Long ownerId, String icalToken)` returns `v + "." + userId + "." + base64urlNoPad(HmacSHA256(keyFor(v), userId + "|" + kind.name() + "|" + ownerId + "|" + icalToken))`, where `v = currentVersion()`. Today `v` is `v1`.
    - `Optional<Long> userIdOf(String token)` is empty for:
      - a null or blank token;
      - not exactly 3 dot-separated parts;
      - a version segment that is not a configured keyring version;
      - a non-numeric id.
    - `boolean verify(String token, Long userId, OwnerType kind, Long ownerId, String icalToken)` recomputes the MAC with the key of **the token's own version prefix** and compares with `MessageDigest.isEqual` on the bytes. An unknown version returns false. Adding `v2` therefore leaves every `v1` URL valid until `v1` is removed from the keyring.
  - `@Component IcalUrlBuilder`: `String leagueFeedUrl(String orgSlug, String leagueSlug, String token)` and `String groupFeedUrl(String groupSlug, String token)`. Each returns `apiBaseUrl` plus the expanded and encoded path (`UriComponentsBuilder`), and appends `?token=` only when `token != null`.

- [ ] **Step 1: Write failing tests.**
  - `IcalFeedTokenCodecTest`: `issue_hasV1UserIdMacShape` (regex `^v1\.42\.[A-Za-z0-9_-]{43}$`), `verify_acceptsOwnToken`, `verify_rejectsOtherOwnerId`, `verify_rejectsOtherKind` (same id, LEAGUE vs GROUP), `verify_rejectsRotatedIcalToken`, `verify_rejectsTamperedUserId`, `verify_rejectsDifferentServerKey` (second codec, different `v1` key), `userIdOf_rejectsMalformed` (`@ParameterizedTest`: null, "", "v2.1.x" with only `v1` configured, "v1.x.y", "v1.1", "v1.1.2.3").
  - Keyring rotation (Q7): `rotation_newTokensUseHighestVersion` (keyring `{v1, v2}` → `issue` starts with `"v2."`); `rotation_oldV1TokenStillVerifies` (token issued by a `{v1}` codec verifies on a `{v1, v2}` codec); `rotation_v1TokenFailsAfterV1Removed` (a `{v2}` codec rejects it); `verify_usesPrefixKeyNotCurrentKey` (a `v1` token whose MAC was computed with the `v2` key is rejected); `versionPrefixSwap_rejected` (replace `v1.` with `v2.` on a `v1` token → false).
  - `IcalUrlBuilderTest`: `leagueUrl_tokenless` == `"https://api.playground.test/ical/league/acme/spring.ics"`, `groupUrl_withToken` ends `".ics?token=v1.7.abc"`, `slugIsEncoded`.
- [ ] **Step 2: Run** `./gradlew test --tests "*IcalFeedTokenCodecTest" --tests "*IcalUrlBuilderTest"` — expect FAIL.
- [ ] **Step 3: Implement** the three classes and switch the controller to the constants.
- [ ] **Step 4: Run** the same plus `./gradlew test --tests "*IcalFeed*"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): HMAC feed-scoped iCal tokens and URL builder (I8)`.

### Task 3: `League.calendarFeed` / `Group.calendarFeed`

**Files:**
- Modify: `G:league-common.graphqls` (add `CalendarFeed`), `G:league/league.graphqls` and `G:group/group.graphqls` (or a single `extend type` block each in `league-common.graphqls`; keep one declaration per field)
- Create: `J:league/ical/controller/CalendarFeedController.java`, `J:league/ical/controller/dto/CalendarFeedGraphQLDto.java` (`record CalendarFeedGraphQLDto(String url, boolean isPersonal)`)
- Modify: `J:league/competition/service/OrganizationService.java` + `impl/OrganizationServiceImpl.java` (add batch finder)
- Test: `T:integration/CalendarFeedIntegrationTest.java` (new), `T:league/ical/controller/CalendarFeedControllerTest.java` (new, plain unit test calling the batch methods with mocks)

**Interfaces:**
- Consumes: Task 2 (`IcalFeedTokenCodec.issue`, `IcalUrlBuilder`), `LeagueService.readableLeagueIds`, `GroupMembershipService.findActiveForUserByGroups`, `UserIcalTokenService.getOrCreateIcalToken` (lazy create, as `CurrentUser.icalToken` does today).
- Produces:
  ```graphql
  type CalendarFeed {
    """Absolute https URL. Viewer-specific when isPersonal; never cache across viewers. webcal:// is a scheme swap."""
    url: String!
    """True when the URL embeds a viewer credential; UI must warn 'do not share'."""
    isPersonal: Boolean!
  }
  extend type League {
    """PUBLIC: tokenless for every viewer, members included. UNLISTED: personal for readers. Null for anonymous viewers and non-readers."""
    calendarFeed: CalendarFeed
  }
  extend type Group {
    """Members only; always personal. Null otherwise."""
    calendarFeed: CalendarFeed
  }
  ```
  - `List<Organization> OrganizationService.findAllByIds(Collection<Long> ids)` (`@Transactional(readOnly = true)`).
  - `@BatchMapping(typeName = "League", field = "calendarFeed") Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> leagueCalendarFeed(List<LeagueGraphQLDto>, @ContextValue(required = false) PlaygroundPrincipal)`: anonymous → all null, no calls; `readable = leagueService.readableLeagueIds(ids, principal)`; org slugs from one `findAllByIds`; PUBLIC ∩ readable → tokenless URL, `isPersonal false`; UNLISTED ∩ readable → `issue(principal.id(), LEAGUE, leagueId, icalToken)` (icalToken fetched once per batch), `isPersonal true`; else null. `HashMap` + loop.
  - `@BatchMapping(typeName = "Group", field = "calendarFeed")`: anonymous → null; active membership (one `findActiveForUserByGroups`) → personal URL; else null.

- [ ] **Step 1: Write failing tests** (`CalendarFeedIntegrationTest`, base url `https://api.playground.test`):
  - `publicLeague_tokenlessEvenForMember` (member and stranger both get the same url with no `?token=`, `isPersonal false`).
  - `publicLeague_anonymous_isNull`.
  - `unlistedLeague_personalForMember_nullForStranger` (`isPersonal true`, url matches `…/ical/league/<org>/<league>.ics?token=v1.<memberId>.`). The member is a plain MEMBER added with `addLeagueMember` (not the creator, not an org admin), so readability derives only from `leagueRoles` through the real batch `hasPermission(List)` path. No mocks in this class.
  - `unlistedLeague_orgAdminWithoutMembership_getsPersonalUrl`.
  - `group_personalForMember` (via `myGroups { edges { node { calendarFeed { url isPersonal } } } }` → `isPersonal true`, `…/ical/group/<slug>.ics?token=v1.<memberId>.`). A non-member cannot reach a `Group` object at all (member-only read), so the null branch is pinned by `CalendarFeedControllerTest.groupFeed_noActiveMembership_isNull` (unit, mocked `GroupMembershipService` returns an empty map) and `anonymous_isNull`.
  - `personalUrl_differsPerViewer_andPerOwner` (two members, two leagues → four distinct tokens).
- [ ] **Step 2: Run** `./gradlew test --tests "*CalendarFeedIntegrationTest"` — expect FAIL.
- [ ] **Step 3: Implement** SDL, DTO, `OrganizationService.findAllByIds`, `CalendarFeedController` (C4 is met through `readableLeagueIds`; the field is not object-typed, so B2's allowlist test does not list it).
- [ ] **Step 4: Run** the same — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): server-computed League/Group.calendarFeed (I8)`.

### Task 4: Feed endpoint accepts only feed-scoped tokens

**Files:**
- Modify: `J:league/ical/service/impl/IcalFeedServiceImpl.java` (`leagueFeed` `:144-178`, `groupFeed` `:180-216`, `principalFor` `:218-232`; constructors `:77-127` gain `IcalFeedTokenCodec`)
- Modify: `J:user/service/UserIcalTokenService.java`, `J:user/service/impl/UserIcalTokenServiceImpl.java` (add `findIcalToken`; remove `findUserIdByIcalToken`), `J:user/repository/UserIcalTokenRepository.java` (remove now-unused `findByToken`)
- Modify tests: `T:league/ical/service/impl/IcalFeedServiceImplTest.java:96-115` (stubs), `T:user/service/impl/UserIcalTokenServiceImplTest.java:80-102` (replace `findUserIdByIcalToken` cases with `findIcalToken`), `T:integration/IcalFeedIntegrationTest.java` (feed URLs from `calendarFeed { url }`; strip the base url to a path for `http(...)`), `T:integration/LeaguePersonaJourneyIntegrationTest.java:72,121,212,316-341,354-360`

**Interfaces:**
- Consumes: Task 2 codec, Task 3 URLs.
- Produces:
  - `Optional<String> UserIcalTokenService.findIcalToken(Long userId)` (`@Transactional(readOnly = true)`, never creates; uses `findTokenByUserId`).
  - Feed order per request (I8 step 4): resolve slug → owner (unknown → `IcalCalendar.empty()`); `principalFor(token, kind, ownerId)`: (1) `codec.userIdOf(token)` and `findIcalToken(userId)` (load the user's secret by id), (2)+(3) `codec.verify(...)` over `(kind, ownerId)` from the path, else anonymous; (4) live Cerbos `READ` with that principal (existing `isAllowed`). A missing, invalid or rotated token is **evaluated as anonymous** (PO decision B). For every feed an anonymous viewer cannot read (UNLISTED leagues, all groups), this is the same 200 empty calendar. PUBLIC league feeds keep serving. Log at INFO, once per request, `ical_feed_token_rejected userId={} kind={} reason={}` with reason `MALFORMED` (no userId), `NO_ICAL_TOKEN` or `MAC_MISMATCH`, and `ical_feed_read_denied userId={} kind={}` when a verified principal is denied; never the token or MAC.
  - Raw `icalToken` values in `?token=` stop working (open question 7, accepted pre-launch).

- [ ] **Step 1: Write failing tests.**
  - `IcalFeedServiceImplTest`: `validScopedToken_readsAsUser`, `tokenForOtherOwner_readsAsAnonymous`, `tokenForOtherKind_readsAsAnonymous`, `rawIcalToken_readsAsAnonymous`, `rotatedIcalToken_readsAsAnonymous` (`findIcalToken` returns a new value), `unknownUser_readsAsAnonymous`, `unknownSlug_neverLoadsIcalToken`.
  - `IcalFeedIntegrationTest` (migrated): `publicLeague_servedWithoutAToken` (keep; the "rotated-away token reads as anonymous" assertion now uses a scoped URL fetched before `rotateIcalToken`); `unlistedLeague_everyNonReaderGetsTheSameEmptyCalendar_orgAdminGetsTheGames` (admin uses its `calendarFeed.url`; the stranger case uses the admin's URL with the userId segment swapped to the stranger's id); new `rotation_invalidatesOldPersonalUrls` (UNLISTED: old url → empty calendar identical to the stranger's; refetched url → games); new `groupToken_failsOnAnotherGroup_andOnALeagueFeed` (same body and `Content-Type`/`Cache-Control` as an unknown slug); new `unknownSlug_andBadToken_identicalResponses` (body + headers equal, `Cache-Control` contains `no-store` and `private`); `groupFeed_membershipRotationAndMaterialization` uses `calendarFeed.url`.
  - `LeaguePersonaJourneyIntegrationTest`: replace `icalToken(...)` feed URLs with `calendarFeed { url }` for the same personas; assertions unchanged.
- [ ] **Step 2: Run** `./gradlew test --tests "*IcalFeedServiceImplTest" --tests "*IcalFeedIntegrationTest" --tests "*LeaguePersonaJourneyIntegrationTest" --tests "*UserIcalTokenServiceImplTest"` — expect FAIL.
- [ ] **Step 3: Implement** the service changes and the user-module method swap; remove the orphaned `findUserIdByIcalToken` and `findByToken`.
- [ ] **Step 4: Run** the same plus `./gradlew test --tests "com.wilton.playground.ModularityTests"` — expect PASS.
- [ ] **Step 5: Commit** `feat(leagues): iCal feeds accept only HMAC feed-scoped tokens (I8)`.

### Task 5: Deprecate `CurrentUser.icalToken`

**Files:**
- Modify: `G:user-ical.graphqls:1-22`:
  - `icalToken` (`:7-13`) gets `@deprecated(reason: "Use League/Group.calendarFeed")`. Rewrite its doc: feed URLs no longer accept it, and it is kept only as the rotation handle.
  - The `rotateIcalToken` doc (`:17-20`) currently says "Calendar subscriptions using the old one go empty". Replace that sentence with: "Invalidates every personal `calendarFeed` URL. Private feeds (groups, UNLISTED leagues) go empty; PUBLIC league feeds keep working." (PO decision B, doc fix 2.)
- Test: `T:configuration/graphql/SchemaConventionsTest.java` (or `T:user/controller/UserIcalTokenControllerGraphQlTest.java`)

**Interfaces:**
- Produces: `CurrentUser.icalToken: String! @deprecated(reason: "Use League/Group.calendarFeed")`. Removal is deferred until the calendar UI reads `calendarFeed` (§4 deferred list) — add that sentence to the PR description.

- [ ] **Step 1: Write the failing checks.**
  - `currentUserIcalToken_isDeprecated`: `schema.getObjectType("CurrentUser").getFieldDefinition("icalToken").isDeprecated()` is true, with reason `"Use League/Group.calendarFeed"`.
  - `rotateIcalToken_docMentionsPublicFeedsKeepWorking`: the mutation field's description contains "PUBLIC league feeds keep working" and does not contain "go empty on their next refresh".
- [ ] **Step 2: Run** it — expect FAIL.
- [ ] **Step 3: Edit** the SDL.
- [ ] **Step 4: Run** it plus `./gradlew test --tests "*UserIcalToken*"` — expect PASS.
- [ ] **Step 5: Commit** `docs(user): deprecate CurrentUser.icalToken in favour of calendarFeed (I8)`.

### Task 6: B8 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply`; `git status --porcelain` → no new diff.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee build/b8-test-output.txt` → 0 failures (incl. `ModularityTests`, `PlaygroundApplicationTests`, Cerbos-backed suites).
- [ ] **Step 4: Phase 4 greps:** secrets — the only key-like literals are the local/dev/test HMAC values in `application-local.yaml`, `application-dev.yaml` and `AbstractIntegrationTest` (intended per design); no `System.out`; no new `e.getMessage()` on non-domain exceptions; `grep -rn "token" src/main/java/com/wilton/playground/league/ical --include="*.java" | grep -i "log\."` → no log line prints a token or MAC.
- [ ] **Step 5: Phase 5 diff review:**
  - No V1 change.
  - Config changes are documented in the PR:
    - `playground.api-base-url` is checked into the local, dev and prod profile yamls, with no default.
    - The `playground.ical.feed-hmac-keys.v1` secret comes from env `PLAYGROUND_ICAL_FEEDHMACKEYS_V1` in prod. It is required by the design's fail-fast rule (I8 step 4) and is the only prod env this PR needs.
  - `Cache-Control: no-store, private` is unchanged.
  - The app has no access log of its own.
  - The PR states the infra precondition: "calendar UI ships only after the playground-infra nginx log-format fix (no `?token=` in access logs) is deployed".
  - Manual check before testing subscriptions on dev: verify the `api.dev.sports-playground.fyi` certificate chain is a production (non-staging) cert.
- [ ] **Step 6: Open the PR** with the VERIFICATION REPORT, the open-question-7 note (PO-accepted one-time break of raw-`icalToken` personal URLs; future HMAC key rotations ship as `v2.` without breaking `v1`), and the client gates: "no client UI shows copyable personal URLs until this is deployed, **and** the calendar UI ships only after the playground-infra nginx log-format fix is deployed."

---

## Open issues for the design

1. **`CreateScheduledGameRowResult` vs B3's `SchemaConventionsTest`.** B3 ships the `Result`-suffix rule with allowlist {GameResult, SendGameInvitationItemResult}, but the rename lands in B7, so B3's test fails on merge unless B3 temporarily allowlists `CreateScheduledGameRowResult`. B7 Task 1 removes it. The B3 planner must know.
2. **Invitation/InviteLink user fields have no resolvers today** (`invitedBy: User!`, `createdBy: User!` null-bubble). Not in the design; B7 Task 4 adds `BatchUserResolver` mappings because the I5 listings are unusable without them. Needs design acknowledgement.
3. **C3 vs record DTOs.** `InvitationGraphQLDto`/`InviteLinkGraphQLDto` are records reachable from `notificationEvents`; a `@BatchMapping` on `owner` keyed by them caches across pushes. B7 overrides their `equals`/`hashCode` to identity. Alternative: convert them to classes.
4. [superseded by U4: logos resolve by owner through `getCurrentByOwners`; no carrier id, no `findPermanentByIds`] **N7 "drop the DTO fields" / "reuse the User.profilePicture loader".** The batch needs `logoResourceId`, so it stays as a Java-only carrier (C8). The profile-picture loader is keyed by owner, while logos are keyed by resource id, so B7 adds `ResourceService.findPermanentByIds` and a new `league → resource` module edge. "SDL snapshot test" is read as schema assertions in `SchemaConventionsTest`.
5. **InviteLink listing query.** The `includeInactive=false` filter (ORs on expiry and uses) cannot be a derived query, and keyset scrolling does not work with string `@Query`, so B7 uses `JpaSpecificationExecutor.findBy(...).scroll(...)`. Also decided: explicit `status: null` lists all statuses; the `SENT` listing excludes overdue-unswept rows, so `EXPIRED` lists only swept rows for up to an hour.
6. **Email-only rejection side effects.** Tests that create email invitations through `sendInvitations` must insert rows by SQL after B7 (only `InvitationIntegrationTest` today; B2.8's N9 tests already do). `addLeagueMember`/`addGroupMember` with an email recipient still throw `UnsupportedOperationException` (INTERNAL_ERROR), and the design doesn't cover that path. The whole batch is rejected when any recipient is email-only.
7. **I8 invalid-token behaviour. Resolved (PO, B):** a bad or rotated token is evaluated as anonymous. Design I8 step 4 should be reworded to "is evaluated as anonymous; for every feed an anonymous viewer cannot read, this is the same empty calendar". B8 Task 5 fixes the matching `user-ical.graphqls` wording.
8. **`League.calendarFeed` for anonymous viewers of PUBLIC leagues.** The SDL text says null for anonymous viewers, and B8 follows it. The tokenless URL is public anyway, so returning it would also be defensible.
9. **Base URL. Resolved (PO, D):** the property is `playground.api-base-url`. The values come from playground-infra `lib/config.ts` and `nginx.conf`:
   - local: `http://localhost:8080`
   - dev: `https://api.dev.sports-playground.fyi`
   - prod: `https://api.sports-playground.fyi`

   There is no default, so startup fails if it is unset. Design I8 step 1 should rename `playground.ical.public-base-url` to match.
10. **Tokens in access logs. Precondition (nginx):** the app has no access log of its own. playground-infra's nginx logs `"$request"`, `?token=` included, to CloudWatch, and a separate playground-infra PR is fixing that. **The calendar UI ships only after that infra log-format fix is deployed.** B8 itself can deploy first: no client builds feed URLs yet.11. **I7 details the design leaves open.** These are decided in Task 8/9 and need confirming:
    - **Error codes:** `REQUIRED`, `OUT_OF_RANGE`, `TOO_FAR`, `BEFORE_DTSTART` (the last is an addition, Review Focus 4).
    - **`DTSTART` as the field:** used when only `dtstart` changes and pushes the stored end date past 5 years.
    - **`byDay` on output:** lists the effective days, never empty.
    - **End of day:** `untilDate` is converted at 23:59:59 local time.
    - **`RRuleInvalidException`:** stays internal for stored-rule parse failures.
12. **Exhausted link → null and `status` always SENT.** N4 is in B2 and I5 is in B7, and both mention this. B7 Task 6 pins it with a test that may pass on first run if B2 already did it.
13. **`isAllowedMany` return type** is not given in the design. This plan assumes it mirrors `PermissionService.hasPermission`'s list overload.
14. **HMAC key rotation. Resolved (PO, Q7):** the keyring is indexed by the token's version prefix, so rotation is "add `v2`, wait, drop `v1`" with no break. The one-time break of today's raw-`icalToken` feed URLs is accepted. Design I8 step 4 should replace the single `playground.ical.feed-hmac-key` with the `feed-hmac-keys` map.
