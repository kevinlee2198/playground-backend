# PR 8 — Casual: Group + GroupMembership + GroupPlayer + chat provisioning

**Branch:** `0102-leagues/pr-08-casual-groups` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 8
**Requirements ref:** §3.9–3.11, §3.20, §4.1 (Group queries), §4.5, §4.8, §15.5
**Depends on:** PR 1 (domain + schema, merged), PR 4 (invitations, merged). Mirrors PR 5 (`League`).
**Status:** Approved design — ready for implementation.

This PR adds the **service + controller + Cerbos + chat-provisioning** layer on top of the
already-built casual `Group` domain. It is the casual-track mirror of PR 5 (`League`).

---

## 1. What already exists (DO NOT recreate)

The reality check confirmed PR 1 landed far more than "just entities". Everything below is on `main`:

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

**Exceptions (`league/exception/`)** — `GroupNotFoundException(Long id)`, `GroupArchivedException(Long id)`,
`GroupPlayerNotFoundException(Long id)`, `InsufficientGroupRoleException(Long groupId, String requiredRole)`.
Shared: `SlugUnavailableException(getSlug())`, `InvalidTimezoneException`, plus an optimistic-lock/stale-write and
`LastAdmin` concept already used by League.

**Seams / infra already wired**
- `league/shared/api/GroupMembershipFacade.java` — interface with a **no-op default** `createOrReactivate(long groupId,
  long userId, GroupRole role, long invitedById)`. PR 8 provides the real implementing bean.
- `league/shared/service/SlugGenerationService.generateSlug(name, OwnerType, SlugAvailabilityChecker)` — Group uses
  global uniqueness: `candidate -> !groupRepository.existsBySlug(candidate)`, `OwnerType.GROUP`.
- Cerbos derived roles `group_admin` / `group_member` **already defined** in `cerbos/policies/derived_roles_league.yaml`
  (derivedRoles name `league_roles`).
- Principal attribute `groupRoles` **already loaded + wired** via `LeaguePrincipalAttributeContributor.loadGroupRoles`
  and `LeaguePermissionContext.buildPrincipal` (puts `groupRoles`), and `LeaguePermissionContext.ownerAttributes`
  already maps `OwnerType.GROUP → groupId`.
- **DB schema fully migrated** in `V1__initial_schema.sql`: `casual_group`, `group_membership` (partial unique
  `(group_id,user_id) WHERE departed_at IS NULL`), `group_player`, `game_series`, and the `chat_room` table already
  reserves `room_type='CASUAL_GROUP'` + a `group_id` FK column + `chat_room_group_uidx`. **NO Flyway change in PR 8.**

---

## 2. What PR 8 adds

### Services (`league/casual/service/` + `impl/`)
- **`GroupService`** — `createGroup`, `updateGroup` (`@Version`/expectedVersion), `archiveGroup` (cascade), `resolveByIdOrSlug`,
  `findMyGroups(userId, roleFilter, ...)`. Impl also `implements GroupChatRoomLookup`.
- **`GroupMembershipService`** — `addMember` (admin-gated), `promoteToGroupAdmin`, `demoteFromGroupAdmin`,
  `removeGroupMember`, `leaveGroup`, `createOrReactivate` (auth-free). Impl also `implements GroupMembershipFacade`.
- **`GroupPlayerService`** — `createPlaceholderPlayer`, `updatePlaceholderPlayer`, `deletePlaceholderPlayer`, `removeGroupPlayer`.

### Notification-module chat contribution (mirror `LeagueChatRoom` exactly)
- `notification/domain/CasualGroupChatRoom.java` — `@Entity @DiscriminatorValue("CASUAL_GROUP")` extends `ChatRoom`,
  adds `@Column("group_id") Long groupId` + getter/setter. (Sibling: `LeagueChatRoom` `@DiscriminatorValue("LEAGUE")`.)
- `ChatRoomService.createCasualGroupChatRoom(Long groupId, Long creatorUserId): CasualGroupChatRoom` + impl in
  `ChatRoomServiceImpl` — mirror `createLeagueChatRoom` (`ChatRoomServiceImpl` ~L230–243): set a non-null name
  (e.g. `"Group " + groupId` — `chk_group_chat_has_name` requires it), `chatRoomRepository.save`, then
  `createChatRoomMember(saved, ChatRoomRole.ADMIN, creatorUserId)`. **No Cerbos here** (authorized at group layer).
- `league/shared/api/GroupChatRoomLookup.java` — `Long getChatRoomId(long groupId)`, implemented by `GroupServiceImpl`
  (mirror `LeagueChatRoomLookup` on `LeagueServiceImpl`).

### Events (`league/casual/event/`)
- `GroupCreatedEvent(Long groupId, Long chatRoomId, Long creatorId)`
- `GroupArchivedEvent(Long groupId, List<Long> cascadedSeriesIds)`
- `GroupMembershipChangedEvent(Long groupId, List<MembershipAdded> added, List<MembershipRemoved> removed,
  List<MembershipRoleChanged> roleChanged)` — mirror `LeagueMembershipChangedEvent`'s nested-record shape.

**Deferred (NOT in PR 8):** `GroupPlayerAddedEvent` / `GroupPlayerRemovedEvent`. No listener consumes them (placeholders
don't sync to chat), so per CLAUDE.md "no speculative code" they are omitted. Revisit if PR 11 needs them.

### Controllers / converters / DTOs (new `league/casual/controller/**` tree)
Three focused controllers (one per service), mirroring `LeagueController`'s style (return type `Object` = the GraphQL
union; each typed exception → a distinct `*Error` union-member DTO; `@PreAuthorize("isAuthenticated()")` +
`@MutationMapping`/`@QueryMapping`/`@SchemaMapping`/`@BatchMapping`):
- `GroupController` — mutations `createGroup`, `updateGroup`, `archiveGroup`; queries `group(idOrSlug)`, `myGroups`;
  field resolvers `chatRoom`, `viewerIsAdmin`, `viewerMembership`, `members`, `players`, `createdBy` (via `BatchUserResolver`).
- `GroupMembershipController` — `addGroupMember`, `promoteToGroupAdmin`, `demoteFromGroupAdmin`, `removeGroupMember`, `leaveGroup`.
- `GroupPlayerController` — `createGroupPlaceholderPlayer`, `updateGroupPlaceholderPlayer`, `deleteGroupPlaceholderPlayer`, `removeGroupPlayer`.

Converters (`league/casual/controller/converter/`, each a `Converter<A,B>` `@Component`): `CreateGroupInputGraphQLDtoToCreateGroupRequest`,
`UpdateGroupInputGraphQLDtoToUpdateGroupRequest`, `GroupToGroupGraphQLDto`, `GroupMembershipToGroupMembershipGraphQLDto`,
`GroupPlayerToGroupPlayerGraphQLDto`, plus player-input converters. DTOs (`.../controller/dto/` + `dto/error/`):
`Create/Update/ArchiveGroupResponseGraphQLDto`, `GroupGraphQLDto`, `GroupMembershipGraphQLDto`, `GroupPlayerGraphQLDto`,
and error DTOs `GroupNotFoundError`, `GroupArchivedError`, `InsufficientGroupRoleError` (reuse shared `SlugUnavailableError`,
`InvalidTimezoneError`, `StaleWriteError`, `LastAdminError` where they already exist).

### GraphQL schema — `src/main/resources/graphql/group/group.graphqls` (new dir + file)
Mirror `graphql/league/league.graphqls`:
- Enums `GroupRole`, `GroupStatus`, `GroupVisibility` (docstrings).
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
  `Group.inviteLinks` (invitation-read follow-up). Do not add them in PR 8.

### Cerbos policies (3 new, `cerbos/policies/`) — import existing `league_roles` derived roles
- `group.yaml` (resource `group`): `create` → any authenticated principal (`request.principal.id != ""`; groups have no
  parent org); `read` → `group_member` OR `group_admin` only (**no PUBLIC branch** — `GroupVisibility` is UNLISTED-only);
  `update` + `archive` → `group_admin`.
- `group_membership.yaml`: `read`/`list` → `group_member` + `group_admin`; `add`/`remove`/`promote`/`demote` → `group_admin`;
  `leave` → self (`R.attr.userId == request.principal.id`).
- `group_player.yaml`: `read` → `group_member` + `group_admin`; `create`/`update`/`delete`/`remove` → `group_admin`.

Service calls build a `group` `PermissionResource` carrying `groupId` (+ `groupVisibility` where read is gated) via
`LeaguePermissionContext.assertAllowed(principal, resource, action)`, exactly as `LeagueServiceImpl` does for `league`.

---

## 3. Critical correctness rule — the `addMember` auth gate (learned from PR-7 followup #130)

The PR-7 followup discovered `addLeagueMember` shipped with **no Cerbos check** (any authenticated user could add members
to any league). **Do not repeat that here.**

- `addGroupMember` mutation → `GroupMembershipService.addMember(groupId, userId, role, principal)` which **authorizes the
  caller as `group_admin`** (Cerbos `add` on `group_membership`, resource carries `groupId`) **before** any write. The
  controller's `catch (AccessDeniedException) → InsufficientGroupRoleError` mapping must be live.
- `createOrReactivate(groupId, userId, role, invitedById)` (the `GroupMembershipFacade` impl) stays **auth-free** — it is
  the invitation-accept path (self-join via token; invitee is not an admin), running inside the invitation system
  transaction. It reactivates a `departedAt IS NOT NULL` row if present, else inserts; emits `GroupMembershipChangedEvent`.

`LastAdminError` guards `leaveGroup`, `removeGroupMember`, and `demoteFromGroupAdmin` (use
`countByGroupIdAndRoleAndDepartedAtIsNull(groupId, ADMIN)` — block removing/demoting the sole remaining admin).

---

## 4. `createGroup` atomic flow (copy `LeagueServiceImpl.createLeague`, ~L90–150)
`@Transactional`:
1. Validate timezone (IANA), Cerbos `create` check on `group` resource.
2. Slug: `slugGenerationService.generateSlug(name, OwnerType.GROUP, c -> !groupRepository.existsBySlug(c))`.
3. Insert `Group` with `chatRoomId = null`, `status = ACTIVE`, `createdByUserId = principal.id()` → save.
4. `CasualGroupChatRoom room = chatRoomService.createCasualGroupChatRoom(saved.getId(), principal.id());`
   `saved.setChatRoomId(room.getId()); saved = groupRepository.save(saved);` (two-phase FK backfill in one tx).
5. Creator `GroupMembership(role=ADMIN, invitedById=self, acceptedAt=now)` → save.
6. Publish `GroupCreatedEvent(groupId, chatRoomId, creatorId)` + `GroupMembershipChangedEvent(groupId, [added ADMIN], [], [])`.

`archiveGroup`: Cerbos `archive` (`group_admin`); idempotent early-return if already `ARCHIVED`; set `ARCHIVED`;
**cascade** — `gameSeriesRepository.findByGroupIdAndStatus(groupId, ACTIVE)`, set each to `ENDED`, `saveAll`, collect ids;
publish `GroupArchivedEvent(groupId, cascadedSeriesIds)`. (Mirror `LeagueServiceImpl.archiveLeague`.)

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Deliverable |
|---|---|
| **docs** | This spec doc committed. |
| **A** | Events (`league/casual/event/`) + 3 Cerbos policies (`group.yaml`, `group_membership.yaml`, `group_player.yaml`). Additive. |
| **B** | `CasualGroupChatRoom` entity + `ChatRoomService.createCasualGroupChatRoom` + impl + `GroupChatRoomLookup` interface. Unit test for the factory. |
| **C** | `GroupService` + impl (create/update/archive/resolve/myGroups), implements `GroupChatRoomLookup`. `GroupServiceImplTest`. |
| **D** | `GroupMembershipService` + impl (admin-gated `addMember`, promote/demote/remove/leave, auth-free `createOrReactivate`), implements `GroupMembershipFacade`, `LastAdminError` guards. `GroupMembershipServiceImplTest`. |
| **E** | `GroupPlayerService` + impl (4 placeholder mutations). `GroupPlayerServiceImplTest`. |
| **F** | `group/group.graphqls` + 3 controllers + converters + DTOs + error DTOs + field resolvers. GraphQL controller tests. |
| **G** | `GroupIntegrationTest` (Testcontainers) + finalize this doc + PR description draft. |

---

## 6. Testing (four layers, per CLAUDE.md)
- **Unit** (JUnit5 + Mockito, `MockitoAnnotations.openMocks(this)` + manual ctor injection, `@Nested`, AssertJ):
  `GroupServiceImplTest` (slug-collision `-2..-99` then error; archive cascades ACTIVE GameSeries → ENDED + event;
  atomic chat-room backfill), `GroupMembershipServiceImplTest` (**non-admin `addMember` denied before any write / no
  event**; admin creates ACTIVE membership; `LastAdminError` on sole-admin leave/remove/demote; `createOrReactivate`
  reactivates a departed row), `GroupPlayerServiceImplTest`.
- **GraphQL controller** (`@GraphQlTest` extending `AbstractGraphQlTest`, `setAuthentication()`, `stubNoBlockedUsers()`):
  `GroupControllerGraphQlTest`, `GroupMembershipControllerGraphQlTest`, `GroupPlayerControllerGraphQlTest` — every union branch,
  including `addGroupMember` non-admin → `InsufficientGroupRoleError`.
- **Integration** (`@SpringBootTest` extending `AbstractIntegrationTest`, Testcontainers PostGIS + Cerbos, real policies,
  `authenticatedTester(sub, username)`, `getCurrentUserId`): `GroupIntegrationTest` — createGroup → `CasualGroupChatRoom`
  exists + creator is ADMIN member → invite + accept → `GroupMembership` exists; `archiveGroup` cascades a seeded ACTIVE
  GameSeries → ENDED; sole-admin `leaveGroup` → `LastAdminError`; slug collision deterministic.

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
- `GroupPlayerAddedEvent` / `GroupPlayerRemovedEvent` (no consumer — see §2).
- `Group.gameSeries`, `Group.games` (PR 9); `Group.invitations`, `Group.inviteLinks` (invitation-read follow-up).
- Chat-sync listener consuming `GroupMembershipChangedEvent` (PR 11) — PR 8 only **emits** the event.
- GameSeries create/update/materialization (PR 9); RSVP (PR 10).
