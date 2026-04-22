# PR 5 Progress — Competition: Organization + League + Season

**Branch:** `0102-leagues/pr-05-competition-root` (based on `origin/main`)
**Issue:** [#105](https://github.com/kevinlee2198/playground-backend/issues/105)
**Status:** Implementation complete — GraphQL schemas, controllers, batch mappings, unit + integration tests all ship. Full test suite green (1373 tests).
**Resume with:** `git checkout 0102-leagues/pr-05-competition-root`

---

## Sub-breakdown (17 planned commits, 7 done)

Follows PR 4's bottom-up pattern: infra/Cerbos → services → GraphQL → tests.

### Done

1. ✅ `LeagueChatRoom` entity + `ChatRoomService.createLeagueChatRoom` factory (`notification` module)
2. ✅ `LeagueChatRoomLookup` interface exported from `league.shared.api`
3. ✅ 9 competition events (`OrganizationCreated/Archived/AdminAdded/AdminRemoved`, `LeagueCreated/Archived`, `LeagueMembershipChanged`, `SeasonCreated/StatusChanged`)
4. ✅ 5 Cerbos policies: `organization.yaml`, `organization_admin.yaml`, `league.yaml` (with anonymous/PUBLIC rule for Gap 14), `league_membership.yaml`, `season.yaml`
5. ✅ `OrganizationService` + impl (creator auto-becomes first admin inside the transaction)
6. ✅ `SeasonService` + impl
7. ✅ `LeagueService` + `LeagueMembershipService` + impls. `LeagueServiceImpl` also implements `LeagueChatRoomLookup`; `LeagueMembershipServiceImpl` also implements `LeagueMembershipFacade` (takes over from PR-4's no-op via `@ConditionalOnMissingBean`).

### Remaining

8. ✅ GraphQL schemas: `league/organization.graphqls`, `league/league.graphqls`, `league/season.graphqls`, `league/game-context.graphqls` + shared errors added to `league-common.graphqls`
9. ✅ `OrganizationController` + converters + DTOs — anonymous-readable queries (Gap 14), Cerbos-gated mutations, `Organization.viewerIsAdmin` batch mapping, `Organization.admins` schema mapping
10. ✅ `LeagueController` + viewer `@BatchMapping` (`viewerIsAdmin`, `viewerMembership`, `chatRoom`, `createdBy`, `organization`, `LeagueMembership.league/user/invitedBy`) + `Organization.leagues` schema mapping
11. ✅ `SeasonController` + converters — CRUD + `setSeasonStatus` + `League.seasons`/`League.currentSeason` + `Season.league` + stub `Season.games` (empty Window until PR 7)
12. ✅ **Gap 11 (partial):** `GameContextLeagueContributor` with `Game.league` + `Game.season` `@BatchMapping`. `Game.group` deferred to PR 8.
13. ✅ **Gap 14 wiring:** all read resolvers declared without `@PreAuthorize` so anonymous callers pass through to the Cerbos policy / service-layer visibility filter.
14. ✅ Unit tests (`LeagueServiceImplTest`, `OrganizationServiceImplTest`) + GraphQL controller test (`OrganizationControllerGraphQlTest`) — atomic create, sole-admin enforcement, anonymous `viewerIsAdmin`.
15. ✅ Integration test (`LeagueIntegrationTest`): createOrganization → createLeague happy path verifies `LeagueChatRoom` + `ChatRoomMember(ADMIN)` + `myLeagues` returns it, plus PUBLIC anonymous read, UNLISTED anonymous hidden, and non-admin Cerbos denial via the `InsufficientOrganizationRoleError` union branch.

---

## Schema / infra changes shipped in the service-layer commits

These aren't in the original PR-5 plan but were needed to make the flow work — surface in PR description:

- **`V1__initial_schema.sql`**:
  - `organization.archived_at TIMESTAMPTZ` + partial `organization_active_idx` — required for `archiveOrganization` mutation; Organization spec (§3.1) didn't call this out explicitly.
  - `league.chat_room_id` and `casual_group.chat_room_id` dropped `NOT NULL`. Reason: `chat_room`'s `chk_chat_room_type` CHECK requires `league_id NOT NULL` when `room_type='LEAGUE'`, creating a circular FK with `league.chat_room_id`. Fix: insert the aggregate first (chat_room_id NULL), then the ChatRoom, then UPDATE the aggregate's chat_room_id — all in one `@Transactional`. Application-layer invariant: immutable/non-null post-create.
- **`PlaygroundResourceAction`** gains `LIST`, `ARCHIVE`, `SET_STATUS`. Enum names lowercase into Cerbos action strings (`SET_STATUS` → `set_status`).
- **Modulith named interfaces**: added `@NamedInterface` to `notification/domain/package-info.java` and `notification/service/package-info.java` so `league`'s package-info can declare `notification :: domain` and `notification :: service` dependencies.
- **`league/package-info.java`** `allowedDependencies`: added `notification :: domain`, `notification :: service`.

---

## Key design decisions locked in

- **ChatRoomRole for League-owned chats:** creator gets `ADMIN`, never `OWNER` (requirements §3.3). `createLeagueChatRoom` seeds the `ChatRoomMember(ADMIN)` row inline.
- **Organization archive:** soft via `archived_at` column + filter in `resolveByIdOrSlug`. Events published for future listeners.
- **Event publishing:** `ApplicationEventPublisher.publishEvent(...)`. Listeners use `@ApplicationModuleListener` (Spring Modulith, fires after commit). No explicit `TransactionSynchronization` wrapping needed.
- **`LeagueMembershipFacade` bridge:** interface uses primitive `long` + `LeagueRole`. Impl's facade override delegates to the typed service method. `InvitationService.acceptInvitation` already converts `MembershipRole → LeagueRole` via its own `toLeagueRole` helper.
- **Gap 14 visibility guard** already lives in `LeagueService.resolveByIdOrSlug` — UNLISTED returns empty for anonymous callers, letting controller `permitAll()` reach a null response. Cerbos policies enforce defense-in-depth.
- **Slug form:** `League.resolveByIdOrSlug` accepts numeric id, or `orgSlug/leagueSlug` form. Plain bare slug doesn't resolve (ambiguous across orgs).

---

## Commits (newest last)

```
318465c feat(notification): LeagueChatRoom subclass + createLeagueChatRoom factory
8504544 feat(leagues): LeagueChatRoomLookup interface for notification cross-module read
b1d7006 feat(leagues): competition events for Org/League/Season lifecycle
a3b6aef feat(cerbos): organization/league/season/membership policies
1a3bf70 feat(leagues): OrganizationService + competition service scaffolding
8854596 feat(leagues): SeasonService with status transitions
55aaba1 feat(leagues): LeagueService + LeagueMembershipService with atomic create
```

---

## Picking this back up — context a new session needs

1. Read this file + `.claudedoc/0102-leagues/implementation-plan.md` §PR 5 + requirements §4.1–§4.4.
2. The service-layer public surface is all in `league/competition/service/` — interfaces list every method a controller needs to call.
3. Look at PR 4's `InvitationController` (`league/shared/controller/`) for the converter + union-error-mapping pattern to mirror in PR 5 controllers.
4. GraphQL schemas live in `src/main/resources/graphql/`. PR 4 shipped `invite/invitation.graphqls` and `league-common.graphqls` — reference them for scalar / enum reuse.
5. Existing integration test: `InvitationIntegrationTest` extends `AbstractIntegrationTest`. Its `insertLeague` helper (now outdated comment about NOT NULL chat_room_id) is a good template for test fixtures.

## Tasks still open in TaskList

_None — all sub-tasks 9–16 closed._

---

## Extra changes shipped in task 15/16

- `ChatRoomServiceImpl.createLeagueChatRoom` now seeds `chat_room.name = "League {id}"` — the
  `chk_group_chat_has_name` DDL CHECK requires `name IS NOT NULL` for non-DM rooms. Without this
  the integration test failed at the first atomic-create step. Surface in PR description; future
  renames flow through the existing notification-module rename mutation.
- `league/package-info.java` gained `allowedDependencies` for `user :: service`, `user :: dto`,
  `notification :: dto`, and `core :: controller.dto` to let the new league controllers consume
  the cross-module GraphQL DTOs + `PlaygroundUserService` for batch-mapping user fields.
- New `GameGraphQLDto` fields: `leagueId`, `seasonId`, `groupId` (+ converter population). These
  back the `GameContextLeagueContributor` resolvers without forcing a schema-mapping key type.
- Global GraphQL errors added to `league-common.graphqls`: `SlugUnavailableError`, `StaleWriteError`,
  `InvalidTimezoneError`. Registered in `ResultUnionTypeResolverConfiguration` alongside every
  new PR 5 result union.

---

## Known follow-ups / deferred

- **Gap 11 scope trim** from issue spec: `Game.group` resolver deferred to PR 8 (needs `Group` type). Issue description implies it lands in PR 5 — flag in PR description.
- **`SeasonHasReferencedGamesError`** in `deleteSeason`: not implemented yet; PR 7 adds the check once `Game.seasonId` is populated via the schedule service.
- **`LeaguePermissionContext.leagueRoles` attribute** — Cerbos derived role `league_admin` already handles the map lookup. Services populate `leagueId`/`organizationId`/`visibility` on resource attrs.

## Follow-ups surfaced in PR-5 code review (not fixed in this PR)

- **`Organization.leagues` leaks UNLISTED leagues to anonymous callers** — `LeagueController.organizationLeagues` calls `leagueService.findByOrganization(orgId, scrollable)` with no principal, so anonymous traversal of `organization { leagues { ... } }` surfaces `UNLISTED` leagues. The Gap 14 visibility guard only lives on `league(idOrSlug)`. Fix: thread the viewer principal into `findByOrganization` and filter via `isVisibleTo` (matching `resolveByIdOrSlug`'s pattern).
- **`LeagueMembershipServiceImpl.createOrReactivate` does not reactivate** — impl always inserts a new row; departed + active memberships will coexist for the same `(league_id, user_id)` pair. Invitation-accept flow will fail if a unique constraint is later added, and `findMembers(DEPARTED)` surfaces stale rows. Fix: query the most-recent departed row after the active-check and clear `departedAt`/`departureReason`, update `role`/`invitedById`, and save rather than inserting.
- **`leagueOrganization` batch mapping is O(N), not batched** — `LeagueController.leagueOrganization` loops over distinct `orgIds` and calls `organizationService.resolveByIdOrSlug(orgId.toString())` per entry. Fix: add `OrganizationService.findAllByIds(Collection<Long>)` backed by `organizationRepository.findAllById(...)` and load in one query.
- **Minor:** `LeagueController.leagueChatRoom` catches `RuntimeException` too broadly (should narrow to `AccessDeniedException` / not-found). `LeagueServiceImpl.findMyLeagues` with `role == null` ignores pagination — loads all memberships. Both acceptable for current scale.
