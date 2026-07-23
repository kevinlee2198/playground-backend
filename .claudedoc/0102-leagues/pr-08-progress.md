# PR 8 — Casual: Group + GroupMembership + GroupPlayer + chat provisioning

**Branch:** `0102-leagues/pr-08-casual-groups` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 8
**Requirements ref:** §3.9–3.11, §3.20, §4.1 (Group queries), §4.5, §4.8, §15.5
**Depends on:** PR 1 (domain + schema, merged), PR 4 (invitations, merged). Mirrors PR 5 (`League`).
**Status:** **Implemented** — steps A–G complete; every step passed the verification gate plus a
pre-commit code-reviewer + code-simplifier subagent pass (no blockers/should-fixes anywhere). See
§9 for implementation notes, deferred follow-ups, and the PR description draft.

This PR adds the **service + controller + Cerbos + chat-provisioning** layer on top of the
already-built casual `Group` domain. It is the casual-track mirror of PR 5 (`League`).

> **Review incorporated:** a design review verified every §1 inventory claim against the code and
> found 2 blockers + 5 should-fixes + nits. All are folded into the sections below; the material
> corrections are: **member-only Group reads via a live Cerbos `read` check** (§3.2, was "mirror
> League" which actually leaks UNLISTED reads to any authenticated user), **`createOrReactivate` is
> create-or-return-active, not reactivate-departed** (§4, §6), the **exact event record shape** (§2),
> **`LastAdminError` needs a `groupId`** (§2), **new repo methods + `ResourceKinds` constants** assigned
> to their steps (§2, §5), the **archive-cascade covered by a unit test in PR 8 with the integration
> test deferred to PR 9** (§4, §6), and **`GroupArchivedError` dropped** as speculative (§8).

---

## 1. What already exists (DO NOT recreate)

The reality check + review confirmed PR 1 landed far more than "just entities". Everything below is on `main`:

**Domain (`league/casual/domain/`)** — `Group` (`@Table("casual_group")`, extends `AbstractAuditingEntity<Long>`,
implements `InvitationOwner`, `getOwnerType() → OwnerType.GROUP`, has nullable `chatRoomId`, `@Version version`,
`createdByUserId` mapped to col `created_by_id`), `GroupMembership` (no `@Version`), `GroupPlayer` (nullable `userId`),
`GroupRole{ADMIN,MEMBER}`, `GroupStatus{ACTIVE,ARCHIVED}`, `GroupVisibility{UNLISTED}` (single value).

**Repositories (`league/casual/repository/`)**
- `GroupRepository`: `findBySlug`, `existsBySlug`.
- `GroupMembershipRepository`: `findByGroupIdAndUserIdAndDepartedAtIsNull`, `findByGroupIdAndDepartedAtIsNull`,
  `findByUserIdAndDepartedAtIsNull`, `countByGroupIdAndRoleAndDepartedAtIsNull`.
- `GroupPlayerRepository`: `findByGroupIdAndUserIdAndStatusNot`, `findByGroupId`, `findByGroupIdAndStatus`.
- `GameSeriesRepository`: `findByGroupIdAndStatus(groupId, status)` — **exists today** (used by archive cascade).

> These are the **PR-1 seed** methods. PR 8 must **add** the windowed/keyset query methods the read
> connections need (see §2 "Repository additions") — §1 is not a claim that the repos are complete.

**Exceptions (`league/exception/`)** — `GroupNotFoundException(Long id)`, `GroupArchivedException(Long id)`,
`GroupPlayerNotFoundException(Long id)`, `InsufficientGroupRoleException(Long groupId, String requiredRole)`.
Shared: `SlugUnavailableException(getSlug())`, `InvalidTimezoneException`, plus an optimistic-lock/stale-write and
`LastAdmin` concept already used by League.

**Seams / infra already wired**
- `league/shared/api/GroupMembershipFacade.java` — interface with a **no-op default** `createOrReactivate(long groupId,
  long userId, GroupRole role, long invitedById)`, made the fallback by `LeagueFacadeDefaultConfiguration` via
  `@ConditionalOnMissingBean`. PR 8 provides the real implementing bean, which automatically takes over.
  `InvitationServiceImpl.acceptInvitation` (~L233) already calls this facade and correctly skips player creation for GROUP.
- `league/shared/service/SlugGenerationService.generateSlug(name, OwnerType, SlugAvailabilityChecker)` — Group uses
  global uniqueness: `candidate -> !groupRepository.existsBySlug(candidate)`, `OwnerType.GROUP`.
- Cerbos derived roles `group_admin` / `group_member` **already defined** in `cerbos/policies/derived_roles_league.yaml`
  (derivedRoles name `league_roles`); `group_admin` resolves from `groupId` alone (`derived_roles_league.yaml:57–65`).
- Principal attribute `groupRoles` **already loaded + wired** via `LeaguePrincipalAttributeContributor.loadGroupRoles`
  and `LeaguePermissionContext.buildPrincipal` (puts `groupRoles`), and `LeaguePermissionContext.ownerAttributes`
  already maps `OwnerType.GROUP → groupId`.
- **DB schema fully migrated** in `V1__initial_schema.sql`: `casual_group`, `group_membership` (partial unique
  `(group_id,user_id) WHERE departed_at IS NULL`), `group_player`, `game_series`, and the `chat_room` table already
  reserves `room_type='CASUAL_GROUP'` + a `group_id` FK column + `chat_room_group_uidx` + `chk_group_chat_has_name`.
  **NO Flyway change in PR 8.**

---

## 2. What PR 8 adds

### Services (`league/casual/service/` + `impl/`)
- **`GroupService`** — `createGroup`, `updateGroup` (`@Version`/expectedVersion), `archiveGroup` (cascade),
  `resolveByIdOrSlug(idOrSlug, principal)` (**member-only read gate — see §3.2**), `findMyGroups(principal, roleFilter,
  Scrollable)`. Impl also `implements GroupChatRoomLookup`. Takes `PlaygroundPrincipal` (not a raw userId), mirroring League.
- **`GroupMembershipService`** — `addMember` (admin-gated), `promoteToGroupAdmin`, `demoteFromGroupAdmin`,
  `removeGroupMember`, `leaveGroup`, `createOrReactivate` (auth-free; **create-or-return-active — see §4**),
  `findMembers(groupId, role, MembershipState, Scrollable): Window<GroupMembership>`. Impl also `implements GroupMembershipFacade`.
- **`GroupPlayerService`** — `createPlaceholderPlayer`, `updatePlaceholderPlayer`, `deletePlaceholderPlayer`,
  `removeGroupPlayer`, `findPlayers(groupId, status, Scrollable): Window<GroupPlayer>`.

### Repository additions (assign to the step that first needs them — §5)
- `GroupRepository`: `findByIdIn(ids)` for the `myGroups` two-step (window memberships → load groups). *(step C)*
- `GroupMembershipRepository`: windowed/keyset queries backing `findMembers` and `findMyGroups` — mirror
  `LeagueMembershipRepository`'s window methods (by-group + optional role + ACTIVE/DEPARTED state; by-user + optional role). *(steps C/D)*
- `GroupPlayerRepository`: windowed query backing `findPlayers` (by-group + optional status). *(step E)*
- `ResourceKinds`: add `GROUP`, `GROUP_MEMBERSHIP`, `GROUP_PLAYER` (the constants file currently has no group kinds). *(step A)*

### Notification-module chat contribution (mirror `LeagueChatRoom` exactly)
- `notification/domain/CasualGroupChatRoom.java` — `@Entity @DiscriminatorValue("CASUAL_GROUP")` extends `ChatRoom`,
  adds `@Column("group_id") Long groupId` + getter/setter. (Sibling: `LeagueChatRoom` `@DiscriminatorValue("LEAGUE")`.)
- `ChatRoomService.createCasualGroupChatRoom(Long groupId, Long creatorUserId): CasualGroupChatRoom` + impl in
  `ChatRoomServiceImpl` — mirror `createLeagueChatRoom` (`ChatRoomServiceImpl` ~L230–243): set a non-null name
  (e.g. `"Group " + groupId` — `chk_group_chat_has_name` requires it), `chatRoomRepository.save`, then
  `createChatRoomMember(saved, ChatRoomRole.ADMIN, creatorUserId)`. **No Cerbos here** (authorized at group layer).
- `league/shared/api/GroupChatRoomLookup.java` — `Long getChatRoomId(long groupId)`, implemented by `GroupServiceImpl`
  (mirror `LeagueChatRoomLookup` on `LeagueServiceImpl`).

### Events (`league/casual/event/`) — mirror `LeagueMembershipChangedEvent`'s exact shape
- `GroupCreatedEvent(Long groupId, Long chatRoomId, Long createdById)` (3rd component named `createdById`, matching `LeagueCreatedEvent`)
- `GroupArchivedEvent(Long groupId, List<Long> cascadedSeriesIds)`
- `GroupMembershipChangedEvent(Long groupId, List<MembershipAdded> added, List<Long> removedUserIds, List<RoleChange> roleChanges)`
  with nested `record MembershipAdded(Long userId, GroupRole role)` and `record RoleChange(Long userId, GroupRole newRole)`.
  (This matches `LeagueMembershipChangedEvent` — `added` is a record list, `removed` is a **`List<Long>` of userIds**,
  role changes are `RoleChange`. PR 11's listener consumes both events symmetrically.)

**Deferred (NOT in PR 8):** `GroupPlayerAddedEvent` / `GroupPlayerRemovedEvent`. No listener consumes them (placeholders
don't sync to chat), so per CLAUDE.md "no speculative code" they are omitted. Revisit if PR 11 needs them.

### Controllers / converters / DTOs (new `league/casual/controller/**` tree)
Three focused controllers (one per service), mirroring `LeagueController`'s style (return type `Object` = the GraphQL
union; each typed exception → a distinct `*Error` union-member DTO; `@PreAuthorize("isAuthenticated()")` +
`@MutationMapping`/`@QueryMapping`/`@SchemaMapping`/`@BatchMapping`; keyset connections via `ScrollSubrange` +
`GraphQLScrollUtil` → `Window`):
- `GroupController` — mutations `createGroup`, `updateGroup`, `archiveGroup`; queries `group(idOrSlug)`, `myGroups`;
  field resolvers `chatRoom`, `viewerIsAdmin`, `viewerMembership`, `members` (windowed, `GroupMembershipStatus` arg),
  `players` (windowed, `PlayerStatus` arg), `createdBy` (via `BatchUserResolver`).
- `GroupMembershipController` — `addGroupMember`, `promoteToGroupAdmin`, `demoteFromGroupAdmin`, `removeGroupMember`, `leaveGroup`.
- `GroupPlayerController` — `createGroupPlaceholderPlayer`, `updateGroupPlaceholderPlayer`, `deleteGroupPlaceholderPlayer`, `removeGroupPlayer`.

Converters (`league/casual/controller/converter/`, each a `Converter<A,B>` `@Component`): `CreateGroupInputGraphQLDtoToCreateGroupRequest`,
`UpdateGroupInputGraphQLDtoToUpdateGroupRequest`, `GroupToGroupGraphQLDto`, `GroupMembershipToGroupMembershipGraphQLDto`,
`GroupPlayerToGroupPlayerGraphQLDto`, plus player-input converters. DTOs (`.../controller/dto/` + `dto/error/`):
`Create/Update/ArchiveGroupResponseGraphQLDto`, `GroupGraphQLDto`, `GroupMembershipGraphQLDto`, `GroupPlayerGraphQLDto`,
a `GroupMembershipStatus{ACTIVE,DEPARTED}` DTO enum (mirror `LeagueMembershipStatus` + the internal `MembershipState`),
and error DTOs `GroupNotFoundError`, `InsufficientGroupRoleError` (reuse shared `SlugUnavailableError`,
`InvalidTimezoneError`, `StaleWriteError`, `LastAdminError`). **`GroupArchivedError` is NOT added — see §8.**

**`LastAdminError` needs a `groupId`.** The shared type (`graphql/league/organization.graphqls:174`) is
`{message, organizationId: ID, leagueId: ID}` and the Java record is `(String, Long, Long)` — no group slot. Add a
nullable `groupId: ID` to the schema type + a `Long groupId` to the record, and update the existing positional call
sites (organization/league) to pass `null` for it. *(step D)*

### GraphQL schema — `src/main/resources/graphql/group/group.graphqls` (new dir + file)
Mirror `graphql/league/league.graphqls`:
- Enums `GroupRole`, `GroupStatus`, `GroupVisibility`, `GroupMembershipStatus{ACTIVE,DEPARTED}` (docstrings).
- `type Group implements Node` — id, slug, name, sportType, sportSubtype, description, visibility, status, timezone,
  logoResourceId, createdBy, `chatRoom: ChatRoom!`, `viewerIsAdmin: Boolean!`, `viewerMembership: GroupMembership`,
  `members(role, status, first, after): GroupMembershipConnection!`, `players(status, first, after): GroupPlayerConnection!`.
- `type GroupMembership implements Node`, `type GroupPlayer implements Node`, connection types (Relay, **no totalCount**).
- Inputs: `CreateGroupInput` (**requires `timezone`**; `visibility` defaults `UNLISTED`), `UpdateGroupInput` (`expectedVersion: Long`),
  membership inputs, `CreateGroupPlaceholderPlayerInput` / update / remove inputs.
- Per-mutation `*Response` + result `union`s, error types implementing the shared `Error` interface.
- `extend type Query`: `group(idOrSlug: ID!): Group`, `myGroups(role: GroupRole, first, after): GroupConnection!`.
- `extend type Mutation`: the 3 + 5 + 4 mutations above.
- **Deferred fields (their owning PRs):** `Group.gameSeries` (PR 9), `Group.games` (PR 9), `Group.invitations` /
  `Group.inviteLinks` (invitation-read follow-up; League defers these too — absent from `league.graphqls`). Do not add them in PR 8.

### Cerbos policies (3 new, `cerbos/policies/`) — import existing `league_roles` derived roles
- `group.yaml` (resource `group`): `create` → `roles: [user]` with **no condition** (mirror `organization.yaml`; rely on
  the `@PreAuthorize("isAuthenticated()")` on the mutation — groups have no parent org); `read` + `list` (paired, like
  every sibling policy) → `group_member` OR `group_admin` only (**no PUBLIC branch** — `GroupVisibility` is UNLISTED-only);
  `update` + `archive` → `group_admin`. **The `read` rule is a live gate — `GroupServiceImpl` calls it (§3.2).**
- `group_membership.yaml`: `read` + `list` → `group_member` + `group_admin`; `add`/`remove`/`promote`/`demote` → `group_admin`;
  `leave` → self (`R.attr.userId == request.principal.id`).
- `group_player.yaml`: `read` + `list` → `group_member` + `group_admin`; `create`/`update`/`delete`/`remove` → `group_admin`.

Service calls build a `group` `PermissionResource` carrying `groupId` via
`LeaguePermissionContext.assertAllowed`/`isAllowed(principal, resource, action)`, exactly as `LeagueServiceImpl` does for `league`.

---

## 3. Critical correctness rules — the two authorization gates

### 3.1 Write gate: `addMember` admin-check (learned from PR-7 followup #130)
The PR-7 followup discovered `addLeagueMember` shipped with **no Cerbos check** (any authenticated user could add members
to any league). **Do not repeat that here.** The fix is already in the *current* League code (`LeagueMembershipServiceImpl.addMember`,
~L99–105) — mirror it:
- `addGroupMember` mutation → `GroupMembershipService.addMember(groupId, userId, role, principal)` which **authorizes the
  caller as `group_admin`** (Cerbos `add` on `group_membership`, resource carries `groupId`) **before** any write, then
  delegates to `createOrReactivate`. The controller's `catch (AccessDeniedException) → InsufficientGroupRoleError` mapping must be live.
- `createOrReactivate(...)` (the `GroupMembershipFacade` impl) stays **auth-free** — it is the invitation-accept path
  (self-join via token; invitee is authorized by the invitation, not an admin role), running inside the invitation system tx.

`LastAdminError` guards `leaveGroup`, `removeGroupMember`, and `demoteFromGroupAdmin` (use
`countByGroupIdAndRoleAndDepartedAtIsNull(groupId, ADMIN)` — block removing/demoting the sole remaining admin).
For `demoteFromGroupAdmin`, run the **Cerbos admin check before** the sole-admin count check (auth-first — League runs the
count first, which lets a non-admin probe "is there exactly one admin?" via the error branch; we tighten it here).

### 3.2 Read gate: Group reads are **member-only** (do NOT copy League's `isVisibleTo`)
League's read path is **not** what the Cerbos `read` rule implies: the only `READ` Cerbos check in the module is
`SeasonServiceImpl:182`, and league reads actually go through `LeagueServiceImpl.isVisibleTo` (L309–314), which returns
`true` for **any non-anonymous principal** on an UNLISTED league — so League's `read` policy is effectively dead and any
logged-in user can read an UNLISTED league + its members. That is **wrong for Group**: `GroupVisibility` is UNLISTED-only
and design §12.4 says "all Groups: only members."
- `GroupServiceImpl.resolveByIdOrSlug` performs a **live Cerbos `read`** check (build a `group` resource with `groupId`,
  call `permissionContext.isAllowed(principal, resource, READ)`); return empty (→ `group(idOrSlug)` yields `null`, treated
  as 404) when denied. This makes `group.yaml`'s member/admin `read` rule the real source of truth.
- Because `group(idOrSlug)` returns `null` for non-members, the `Group.members` / `Group.players` field resolvers are
  unreachable for non-members — no separate roster leak.
- **Test:** integration test asserting a non-member gets `null` from `group(idOrSlug)` (and cannot page `members`), while a member gets the group.

> Out-of-scope observation (surfaced by the review): League's own UNLISTED read (`isVisibleTo`) looks too permissive for
> a private-ish visibility. Not touched here; flag for a possible league follow-up.

---

## 4. `createGroup` / `archiveGroup` flows (copy `LeagueServiceImpl`)
`createGroup` — `@Transactional`, mirror `createLeague` (~L90–150):
1. Validate timezone (IANA), Cerbos `create` check on `group` resource.
2. Slug: `slugGenerationService.generateSlug(name, OwnerType.GROUP, c -> !groupRepository.existsBySlug(c))`.
3. Insert `Group` with `chatRoomId = null`, `status = ACTIVE`, `createdByUserId = principal.id()` → save.
4. `CasualGroupChatRoom room = chatRoomService.createCasualGroupChatRoom(saved.getId(), principal.id());`
   `saved.setChatRoomId(room.getId()); saved = groupRepository.save(saved);` (two-phase FK backfill in one tx).
5. Creator `GroupMembership(role=ADMIN, invitedById=self, acceptedAt=now)` → save.
6. Publish `GroupCreatedEvent(groupId, chatRoomId, createdById)` + `GroupMembershipChangedEvent(groupId, [MembershipAdded(creator, ADMIN)], [], [])`.

`createOrReactivate` (facade + typed) — mirror `LeagueMembershipServiceImpl` L65–95 **exactly**: it is
**create-or-return-active**, NOT reactivate-departed. `findByGroupIdAndUserIdAndDepartedAtIsNull`; if a non-departed row
exists, return it; else insert a **new** `GroupMembership(acceptedAt=now)` and publish `GroupMembershipChangedEvent`.
(Departed rows are left as history; the partial unique index permits multiple departed rows, so there is no single
"the departed row" to revive.) Provide both the primitive-long facade bridge and the typed method.

`archiveGroup` — Cerbos `archive` (`group_admin`); idempotent early-return if already `ARCHIVED`; set `ARCHIVED`;
**cascade** — `gameSeriesRepository.findByGroupIdAndStatus(groupId, ACTIVE)`, set each to `ENDED`, `saveAll`, collect ids;
publish `GroupArchivedEvent(groupId, cascadedSeriesIds)`. (Mirror `LeagueServiceImpl.archiveLeague`; the find+saveAll in one
tx is safe — `GameSeries` has `@Version`.)

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Deliverable |
|---|---|
| **docs** | This spec doc (with review incorporated) committed. |
| **A** | Events (`league/casual/event/`, exact shapes per §2) + 3 Cerbos policies + `ResourceKinds.GROUP/GROUP_MEMBERSHIP/GROUP_PLAYER`. Additive. |
| **B** | `CasualGroupChatRoom` entity + `ChatRoomService.createCasualGroupChatRoom` + impl + `GroupChatRoomLookup` interface. Unit test for the factory. |
| **C** | `GroupService` + impl (create/update/archive/**member-only resolve**/myGroups) + `GroupRepository.findByIdIn` + windowed membership query for myGroups + implements `GroupChatRoomLookup`. `GroupServiceImplTest`. |
| **D** | `GroupMembershipService` + impl (admin-gated `addMember`, promote/**auth-first demote**/remove/leave, create-or-return-active `createOrReactivate`, `findMembers` + backing windowed repo query) + `LastAdminError` `groupId` slot + implements `GroupMembershipFacade`. `GroupMembershipServiceImplTest`. |
| **E** | `GroupPlayerService` + impl (4 placeholder mutations, `findPlayers` + backing windowed repo query). `GroupPlayerServiceImplTest`. |
| **F** | `group/group.graphqls` + 3 controllers + converters + DTOs (`GroupMembershipStatus`) + error DTOs + field resolvers. GraphQL controller tests. |
| **G** | `GroupIntegrationTest` (Testcontainers) + finalize this doc + PR description draft. |

---

## 6. Testing (four layers, per CLAUDE.md)
- **Unit** (JUnit5 + Mockito, `MockitoAnnotations.openMocks(this)` + manual ctor injection, `@Nested`, AssertJ):
  `GroupServiceImplTest` — slug-collision `-2..-99` then error; **archive cascades ACTIVE GameSeries → ENDED + event**
  (unit-level, mock repo — this is the primary cascade coverage since the IT can't seed one, see below); atomic chat-room
  backfill; **member-only read** (`resolveByIdOrSlug` returns empty when Cerbos denies). `GroupMembershipServiceImplTest`
  — **non-admin `addMember` denied before any write / no event**; admin creates ACTIVE membership; `LastAdminError` on
  sole-admin leave/remove/demote; **`createOrReactivate` returns the existing active row and inserts a new row when none
  active (does NOT touch departed rows)**; demote is auth-first. `GroupPlayerServiceImplTest`.
- **GraphQL controller** (`@GraphQlTest` extending `AbstractGraphQlTest`, `setAuthentication()`, `stubNoBlockedUsers()`):
  `GroupControllerGraphQlTest`, `GroupMembershipControllerGraphQlTest`, `GroupPlayerControllerGraphQlTest` — every union branch,
  including `addGroupMember` non-admin → `InsufficientGroupRoleError`.
- **Integration** (`@SpringBootTest` extending `AbstractIntegrationTest`, Testcontainers PostGIS + Cerbos, real policies,
  data created **via GraphQL mutations only**, `authenticatedTester(sub, username)`, `getCurrentUserId`):
  `GroupIntegrationTest` — createGroup → `CasualGroupChatRoom` exists + creator is ADMIN member → invite + accept →
  `GroupMembership` exists; **non-member `group(idOrSlug)` → null (read gate)**; sole-admin `leaveGroup` → `LastAdminError`;
  slug collision deterministic.
- **Archive-cascade note:** the cascade's *integration* test is **deferred to PR 9**, because seeding an ACTIVE
  `GameSeries` requires the `createGameSeries` mutation (PR 9) and this project's ITs create data via GraphQL mutations
  only (no repository seeding). PR 8's cascade coverage is the unit test above.

---

## 7. Verification gate per commit (non-negotiable)
```bash
./gradlew spotlessApply && ./gradlew test
```
- [ ] Spotless clean; all tests green; Modulith verify passes; Cerbos policies validate.
- [ ] No new `*` imports. `@Autowired` on every injected constructor. No inline fully-qualified class names.
- [ ] File edits via Edit/Write **only** — never `cat`/`echo`/heredoc/`sed`/`python -c` to write files.

---

## 8. Deferred / out of scope
- **`GroupArchivedError` / rejecting mutations on ARCHIVED groups** — dropped from PR 8. On the League side nothing in the
  PR-5-equivalent scope throws `LeagueArchivedException` (only the schedule service does, PR 6/7); League CRUD/membership
  operate on archived leagues. Revisit when the group schedule/series path lands (PR 9).
- `GroupPlayerAddedEvent` / `GroupPlayerRemovedEvent` (no consumer — see §2).
- `Group.gameSeries`, `Group.games` (PR 9); `Group.invitations`, `Group.inviteLinks` (invitation-read follow-up).
- Chat-sync listener consuming `GroupMembershipChangedEvent` (PR 11) — PR 8 only **emits** the event.
- GameSeries create/update/materialization (PR 9); RSVP (PR 10).
- **Acknowledged narrowings** (design/plan acceptance criteria not carried into PR 8): createGroup atomicity-under-chat-room-failure
  rollback IT is not included (unit-level atomicity coverage only); the "LastAdminError across all 3 aggregates — shared
  parameterized test" is narrowed to a group-only case here.

---

## 9. Implementation notes (step G wrap-up)

### Small additions beyond the §2 inventory (all forced by implementation, none speculative)
- `GroupPlayerNotFoundError` (schema + record) — the player-mutation unions need it; §2's error list
  omitted it but §1 lists the backing exception.
- `InsufficientGroupRoleException` gained a `groupId` field + getter (mirroring
  `InsufficientLeagueRoleException`) so `GroupPlayerController` can build the error DTO.
- `GroupService.findAllByIds` + `GroupMembershipService.findActiveForUserByGroups` (+
  `findByGroupIdInAndUserIdAndDepartedAtIsNull`) landed at step F — first needed by the
  `GroupMembership.group` / `viewerIsAdmin` / `viewerMembership` resolvers, per §2's
  assign-to-first-needing-step rule.
- The 12 Group result unions are registered in `ResultUnionTypeResolverConfiguration` (required —
  response DTOs resolve via the suffix-stripping resolver, which attaches per union).
- `CreateGroupResult` deliberately has no role-error member: the Cerbos `create` rule grants
  unconditionally to role `user` and `@PreAuthorize` blocks anonymous, so a denial is an impossible
  path (CLAUDE.md: no handling for impossible scenarios). League differs because its create checks
  org-admin.
- `Group.players` resolver lives in `GroupPlayerController` (mirroring League's file placement),
  not `GroupController` as §2's field-resolver list grouped it.
- Whole-branch simplifier pass (post step G): `GroupController.viewerIsAdmin`/`viewerMembership`
  now share a private `resolveFromViewerMembership` helper — a deliberate divergence from
  `LeagueController`, which keeps the two un-factored twins (cross-track cleanup candidate, §9 item 5).

### Deferred follow-ups surfaced by the per-step reviews (none are PR 8 regressions)
1. **Membership-existence oracle (League-inherited):** `changeRole`/`removeGroupMember` run
   `requireActive` before `assertAllowed`, so a non-admin can distinguish "active member" (role
   error) from "no such member" (not-found error) on an UNLISTED group. Identical to League's
   ordering; fix both tracks together if tightened.
2. **`findMyGroups`/`findMyLeagues` pagination quirks (League-inherited, mirrored per spec):**
   role==null branch ignores the cursor/limit; both branches return `hasNext=false`. Fix both
   tracks together.
3. **Unused PR-1 seed queries:** `GroupMembershipRepository.findByGroupIdAndDepartedAtIsNull(Long)`
   (List) and `GroupPlayerRepository`'s `findByGroupIdAndUserIdAndStatusNot` / List
   `findByGroupId` / List `findByGroupIdAndStatus` have no production callers yet — likely PR 9/10
   fodder; revisit before the epic closes.
4. **League's permissive UNLISTED read** (§3.2 note) — league-track follow-up, unchanged here.
5. **Cross-track micro-cleanups (both tracks together, if ever):** dead `version` field on
   `LeagueGraphQLDto`/`GroupGraphQLDto` (populated, never exposed in schema), and the redundant
   id-`Set` built alongside `sourcesBy*Id` in `membershipLeague`/`membershipGroup` (the player
   controllers' twins already use `keySet()`).

### PR description draft

> **PR 8 — Casual Groups: service + GraphQL + Cerbos + chat provisioning**
>
> Adds the full casual-track `Group` surface on top of the PR-1 domain, mirroring League (PR 5)
> with deliberate deltas:
> - **Services:** `GroupService` (create with atomic `CasualGroupChatRoom` provisioning + creator
>   ADMIN membership; update with optimistic locking; archive cascading ACTIVE `GameSeries` →
>   `ENDED`), `GroupMembershipService` (implements `GroupMembershipFacade` — invitation accepts now
>   create real memberships), `GroupPlayerService` (placeholder CRUD).
> - **Security:** Groups are UNLISTED-only and **member-only readable** via a live Cerbos `read`
>   check (no League-style `isVisibleTo` shortcut). `addGroupMember` is admin-gated before any
>   write (PR-7 lesson). Demote is **auth-first** — Cerbos before the sole-admin count, so admin
>   cardinality can't be probed. 3 new Cerbos policies reuse the existing `league_roles` derived
>   roles.
> - **GraphQL:** `group/group.graphqls` — `Group`/`GroupMembership`/`GroupPlayer` (Relay
>   connections, no totalCount), `group(idOrSlug)` + `myGroups`, 12 mutations with per-mutation
>   result unions; `LastAdminError` gains a nullable `groupId`.
> - **Events:** `GroupCreatedEvent`, `GroupArchivedEvent(cascadedSeriesIds)`,
>   `GroupMembershipChangedEvent` (shape-identical to League's for PR 11's chat-sync listener).
> - **Tests:** unit (3 service test classes), GraphQL controller (3 classes), and
>   `GroupIntegrationTest` (Testcontainers + real Cerbos policies): atomic create, invite→accept
>   membership via the facade, member-only read gate, sole-admin `LastAdminError`, deterministic
>   slug collisions.
>
> No Flyway changes (PR 1 reserved all DDL). Deferred: player events (no consumer), game-series
> fields (PR 9), RSVP (PR 10), chat-sync listener (PR 11).
