# 0104 — API / client alignment: design

Status: **ratified** (five-persona review: graphql-expert, backend-impl, frontend-consumer, security, skeptic; moderator final pass 2026-10-20). **Skill-grounded review applied 2026-10-21** against the repos' project skills — backend: `graphql-best-practice`, `websocket-best-practice`, `springboot-patterns`, `java-best-practice`, `jpa-patterns`, `postgres-patterns`, `springboot-security`, `cerbos-patterns`, `springboot-test-driven-development`, `springboot-verification`; client: `json-to-graphql-query-guidelines`, `vercel-react-best-practices`, `coding-standards` (plus `W:CLAUDE.md`). Applied amendments, recommended skill edits and rejections are in §3a.
Scope: the GraphQL contract between this backend and its only consumer, `playground-web-client`. Breaking changes are allowed when paired with a client PR.

Path shorthands used below:

| Prefix | Means |
| --- | --- |
| `J:` | `src/main/java/com/wilton/playground/` |
| `G:` | `src/main/resources/graphql/` |
| `P:` | `cerbos/policies/` |
| `W:` | `../playground-web-client/` |

Line numbers were checked against backend HEAD and the web client `main` on 2026-10-20, and re-checked where the skill review cites them on 2026-10-21.

---

## 1. Summary

| ID | Issue | Decision | Effort | Status |
| --- | --- | --- | --- | --- |
| I1 | `viewerGameRole` retyped to a league role (production regression) | Restore `viewerGameRole: GameRole`; add read-gated `viewerLeagueRole: LeagueGameRole` with no SPECTATOR value | S | Consensus |
| I2 | Client gates on roles, not capabilities | `viewerCan` capability objects: Game and ChatRoom now; League, Group and Organization with the first league UI | L | Consensus |
| I3 | No direct lookups for season, team or series | Parent-scoped `League.season(id)`, `League.team(id)`, `Group.series(id)`; no `node(id)`; membership back-refs become nullable | S | Consensus |
| I4 | Standings omit 0-0 teams and have no rank | Every team, server-side rank, documented comparator, nullable `winPct`, no `draws` column | S | Consensus |
| I5 | Invitation listings unreachable; preview not routable | Admin listings, `InvitePreview.kind`, read-gated `owner: Owner`; email-only invites rejected until email ships; decline-by-token deferred | M | Consensus |
| I6 | Error-union inconsistency (preferences save broken) | Every `*Result` has an Error; `AuthorizationError` interface; authorize-before-reveal (Rule 0); name-based default type resolver for result unions (explicit interface resolvers stay) | M | Consensus |
| I7 | Sports support and RRULE text not discoverable | No metadata query (every SportType is supported); structured `WeeklyRecurrenceInput` replaces `rrule` input | M | Consensus (unanimous) |
| I8 | Client hardcodes iCal URL rules | `League/Group.calendarFeed: CalendarFeed` with HMAC feed-scoped tokens | M | Consensus |
| I9 | No `User.leagues` | Deferred; contract recorded | — | Consensus (unanimous) |
| I10 | Status/outcome overlap; no winner; result leak | Keep both enums; rename `CONFIRMED_WIN`; derived `GameResult.winnerTeamInstance: TeamInstance` (nullable); read-gate `Game.result`/`outcome` via a memoised `LeagueService.readableLeagueIds` | S | Consensus; winner shape revised by PO (N1) |
| I11 | `disputeGameResult` hard-deletes confirmed results | Dispute is unconfirmed-only and captain/admin-only; new admin `voidGameResult`; audit table; notifications; stale-captain fix | M | Consensus |
| N1 | Confirmed results don't lock scores; outcome and standings disagree | Confirming moves the game to `FINALIZED` (existing lock; managers can still correct); standings follow current scores; unfinalizing clears confirmation | M | **Product-owner decision** (supersedes panel's snapshot + report-time lock) |
| N2 | Org admins not reported as league admins; league admins cannot run league games | Fix `League.viewerIsAdmin`; add `game_league_admin` derived role via a core SPI | M | Consensus |
| N3 | `cancelGame` works only for league games | Move to core with `InsufficientGameRoleError`; the event moves to core and becomes a `GameEvent` | M | Consensus |
| N4 | `resolveInvite` is a stub that null-bubbles | Implement InvitePreview fully | S | Consensus (unanimous) |
| N5 | `League/Group.chatRoom` non-null but null for non-members | Make it nullable and batched | S | Consensus (unanimous) |
| N6 | Managed chat rooms accept add/leave/rename | Service guards plus `ManagedChatRoomError`; `managedBy` deferred | M | Consensus |
| N7 | Raw FK ids on output types | `logo: Resource`, `owner: Owner` | S | Consensus (unanimous) |
| N8 | `League.members` ungated, exposes REMOVED history | Enforce `league_membership.yaml`; DEPARTED rows and fields are admin-only | S | Consensus (unanimous) |
| N9 | Token accept is not bound to the recipient | Bind to invitee or verified email now; hash tokens before email delivery | S | Consensus |
| N10 | Client `GameStatus` lacks CANCELLED/FORFEITED | Client enum, maps, filters and stats-section guard | S | Consensus |

- **Amended in U4 (0105 upload hardening, 2026-11-09):** N7's `logo` ships in 0105 U4, written through the upload API; `logoResourceId` is removed, not kept on inputs (§3 N7 amendment).

No persona objection remains open. Every ratification vote was accept or accept-with-amendment, and every amendment is incorporated below or explicitly superseded with a reason. The places where I chose between conflicting amendments are I4 (`draws`), I6 (the token-path exception) and N6 (`managedBy`); each says why in its Dissent line.

After ratification, the product owner overrode N1 (score locking and winner persistence) in favour of reusing the existing `FINALIZED` lock. N1, I4, I10, I11, the PR sequence and open question 4 are updated to match.

On 2026-10-21 a skill-grounded review re-checked every section against the project skills and the code. It changed **how** several decisions are implemented (game row lock and core lifecycle methods for N1, read-first on every game-targeted league mutation, `@BatchMapping` instead of a custom DataLoader, the existing `PermissionService.hasPermission` batch overload instead of a new `checkMany`, `LeagueService.readableLeagueIds` instead of a new `LeagueReadGate` type, `Owner` as an interface, V1-in-place schema changes) and filled missing detail. It did not change the N1 product-owner decision. See §3a.

---

## 2. Cross-cutting conventions (rules for all future schema changes)

**C1 — Errors (I6).**
- Every union named `*Result` has at least one member implementing `Error`. The `Result` suffix is reserved for these unions (C8).
- League, group, invite and organization mutations, and all new core mutations, include an `AuthorizationError` member.
- Legacy core mutations keep top-level `FORBIDDEN` until a screen needs specific copy.
- Unauthenticated calls always fail top-level with Spring GraphQL's `UNAUTHORIZED` classification (`J:configuration/graphql/GraphQLExceptionAdvice.java:50-60`; the client's re-auth check keys on it at `W:src/lib/graphql-request.ts:129,140`). There is no `UNAUTHENTICATED` classification. Every `@MutationMapping` (all 151 existing ones already comply) and every new one (`cancelGame`, `voidGameResult`, any I5/I7/B6a addition) carries `@PreAuthorize("isAuthenticated()")`, so anonymous callers never reach the union. A reflection test pins this for `@MutationMapping` only; subscriptions follow C3's subscriber rule.
- `InvalidInputError { field, code }` covers **server-only** argument rules that a form can map to a field. Shape-only Bean Validation that the client mirrors in Zod (`@NotBlank`/`@Size` via `@Argument @Valid`) stays top-level `BAD_REQUEST` through the existing `ConstraintViolationException` handler (`GraphQLExceptionAdvice.java:103`).

**C2 — Authorize before reveal (I6 Rule 0).** Service order:
1. Load the target.
2. Check read. Not-found and unreadable return the same `<X>NotFoundError`, echoing only the caller-supplied id. For game-targeted league mutations (report, reportWithScore, confirm, dispute, void, forfeit, reschedule) the read check is `game:read` with the enriched principal (`GamePermissionPrincipals`) AND `game_result:read` (which carries `leagueVisibility` and the league roles; `LeagueService.readableLeagueIds`). Either deny returns `GameNotFoundError`, exactly as for a nonexistent id.
3. Check the action and return a typed authorization error.
4. Check lifecycle and state.
5. Validate input.
6. Write.

Further rules:
- **Shape-only validation first.** Bean Validation that reads nothing from the target (`@NotBlank`/`@Size`/`@Pattern` via `@Argument @Valid`) may run before step 1, because it reveals nothing about the resource. Target-dependent validation (e.g. `TEAM_NOT_ON_GAME`) stays at step 5.
- **Typed errors echo only known ids.** A typed authorization error echoes only ids the caller supplied or can already read. Because of the step-2 rule above, `InsufficientLeagueRoleError.leagueId` is only ever built for callers who can read the league, so it stays `ID!`.
- **Log mutation denials.** Every authorization denial on a mutation path (`assertAllowed` / `requireReadable` inside a mutation, a token accept or redeem) is logged once at WARN where it is decided, with principal id, resource kind, resource id, action and the outcome type (typed `AuthorizationError`, collapsed `<X>NotFoundError`, or top-level FORBIDDEN). Advisory denials (`viewerCan` flags, list and field read gating) are not logged; they are normal page-view traffic. Never log tokens, MACs or invitation emails.

**Where state terms live in Cerbos.** A Cerbos action rule may include a state term only when the state changes *who* may act (role × state). Example: the `game_status != "FINALIZED"` terms in `P:team_instance.yaml:54,67,87`, `P:individual_participant.yaml:40,53,73,93` and every per-sport `P:*_stats.yaml`, which lock participants out while owners, editors and group/league admins keep access. These are the FINALIZED lock that N1 reuses; they stay in Cerbos, and a denied participant gets the authorization error (top-level FORBIDDEN for legacy core, or the typed `AuthorizationError`). A *pure lifecycle* term, one that denies every role equally (invitation `status == SENT` and `isExpired == false`, revoke `status != ACCEPTED`, `P:game_invitation.yaml` `status == PENDING`), moves to the service and runs after authz (step 4). `viewerCan` flags read role × state rules straight from Cerbos and AND in only the pure-lifecycle predicates. A token lookup that finds the row counts as the read check.

**C3 — Capabilities (I2).**
- `viewer*` scalars are facts.
- `viewerCan: <Type>ViewerCan!` objects hold bare-verb `Boolean!` permissions.
- `true` means Cerbos allows the action AND the cheap state preconditions the service checks also hold.
- Every flag has a one-line SDL description naming its Cerbos `resource:action` and any service state guard, e.g. `"""game:start AND gameStatus = SCHEDULED."""`. The I2 parity test uses the same mapping.
- Flags are advisory: every mutation re-checks. Anonymous viewers get all-false.
- A flag that depends on a league is `false` whenever `Game.league` (or the owning league) resolves to null for the viewer.
- New fields are added only when a client control consumes them.
- Flags are resolved with one batched Cerbos call per principal per type per request, through the existing `PermissionService.hasPermission(PermissionPrincipal, List<PermissionActionsOnResource>)` overload (`J:common/security/service/PermissionService.java:31-32`), with every action for a resource in one `PermissionActionsOnResource`. Each call takes ONE principal: core game flags build every resource against `GamePermissionPrincipals.build`, league flags against `LeaguePermissionContext.buildPrincipal` (two calls per batch is the intended bound). Mixing principals makes derived roles silently fail to match.
- **Subscriptions.** Per-user streams (`chatEvents`, `notificationEvents`) require `@PreAuthorize("isAuthenticated()")`. Per-resource streams that mirror a public read (`gameEvents`) may be anonymous: they run the resource's full read check at subscribe time (`GameSubscriptionController.java:63-75`), and every pushed payload re-resolves viewer-dependent fields (`viewerGameRole`, `viewerCan`, league-gated fields, and `GameEvent.game` itself) with that subscriber's principal.
- **No cached stable-key DataLoaders under subscriptions.** A subscription is one execution with one `DataLoaderRegistry` for the whole connection. Any `BatchLoaderRegistry` DataLoader whose key has value equality (gameId, leagueId, a record) and that a subscription payload can reach must set `withOptions(o -> o.setCachingEnabled(false))`. `@BatchMapping` keyed by identity-equality DTOs is safe because each push builds new DTOs, so `*ViewerCanGraphQLDto` classes keep identity equality (not records). Per-request memos live only in `principal.attributes()` (I10).
- **Client caching rule.** Any client selection that includes `viewerCan`, a `viewer*` field, `calendarFeed`, a read-gated `owner`/`league`/`group`, or `Season.standings` is fetched per request: deduplicate with `React.cache` on primitive arguments (e.g. `cache((idOrSlug: string) => ...)`), never through a cross-request cache (`unstable_cache`, `force-cache`, an LRU). These values change through events the client never observes (membership sync, the I11 captain clear, Cerbos policy, manager score edits on the core game page), so tag revalidation cannot track them. The `W:.claudedoc/0097-leagues` SP-5 `unstable_cache` wrapper is limited to viewer-independent selections, or dropped in favour of `router.refresh()`/`revalidatePath` after mutations.

**C4 — Read gating of league-derived data.** Every field typed `League`, `Group` or `Owner`, and every field whose value reveals a league association (`viewerLeagueRole`, `Game.result`, `Game.outcome`, league `viewerCan` flags), resolves through `LeagueService.readableLeagueIds` (I10) or `groupService.findReadableByIds`. Nothing returns a League or Group by raw repository load. A schema test (I3) enforces this for object-typed fields.

**C5 — Object references, not FKs, on output types (N7).** Inputs take `xxxId: ID`; outputs expose `xxx: Type`. Use a nullable object when it may be unreadable.
- **Amended in U4 (0105 upload hardening, 2026-11-09):** an owner's single-file slot (a logo) is never an id on the owner's create or update input. It is written through the upload API's context (`requestUpload` → `confirmUpload`, removed by `deleteResource`) and resolved by owner. Inputs that act on an upload itself keep `resourceId: ID!`. Why: 0105 review S10, an unvalidated pointer (N7 amendment).

**C6 — Nullability.**
- Response fields that may be gated are nullable, and the doc states when they are null: "Null when …".
- Lists and connections the viewer cannot see return empty, never null, from a single owner-level check before paging. Rows are never post-filtered, so keyset pagination stays correct. Connection fields are always `!`.
- Do not declare a value nullable for a state the service cannot produce (e.g. `StandingRow.team`).
- **Client mapping (`W:CLAUDE.md` type conventions).** Every nullable output field is typed `field: T | null` in `W:src/lib/types/*`, never optional: `viewerLeagueRole: LeagueGameRole | null`, `StandingRow.winPct: number | null`, `owner: OwnerRef | null`, `calendarFeed: CalendarFeed | null`, `GameResult.winnerTeamInstance: TeamInstance | null`, `LeagueMembership.league: League | null`, `GroupMembership.group: Group | null`, `League/Group.chatRoom: ChatRoom | null`, `League/Group/Organization.logo: Resource | null`, `WeeklyRecurrence.untilDate: string | null`, `WeeklyRecurrence.count: number | null`, `InvalidInputError.field: string | null`. `viewerCan` objects are non-null with all-`boolean` members (`viewerCan: GameViewerCan`, not `viewerCan?:`). New enums (`LeagueGameRole`, `InviteTokenKind`, `DayOfWeek`, `RecurrenceField`) are added to `W:src/lib/constants.ts` as string enums in the same client PR that first selects them. Inputs use `field?: T` (`CancelGameInput.reason?: string`, `WeeklyRecurrenceInput.byDay?: DayOfWeek[]`).

**C7 — Lookups are parent-scoped (I3).** No `node(id)` and no top-level by-id lookups for child aggregates. Child aggregates are looked up through their parent (`League.season(id)`, `Group.series(id)`), returning null for not-found or another parent's id. If a context-free entry point is ever needed, it runs its own live read gate and returns null identically for not-found and denied.

**C8 — Naming.**
- One shared `interface Owner implements Node { id: ID!  name: String!  slug: String! }`, implemented by League and Group and paired with `enum OwnerType` and `input OwnerRefInput`. `logo: Resource` joins the interface in the PR that adds N7's `logo` to both types (B7). Routing-only fields that differ (League `organization { slug }`) stay behind `... on League`.
  - **Amended in U4 (0105 upload hardening, 2026-11-09):** `logo: Resource` joins `Owner` in 0105 U4, not B7 (N7 amendment).
- Enums use full words (`DayOfWeek.MONDAY`).
- Authorization errors implement `Error & AuthorizationError`, and every implementer lists both interfaces explicitly. Role-based ones are named `Insufficient<Domain>RoleError`; identity-binding denials may use a specific name (`InvitationRecipientMismatchError`, N9).
- The `Result` suffix is reserved for mutation result unions. New object and input types never end in `Result`. `SchemaConventionsTest` enforces this with the allowlist {`GameResult`, `SendGameInvitationItemResult`}; `CreateScheduledGameRowResult` (`G:league/schedule.graphqls:130`, no client reference) is renamed `CreateScheduledGameRowOutcome` in B7.
- Java DTOs behind GraphQL types use the `GraphQLDto` suffix (`GameViewerCanGraphQLDto`, `ChatRoomViewerCanGraphQLDto`; phase 2 `LeagueViewerCanGraphQLDto` etc.). C9's name-based resolver depends on it. Java-only carrier fields (e.g. `gameId`, `leagueId`, `groupId` on `GameViewerCanGraphQLDto`) are not declared in the SDL.

**C9 — Type resolution (I6).** Two mechanisms.
1. Every `*Result` union, the `Error`/`AuthorizationError` interfaces and `Owner` resolve through ONE default resolver: Spring GraphQL's `ClassNameTypeResolver` with `setClassNameExtractor(c -> <simple name minus the "GraphQLDto" suffix>)` (the rule today's `ResultUnionTypeResolverConfiguration.resolveType` uses), set through a `GraphQlSourceBuilderCustomizer` → `builder.defaultTypeResolver(...)`. It walks supertypes, so DTO subclasses still resolve. This deletes the 153 `.type(...)` registrations in `J:configuration/graphql/ResultUnionTypeResolverConfiguration.java`.
2. All 13 explicit interface/union resolvers in `J:configuration/graphql/GraphQLConfig.java` stay as they are: GameParticipant, ParticipantMetadata, GameMetadata, ChatRoom, ChatMessage, UserChatMessage, SystemChatMessage, GameEvent, ChatEvent, ChatMessageEvent, Resource, Notification and GameMedia. GameMedia cannot be name-resolved, because one `GameMediaGraphQLDto` maps to four object types through `dto.getType()` (`GraphQLConfig.java:328-341`). The others stay explicit so a new event, notification or chat type is wired deliberately: a new implementer needs a new `case`.

`SchemaConventionsTest` asserts that every union and interface resolves for a known DTO. For each explicitly resolved interface it also asserts that every implementing object type is returned for at least one DTO class, because those switches end in `case null, default -> null` and fail silently at runtime.

**C10 — Schema sync.** The client commits a regenerated `W:schema.graphqls` only after the matching backend PR is deployed. C1, C2 and C3 each regenerate it (via the `schema:sync` npm script added in C1) once their backend PR is deployed, and only from the backend `main` branch.

**C11 — Test layers (TDD).** Each backend PR writes its listed tests first and sees them fail before implementing. Layers:
- (a) Cerbos policy behaviour, Rule 0 ordering, read gates, stale-captain, concurrency and subscription cases go in `@SpringBootTest` tests extending `integration/AbstractIntegrationTest`, which run the real policies from `cerbos/policies/` in a Cerbos Testcontainer plus PostGIS. "Policy tests" anywhere in this doc REQUIRES these cases (allow and deny for each new action and each removed lifecycle term). Cerbos-native `<policy>_test.yaml` files may be added beside the policies as a fast supplement (CI's `cerbos compile /policies` step, `ci.yaml:28-33`, runs them); they never replace the integration cases.
- (b) Controller error-branch mapping (I6 step 7, N3, N6) goes in `@GraphQlTest` extending `common/graphql/AbstractGraphQlTest`, with `@MockitoBean` services.
- (c) Pure logic goes in JUnit 5 + Mockito unit tests (`MockitoAnnotations.openMocks` plus manual constructor injection, `@Nested`, AssertJ): the GameStatus FSM via `@ParameterizedTest @EnumSource(GameStatus.class)`, the standings comparator and rank assignment, the GameStatus→GameOutcome mapping, RRULE caps, and HMAC feed tokens.
- (d) New repository queries (I3 lookups, the I5 keyset listing, `findIdsWhereCaptain`) go in `@DataJpaTest` extending `common/repository/AbstractDataJpaTest`.
- (e) Any PR that changes `allowedDependencies` or adds an SPI (B4, B5) keeps `ModularityTests.verifyModularity` green.

**C12 — Placement.** New SDL goes where its module owns it; Spring merges every `.graphqls` file into one schema, so a type is declared exactly once.

| Type(s) | File |
| --- | --- |
| `GameViewerCan`, `GameCancelledEvent`, core `cancelGame` types | `G:game.graphqls` |
| league `extend type GameViewerCan`, `GameResult` changes | `G:league/game-result.graphqls` |
| `ChatRoomViewerCan` | `G:chat.graphqls` |
| `AuthorizationError`, `InvalidInputError`, `InsufficientGameRoleError` | `G:errors.graphqls` |
| `Owner`, `CalendarFeed` (shared by league and group) | `G:league-common.graphqls` |
| `InviteTokenKind`, `EmailInvitationsUnavailableError`, `InvitationRecipientMismatchError` | `G:invite/invitation.graphqls` |
| `DayOfWeek`, `RecurrenceEndInput`, `WeeklyRecurrence(Input)`, `RecurrenceField`, `RecurrenceInvalidError` | `G:group/game-series.graphqls` |
| `StandingRow` | `G:league/season.graphqls` |
| `LeagueGameRole` | `G:league/game-context.graphqls` |
| `GameResultDisputedNotification`, `GameResultVoidedNotification` | `G:league/notification.graphqls` |

Java placement: new league events (`GameResultVoidedEvent`) go in `J:league/competition/event`; core events go in `J:core/service/dto/event`. Cross-module access goes only through `@NamedInterface` packages listed in each module's `package-info.java` `allowedDependencies`, verified by `ModularityTests`.

---

## 3. Issues

### I1 — Restore `Game.viewerGameRole`; league role moves to `viewerLeagueRole`

**Problem.** Commit d8fc8d8d retyped `Game.viewerGameRole` to `GameViewerRole` (ADMIN/CAPTAIN/PARTICIPANT/SPECTATOR) and moved the management role to `viewerManagementRole`:
- `J:core/controller/GameMemberController.java:65` now maps `viewerManagementRole`.
- `J:league/competition/controller/GameResultSchemaContributor.java:145-146` maps `viewerGameRole`.

Every signed-in user now gets SPECTATOR on non-league games. The client gates manager UI on `viewerGameRole != null` and owner actions on `OWNER`:
- `W:src/components/.../game-detail-actions.tsx:42,46`
- eight `*-stats-table.tsx` `canEdit` checks
- `game-media-gallery.tsx:254`

So every user sees manager UI and owners lose owner-only actions. The league role is also not read-gated: `loadLeagueGameContext` loads leagues with `findAllById` (`GameResultSchemaContributor.java:300-315`), and captaincy comes from `findIdsWhereCaptain`, which ignores membership (`J:league/competition/repository/LeagueTeamRepository.java:25-26`).

**Decision.**
```graphql
# G:game.graphqls (core)
"""Viewer's per-game management role (OWNER/EDITOR). Null when none or anonymous. Display/legacy gating; new gating uses Game.viewerCan."""
viewerGameRole: GameRole

# G:league/game-context.graphqls (EXISTING file; rewrite its header, lines 1-12)
enum LeagueGameRole { ADMIN CAPTAIN PARTICIPANT }
extend type Game {
  """Viewer's league-derived relationship to this game. Display only; never gate on it.
  Null when Game.league is null for this viewer, when anonymous, or when the viewer holds no league role."""
  viewerLeagueRole: LeagueGameRole
}
```
- Delete `viewerManagementRole` and `GameViewerRole`. There is no SPECTATOR value.
- CAPTAIN and PARTICIPANT count only while the user holds an active membership in that league (see I11 for the stale-captain fix).

**Rationale.** Restoring the name is a zero-code-change client fix. SPECTATOR adds nothing the client cannot get from `league != null`. The read gate matters in two ways:
- For UNLISTED leagues, without it a departed member still on a roster gets PARTICIPANT.
- For PUBLIC leagues, readable by everyone, a removed captain would still get CAPTAIN unless captaincy is membership-filtered.

**Backend plan (hotfix PR B1).**
1. `GameMemberController.java:65`: change the `@BatchMapping` field back to `"viewerGameRole"` (it batches via `GameMemberRepository.findByGameIdInAndUserId`). Fix the javadoc.
2. `GameResultSchemaContributor`:
   - Rename the field to `viewerLeagueRole` and the Java enum to `LeagueGameRole` (drop SPECTATOR). Move it from `J:common/shared/GameViewerRole.java` to `J:league/competition/domain/LeagueGameRole.java`; only `GameResultSchemaContributor` uses it.
   - Replace the raw league load with `LeagueService.readableLeagueIds` (I10; B1 ships its minimal form). Every former SPECTATOR branch returns null.
   - Derive CAPTAIN from the membership-filtered captain set (I11 step 0).
   - Inject the principal as `@ContextValue(required = false) PlaygroundPrincipal principal` (null for anonymous), as every field resolver reachable by anonymous viewers does.
3. Move the SDL declaration from `G:game.graphqls:335-348` into the existing `G:league/game-context.graphqls`.
4. Tests (AbstractIntegrationTest; real Cerbos, C11):
   - Creator gets OWNER; a stranger and an anonymous viewer get null.
   - Stranger viewing a PUBLIC game in an UNLISTED league gets `league=null` and `viewerLeagueRole=null`.
   - Org admin who is not a member gets ADMIN.
   - Departed roster member in an UNLISTED league gets null.
   - Removed captain in a PUBLIC league gets null, not CAPTAIN.
   - The `gameEvents(gameId)` subscription payload resolves `viewerGameRole` per subscriber (OWNER for the owner, null for a stranger).
5. Flip the tests that assert SPECTATOR or `viewerManagementRole`.

**Client.**
- No code change. About 33 files work again once B1 is deployed.
- Do not commit the locally regenerated `W:schema.graphqls` (lines 1575-1582 contain the retype) until B1 is live. Then regenerate and commit (C1 PR).
- `use-game-subscription.ts:44-52` and `game-live-reducer.ts:39` need no change.

**Dissent.** graphql-expert and frontend-consumer originally kept SPECTATOR; both accepted dropping it.

---

### I2 — Capability fields (`viewerCan`)

**Problem.** The client re-implements Cerbos in TypeScript, and the copies drift:
- `game-detail-actions.tsx:42-48` and `team-card.tsx:78-85` compose role and status.
- The participant join rule in `individual-participant-list.tsx:60-66` and `game-participants.tsx:62-66` misses the FINALIZED guard and `game_group_admin`.
- The media moderation check is in `game-media-gallery.tsx:253-257`.

`P:game.yaml:51-59` grants update/start/end to `game_group_admin`, and N2 adds `game_league_admin`; no `GameRole` value expresses either. Chat rooms carry no send or manage signal: `member-list-panel.tsx:238-259` shows Leave and Add for every non-DM room.

**Decision.**

Phase 1, B6:
```graphql
# G:game.graphqls (core)
type GameViewerCan {
  """game:update."""
  update: Boolean!
  """game:delete."""
  delete: Boolean!
  """game:start AND gameStatus = SCHEDULED."""
  start: Boolean!
  """game:end AND gameStatus = IN_PROGRESS."""
  end: Boolean!
  """game:cancel AND gameStatus = SCHEDULED."""
  cancel: Boolean!
  """game:update AND gameStatus = COMPLETE."""
  finalizeResults: Boolean!
  """game:update AND gameStatus = FINALIZED. On a league game with a confirmed result, unfinalizing reopens confirmation (N1)."""
  unfinalizeResults: Boolean!
  """game:add_editor (owner only; `P:game.yaml:70-75`). Corrected in cross-plan review: `game:update` would show editors a control the policy denies."""
  manageEditors: Boolean!
  """game:send_invitation."""
  invite: Boolean!
  """Per-sport stat policies (P:*_stats.yaml), not game.yaml."""
  enterStats: Boolean!
  """individual_participant:create for the viewer themself (PUBLIC or accepted invitee, not FINALIZED)."""
  join: Boolean!
  """individual_participant/team_instance create for others (owner, editor, group/league admin)."""
  addParticipants: Boolean!
  """game_media:create."""
  addMedia: Boolean!
  """game_media delete for any item (owner/editor). Per-item delete is still moderateMedia || addedBy == viewer."""
  moderateMedia: Boolean!
}
extend type Game { viewerCan: GameViewerCan! }

# league module (G:league/game-result.graphqls). All false when Game.league is null for the viewer.
extend type GameViewerCan {
  """game_result:report AND no result row AND status reportable."""
  reportResult: Boolean!
  """game_result:confirm AND a reported, unconfirmed row (plus confirm()'s existing service checks)."""
  confirmResult: Boolean!
  """game_result:dispute AND a reported, unconfirmed row."""
  disputeResult: Boolean!
  """game_result:void AND a confirmed, non-forfeit row."""
  voidResult: Boolean!
  """league schedule reschedule AND gameStatus = SCHEDULED."""
  reschedule: Boolean!
  """league forfeit AND status reportable AND no confirmed row."""
  forfeit: Boolean!
}

# G:chat.graphqls (no other module extends chat types; edit the existing declarations in place)
type ChatRoomViewerCan {
  """Viewer is a member and the room is not read-only (B6a). DMs also require the mutual follow."""
  sendMessage: Boolean!
  """chat_room add-member check. Always false for league- and group-managed rooms (N6)."""
  addMember: Boolean!
  """chat_room remove-member check. Always false for managed rooms (N6)."""
  removeMember: Boolean!
  """chat_room rename check. Always false for managed rooms (N6)."""
  rename: Boolean!
  """Member of a non-DM room. Always false for managed rooms (N6)."""
  leave: Boolean!
  """Change a member's role or transfer ownership. Always false for managed rooms (N6)."""
  updateMemberRole: Boolean!
}
interface ChatRoom implements Node { ...existing fields...  viewerCan: ChatRoomViewerCan! }
type DirectMessageChatRoom implements ChatRoom & Node {
  ...existing fields...
  viewerCan: ChatRoomViewerCan!
  canMessage: Boolean! @deprecated(reason: "Use viewerCan.sendMessage")   # removed in B6b
}
type GroupChatRoom implements ChatRoom & Node { ...existing fields...  viewerCan: ChatRoomViewerCan! }
```
`...existing fields...` is shorthand for the fields already declared at `G:chat.graphqls:145` onward; GraphQL requires every implementer to repeat the interface field. Each flag description is final copy except the exact Cerbos action names, which the implementer aligns with the policy and the parity test (step 4).
Also delete `Game.viewerCanReportResult` and `Game.viewerCanConfirmResult` (the client has zero references).

Phase 2 ships **in the same PR as the first client screen that reads it**, never ahead of it:
```graphql
type LeagueViewerCan { update archive manageMembers manageInvitations manageSeasons manageTeams schedule leave: Boolean! }
type GroupViewerCan { update archive manageMembers manageInvitations manageSeries materializeOccurrences rsvp leave: Boolean! }
type OrganizationViewerCan { update archive manageAdmins createLeague: Boolean! }
```
(Shorthand: each listed field is `Boolean!`.)

- The field list is trimmed or extended to the buttons that screen actually renders.
- Until phase 2, the N2-fixed `viewerIsAdmin` is the contract. It is deprecated once the client migrates and removed after C4+ stops selecting it (§4 deferred list).
- No `viewerCan` on Season, LeagueTeam, GameSeries or Occurrence. Document on each type that admin actions are answered by the parent's `viewerCan`. Add a child object only when a policy diverges (e.g. captains editing rosters).

**Rationale.**
- Game provably needs capabilities, since group and league admins hold no GameRole.
- The three extra flags (`join`, `addParticipants`, `moderateMedia`) remove the remaining client copies of Cerbos rules, which are already wrong.
- ChatRoom gets an object rather than a lone boolean because managed rooms (N6) need add, leave and rename to be false as well.
- `viewerCan` with bare verbs follows the existing `viewerIsAdmin` / `viewerMembership` prefix style.

**Backend plan.**
1. No new permission class (there is no `PermissionContext`; the only such class is the league-only `LeaguePermissionContext`, which core cannot import). Core calls `permissionService.hasPermission(gamePermissionPrincipals.build(principal), List<PermissionActionsOnResource>)` (`J:common/security/service/PermissionService.java:31-32`, one `cerbosBlockingClient.batch` call). League adds `LeaguePermissionContext.isAllowedMany(PlaygroundPrincipal, List<PermissionActionsOnResource>)`, a non-throwing batch sibling of `isAllowed` that only builds the league principal. I5 listings, N2a, N8 and `LeagueService.readableLeagueIds` use the same call.
2. Core: a core service method `GameCapabilityService.capabilitiesFor(List<Game>, PlaygroundPrincipal) → Map<Long, GameCapabilities>` computes the flags; `@BatchMapping(typeName="Game", field="viewerCan")` converts each `GameCapabilities` to a `GameViewerCanGraphQLDto` (C8; a class with identity equality, not a record, per C3) through a `GameCapabilitiesToGameViewerCanGraphQLDto` converter. The DTO also carries `gameId`, `leagueId` and `groupId` for the league fields.
   - Build resources with the same builders the mutations use, using the **enriched** principal (`J:core/security/GamePermissionPrincipals.java`), in one `hasPermission` call.
   - AND in state guards, which live in this service: start only from SCHEDULED, end only from IN_PROGRESS, cancel only from SCHEDULED, finalizeResults only from COMPLETE, unfinalizeResults only from FINALIZED, join not FINALIZED.
   - `enterStats` checks the per-sport stat resource for the game's sport.
3. League extension: six `@BatchMapping(typeName = "GameViewerCan", field = "<flag>")` methods in the league `GameResultSchemaContributor`. Each takes `List<GameViewerCanGraphQLDto>` and `@ContextValue(required = false) PlaygroundPrincipal` and delegates to one league service method `leagueGameCapabilities(Set<Long> gameIds, PlaygroundPrincipal)`. That method memoises per-game results with `principal.getAttribute(<new LeaguePrincipalAttributes key>, ...)` and fills misses with a single `isAllowedMany` call carrying all six actions per resource, so the six fields cost one Cerbos round-trip.
   - Do **not** register a custom `BatchLoaderRegistry` DataLoader: a gameId-keyed DataLoader caches for the whole execution, and a `gameEvents` subscription is one execution, so pushed payloads would keep the first event's league flags (C3). Principal attributes are cleared per event by `SubscriptionEventPrincipalInstrumentation`.
   - It uses the league read gate (all false if unreadable) and the membership-filtered captain set (I11 step 0).
   - It replaces the per-game loop at `GameResultSchemaContributor.java:207-250`.
4. Extract the state guards (archived, ended, confirmed, terminal status) into predicates that both the service assert path and the resolver call. Add a parity test per flag: if the flag is true in a fixture, the mutation does not return an authorization or state error.
5. `ChatRoom.viewerCan` (notification module) is one `@BatchMapping(typeName = "ChatRoom", field = "viewerCan")` registered on the interface, returning `ChatRoomViewerCanGraphQLDto`. It resolves only for rooms the viewer can already read; it adds no lookup path.
   - In B6: `sendMessage` = member (DMs reuse the `canMessage` logic).
   - `addMember`, `removeMember`, `rename`, `leave` and `updateMemberRole` are false for LeagueChatRoom and CasualGroupChatRoom (N6); otherwise use the `P:chat_room.yaml` checks.
6. Subscriptions: `gameEvents` executes the selection per subscriber, so `viewerCan` resolves with that subscriber's principal. Tests:
   - a status change flips `start` and `end` in the pushed payload;
   - an opposing captain's `viewerCan.confirmResult` goes false→true in the push that follows a report, and `reportResult`/`confirmResult` go to false in the push after a confirm;
   - an anonymous `gameEvents` subscriber receives `viewerCan` all-false and `viewerLeagueRole = null`.
7. **Separate follow-up PR (B6a): archived rooms become read-only.**
   - Add `ChatRoomService.markReadOnly(Long chatRoomId)` in `notification::service`, plus `read_only_at TIMESTAMPTZ` on `chat_room` in `V1__initial_schema.sql` (edited in place; I11 step 5).
   - Add `on(LeagueArchivedEvent)` and `on(GroupArchivedEvent)` handlers to the existing `J:league/listener/LeagueChatRoomSyncListener.java`. They must NOT live in notification: notification's `allowedDependencies` exclude league, and league already depends on `notification :: service`.
   - `sendChatMessage` rejects with a typed error, and `sendMessage` gains the `AND NOT read_only` term in that same PR.
8. Phase 2: one `@BatchMapping` each for League, Group and Organization, using the `hasPermission` batch overload (step 1).
9. List pages must not select `viewerCan`; page-size caps bound the cost.

**Client (C3).** `gameViewerCanFragment` lives in `W:src/lib/graphql-fragments.ts` and selects **all** GameViewerCan fields, core and league (one object type, so one fragment). The **same object** is spread into `gameQueryFields` (`W:src/app/[locale]/game/[id]/page.tsx:79-107`, used by both the authQuery and anonymous branches; anonymous gets all-false) and into the `gameEvents.game` selection (`W:src/hooks/use-game-subscription.ts:49-61`), because `game-live-reducer.ts:36-46` replaces `viewerCan` wholesale. A partial selection in either place would hide league controls on the first live event. Add `viewerCan: GameViewerCan` (non-optional) to `GameDetail` (`W:src/lib/types/game.ts`) and `GameEventGame` (`W:src/lib/types/game-event.ts:11-20`). Keep `viewerGameRole` selected for display. `generateMetadata` and the list/feed selections (`games/page.tsx`, `feed/actions.ts`, `user/[username]/page.tsx`) do not select `viewerCan` (step 9). Migrate every role-composition site:
- `game-detail-actions.tsx`: drop the `viewerGameRole == null` early return (league and group admins hold no GameRole) and render only when some flag is true; map `canStart`/`canEnd`/`canFinalize`/`canUnfinalize`/Edit/Invite/Delete/Editors to `viewerCan.start/end/finalizeResults/unfinalizeResults/update/invite/delete/manageEditors`.
- `team-card.tsx`
- the eight `*-stats-table.tsx` `canEdit` checks → `enterStats` (stats tables receive `canEnterStats: boolean` instead of `viewerGameRole`)
- `game-stats.tsx:146-147` `defaultOpen`
- `individual-participant-list.tsx` and `game-participants.tsx` → `join` / `addParticipants`
- `game-media-gallery.tsx` → `moderateMedia`

Chat: select `viewerCan { sendMessage addMember removeMember rename leave updateMemberRole }` at the interface level (outside `__on`, since `interface ChatRoom` declares it) **only** in `loadChatRoom` (`W:src/app/[locale]/chat/actions.ts:117`). Do not add it to `chatRoomInlineFragments` (`W:src/lib/graphql-fragments.ts:224-233`), which also feeds the room list and the `chatEvents` payload (step 9). Remove `canMessage` from `chatRoomInlineFragments` and from `DirectMessageChatRoomDetailNode` (`W:src/lib/types/chat.ts:136-140`), add `viewerCan: ChatRoomViewerCan` to `ChatRoomDetailBase`, and set send state from `roomData.viewerCan.sendMessage` for all room types (`conversation-view.tsx:220-223, 293-296`). `member-list-panel.tsx` gates Leave, Add, remove and the role-change/ownership-transfer controls (`:171-200`) on the matching flags. C3 must deploy before B6b, because selecting the removed `canMessage` would fail validation for every chat query.

Also:
- Handle `GameCancelledEvent` (N3) in the `gameEvents` `__on` list, `KnownGameEvent`, `isKnownGameEventType` and `game-live-reducer.ts`.
- Update the MSW fixtures (`tests/fixtures/mock-data/games.ts`, chat fixtures).
- Run the bare three-browser `npx playwright test` before marking C3 ready.

**Dissent.** None remaining.
- skeptic's objection to building League/Group/Org objects before any UI exists is resolved by tying phase 2 to the consuming PR.
- graphql-expert (hoist `canMessage`) and backend-impl/security (a single send boolean) accepted the ChatRoom object.

---

### I3 — Parent-scoped lookups

**Problem.**
- There is no `season`, `leagueTeam` or `gameSeries` query, and no `node(id)`.
- IDs are per-table Longs (`G:schema.graphqls:21-26`).
- The authorization model is "gate at the entry point, children trust reachability" (`.claudedoc/0102-leagues/league-read-cerbos.md`).
- One path breaks that model: `LeaveLeagueResponse.membership` and `LeaveGroupResponse.membership` return `LeagueMembership.league: League!` / `GroupMembership.group: Group!` (`G:league/league.graphqls:123`, `G:group/group.graphqls:109`) after access is revoked. A caller can then traverse `chatRoom`, `members` and `series(id)` of a group they just left.

**Decision.**
```graphql
extend type League {
  """Season of THIS league. Null if unknown or in another league."""
  season(id: ID!): Season
  """Team in any season of THIS league. Null otherwise."""
  team(id: ID!): LeagueTeam
}
extend type Group {
  """Series of THIS group. Null if unknown or in another group."""
  series(id: ID!): GameSeries
}
# LeagueMembership.league: League   (nullable; null when the viewer can no longer read it)
# GroupMembership.group:   Group    (nullable; same)
```
- No `node(id)` and no top-level child lookups (C7).
- Rewrite the `G:group/game-series.graphqls:1-6` header to say "reach via `Group.series(id)`, `Game.sourceSeries` or occurrences; never top-level".

**Rationale.** Parent scoping inherits the entry-point gate with zero policy code and matches the client's nested routes: one `league(idOrSlug){ season(id){…} }` query. `LeagueTeamController.java:202-213` already uses this FK-match pattern.

**Backend plan.**
- Service methods, each `@Transactional(readOnly = true)` and returning `Optional`:
  - `SeasonService.findInLeague(Long seasonId, Long leagueId)` → derived `SeasonRepository.findByIdAndLeagueId`
  - `GameSeriesService.findInGroup(Long seriesId, Long groupId)` → derived `GameSeriesRepository.findByIdAndGroupId`
  - `LeagueTeamService.findInLeague(Long teamId, Long leagueId)` → `@Query("select lt from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id = :teamId and s.leagueId = :leagueId")`. `@Query` is justified because LeagueTeam maps `seasonId` as a plain column with no association, so no derived query can express the join.
- `@SchemaMapping` in `SeasonController`, `LeagueTeamController` and `GameSeriesController` (argument-bearing, so not `@BatchMapping`), calling the services, never repositories, with no Cerbos call. The existing `LeagueTeamController.java:210` `seasonRepository.findById` is left as is.
- Membership back-refs: a `@BatchMapping` through `LeagueService.readableLeagueIds` / `groupService.findReadableByIds`.
- Schema test (C4): every field whose type is `League`, `Group` or `Owner` is backed by a resolver listed in a gated-resolver allowlist. Unknown fields fail the test.
- Tests: happy path; an id from another parent gives null; an unknown id gives null; `leaveGroup` returning `membership { group { id } }` gives `group=null`.

**Client.** None now. Future routes `/leagues/[org]/[league]/seasons/[id]`, `/teams/[id]` and `/groups/[slug]/series/[id]` use one nested query and `notFound()` on null.

**Dissent.** None.

---

### I4 — Standings

**Problem.**
- `J:league/competition/service/impl/StandingsServiceImpl.java:37-40` returns early when there are no rows, and `:96-98` sorts by winPct then teamId. There is no rank and teams with zero games are omitted.
- A FORFEITED game whose result row was deleted by dispute counts as a DRAW for both teams (`GameResultRepository.java:25-40` left-joins; `StandingsServiceImpl.java:63-76`).
- Draws are otherwise impossible:
  - `doReport` throws ScoreNotEnteredException on ties (`GameResultServiceImpl.java:174-176`).
  - `forfeitGame` requires a winner (`LeagueScheduleServiceImpl.java:255-288`).
  - `resolveWinner` treats equal scores as not entered (`J:core/service/impl/GameOutcomeServiceImpl.java:113-129`).
  - `Game.sportAllowsDraws` is documented false for every current sport (`G:league/game-result.graphqls:42-46`).

**Decision.**
```graphql
type StandingRow {
  """Standard competition rank (1,2,2,4). Teams share a rank iff (winPct, wins, losses) are equal."""
  rank: Int!
  team: LeagueTeam!
  wins: Int!
  losses: Int!
  """wins + losses."""
  gamesPlayed: Int!
  """wins / gamesPlayed. Null when gamesPlayed = 0 (render a dash)."""
  winPct: Float
}
extend type Season {
  """Every non-archived team (0-0 included) plus archived teams with ≥1 counting game.
  Order: winPct DESC (nulls last), wins DESC, losses ASC, then team.name ASC (case-insensitive), team.id ASC (display only; not a rank key).
  Winners are derived from current team scores (forfeits use the stored forfeit winner), so manager corrections to a FINALIZED game show up immediately (N1). No head-to-head or point differential in v1.
  Bounded by the number of LeagueTeams in the season, so not paginated."""
  standings: [StandingRow!]!
}
```
No `draws`, forfeit, points-for/against or differential columns. Each is additive later, e.g. if a draw-capable sport arrives.

**Backend plan.**
- `standingsForSeason`:
  - Seed rows from the season's non-archived LeagueTeams.
  - Remove the early return.
  - Keep `getGameWinners` for non-forfeit games and the stored forfeit winner for forfeits (N1).
  - **Exclude and log** a FORFEITED game with no row, and a confirmed game whose current scores are tied: `log.warn("standings_game_excluded seasonId={} gameId={} reason={}", ...)` with reason `FORFEIT_WITHOUT_RESULT` or `CONFIRMED_TIE`, once per game per computation. WARN because each case is a data bug or a manager edit an admin may need to follow up.
  - Apply the comparator and assign ranks in one pass.
  - `@Transactional(readOnly = true)`.
- Make `winPct` a nullable `Double`.
- Keep `Season.standings` as the existing `@SchemaMapping` (`SeasonController.java:241`). Batch it only if a multi-season selection appears.
- Update the `G:league/season.graphqls:54-75` docs.
- Tests:
  - 0-0 teams present
  - shared ranks 1,2,2,4
  - archived team with games present; archived team without games absent
  - FORFEITED game with no row excluded, not counted as a draw

  Depends on N1.

**Client.** None now. The future table renders rows as-is, with no sorting or ranking in TS, and a dash for null `winPct`. This matches `W:.claudedoc/0097-leagues/implementation.md:660`; drop any draws column there.

**Dissent.** backend-impl's amendment kept `draws`, documented as always 0. I adopted skeptic's removal instead. A column that is always 0 is surface we would regret, and backend-impl's underlying point (a nonzero draw signals a data bug) is handled by the exclude-and-log rule. The original winPct `Float!` preference (skeptic, graphql-expert) and forfeit columns (frontend-consumer, security) were not re-raised.

---

### I5 — Invitation flows

**Problem.**
- `InvitationConnection` and `InviteLinkConnection` are declared but nothing returns them (`G:invite/invitation.graphqls:107,215`).
- Invitation and InviteLink expose raw `ownerId: ID!` (`:64,:177`).
- The preview does not say whether a token is an invitation or a link, so the landing page cannot choose between `acceptInvitation` and `redeemInviteLink`.
- `resolveInvite` returns a preview with status EXPIRED for exhausted links but null for expired invitations (`J:league/shared/service/impl/InvitationServiceImpl.java:290-341`). The internal record also carries `ownerId` (`:306,:333`).
- Email recipients receive no email (`.claudedoc/0102-leagues/pr-11-progress.md:601-604`).

**Decision.** Ship now:
```graphql
extend type League {
  """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
  Ordered newest first (id DESC); page with first/after."""
  invitations(status: InvitationStatus = SENT, first: Int, after: String, last: Int, before: String): InvitationConnection!
  """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
  Excludes revoked/expired/exhausted links unless includeInactive. Ordered newest first (id DESC); page with first/after."""
  inviteLinks(includeInactive: Boolean = false, first: Int, after: String, last: Int, before: String): InviteLinkConnection!
}
extend type Group {
  """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
  Ordered newest first (id DESC); page with first/after."""
  invitations(status: InvitationStatus = SENT, first: Int, after: String, last: Int, before: String): InvitationConnection!
  """Admin-only (viewerCan.manageInvitations); empty connection for everyone else.
  Excludes revoked/expired/exhausted links unless includeInactive. Ordered newest first (id DESC); page with first/after."""
  inviteLinks(includeInactive: Boolean = false, first: Int, after: String, last: Int, before: String): InviteLinkConnection!
}

enum InviteTokenKind { INVITATION INVITE_LINK }
extend type InvitePreview { kind: InviteTokenKind! }

# G:league-common.graphqls, next to enum OwnerType; reused by N6 later
"""A League or Group that owns invitations, invite links and (later) managed chat rooms."""
interface Owner implements Node { id: ID!  name: String!  slug: String! }   # + logo: Resource with N7 (same PR, B7)
# League and Group declare `implements Owner & Node`.
# Invitation, InviteLink: remove ownerId; add
#   """Null when the viewer cannot read the owner.""" owner: Owner
# ownerType stays.

type EmailInvitationsUnavailableError implements Error { message: String! }   # member of SendInvitationsResult
```
- **Amended in U4 (0105 upload hardening, 2026-11-09):** B7 shipped `Owner` without `logo`. `logo: Resource` joins it in 0105 U4 (N7 amendment).
- InvitePreview keeps its flat summary (ownerName, ownerType, sport, coarsened memberCount, invitedByUser, displayAdmins; implemented per N4). It gets **no** owner object, no `ownerId` and no invitationId.
- `resolveInvite` returns null for every non-actionable token, exhausted links included. Document `InvitePreview.status` as always SENT.
- After accept or redeem, the client routes via `AcceptInvitationResponse.invitation.owner` / `RedeemInviteLinkResponse.inviteLink.owner`, which are readable now.
- `sendInvitations` rejects email-only recipients with `EmailInvitationsUnavailableError` **unconditionally** (no feature flag). The email-delivery PR deletes that branch.
- Deferred to the email-delivery PR, and only after N9 hashing:
  - `input DeclineInvitationInput @oneOf { invitationId: ID  token: String }`: mutation-only, rate-limited per IP+token, identical not-found for unknown and used tokens.
  - `CurrentUser.pendingInvitations` (by inviteeUserId).

**Rationale.**
- The flat preview already answers "what am I joining" without handing an UNLISTED league's subtree to anyone who holds a forwarded token.
- Routing is only needed after accept, when the owner is readable.
- Decline-by-token only matters for email recipients, who do not exist yet.
- `Owner` pairs with `OwnerType`, which avoids two identical shared types. It is an interface rather than a union because League and Group share id, name and slug (and logo after N7), so `owner` can render a name and avatar without two fragments (schema-design "prefer interfaces when types share fields").

**Backend plan.**
- Repositories:
  - `InvitationRepository` keyset `Window findByOwnerTypeAndOwnerIdAndStatus`
  - a Window variant of `InviteLinkRepository.findByOwnerTypeAndOwnerId`
  - Sort `Sort.by("id").descending()` (newest first; the client uses first/after) with `GraphQLScrollUtil.defaultKeysetPosition`.
  - In V1, replace `invitation_owner_idx ON invitation(owner_type, owner_id)` with `invitation_owner_status_idx ON invitation(owner_type, owner_id, status, id)`. The InviteLink listing (`includeInactive`) keeps `invite_link_owner_idx` and sorts by id DESC.
- Listing gate:
  - One owner-level `invitation:list` / `invite_link:list` check per parent via `LeaguePermissionContext.isAllowedMany` (I2 step 1), then an unfiltered keyset page. Return an empty Window on deny (precedent: `Game.invitations`, `G:game.graphqls:362-368`).
  - Policies: add `- actions: [list]  effect: EFFECT_ALLOW  derivedRoles: [league_admin, group_admin]` to `P:invitation.yaml` and `P:invite_link.yaml` (derivedRoles only, never with `roles:` in the same rule). Neither policy has a `list` action today, and an undefined action fails closed, so the listings would silently be empty without it.
  - Memoise `LeaguePermissionContext.ownerAttributes` per request.
- `owner`: a `@BatchMapping` on Invitation and InviteLink, grouped by ownerType, through `LeagueService.readableLeagueIds` / `groupService.findReadableByIds`.
- The `Owner` interface resolves through the default type resolver (C9). It strips the `GraphQLDto` suffix, so `LeagueGraphQLDto` resolves to `League`.
- `InvitePreview.kind` is set per branch in `resolveInvite`. Keep `ownerId` off `InvitePreviewGraphQLDto` and the SDL.
- Schema test: no field named `token` exists on Invitation, InviteLink or InvitePreview (InviteLink keeps `tokenPreview`).
- Tests:
  - an admin sees the listings; a member or stranger gets empty
  - UNLISTED invitation `owner` is null before accept and the League after
  - preview of each kind
  - an exhausted link resolves to null
  - an email-only recipient gets `EmailInvitationsUnavailableError`

**Client.** None now. Add a shared `ownerRefFragment` to `W:src/lib/graphql-fragments.ts` and use it for every `owner: Owner` selection (Invitation, InviteLink, and later `GroupChatRoom.managedBy`):
```ts
export const ownerRefFragment = {
  __typename: true, id: true, name: true, slug: true,
  __on: [{ __typeName: "League", organization: { slug: true } }],
};
```
Interface fields are selected outside `__on`; only routing fields that differ go per arm (use the array form when a second arm is added, because a single `__on` object silently drops the others). Do not select `sportType`, `visibility` or `status` under one response key in both arms: `League.sportType: SportType!` vs `Group.sportType: SportType` and the distinct `LeagueVisibility`/`GroupVisibility` and `LeagueStatus`/`GroupStatus` enums fail FieldsInSetCanMerge; alias them per arm (`leagueVisibility: { __aliasFor: "visibility" }`) as `gameMediaFragment` does. Client type: `type OwnerRef = { __typename: "League"; id: string; slug: string; name: string; organization: { slug: string } } | { __typename: "Group"; id: string; slug: string; name: string }`, field `owner: OwnerRef | null`. Routes are `/leagues/[organization.slug]/[slug]` and `/groups/[slug]`.

The future `/invite/[token]` Server Component:
- Reads the session, then calls `authQuery` when signed in and `query` when signed out (the `fetchLeagueForViewer` pattern), because `invitedByUser`/`displayAdmins` resolve through viewer-gated `User`. Wrap it as `const getInvitePreview = cache(async (token: string) => ...)` so `generateMetadata` and the page share one request. Branch on `kind`; `null` → `notFound()`.
- Shows "Sign in to accept" when signed out, and routes via the response's `owner`.
- Hides the email-recipient option in the send form and maps `EmailInvitationsUnavailableError` defensively.

Also remove the signed-out Decline CTA from `W:.claudedoc/0097-leagues/requirements.md:388`.

**Dissent.** None remaining.
- skeptic withdrew decline-by-token-now.
- security's `PublicUserSummary` proposal is rejected because `User` already viewer-gates PII (`G:user.graphqls:4-30`); security accepted.

---

### I6 — Mutation error-union convention

**Problem.**
- Exactly three `*Result` unions lack an Error member: `UpdateUserPreferencesResult` (`G:user-preferences.graphqls:44`), `UpdateUserResult` and `RotateIcalTokenResult`. The client spreads `errorFragment` into the preferences mutation (`W:src/app/.../settings/actions.ts:121-131`), so saves fail validation.
- `InviteLinkController.java:57-58` returns RateLimitError, which `CreateInviteLinkResult` (`G:invite/invitation.graphqls:506-508`) lacks, so type resolution fails at runtime.
- The `errors.graphqls:1-5` header says FORBIDDEN stays top-level.
- Unions are registered by hand: about 150 calls in `J:configuration/graphql/ResultUnionTypeResolverConfiguration.java`, which is the source of drift.
- Services reveal state before authz:
  - `reportWithScore` validates scores (`GameResultServiceImpl.java:147-149`) before the assert at `:159-165`. This leaks `TEAM_NOT_ON_GAME`; the writes themselves roll back.
  - `acceptInvitation` and `revokeInvitation` run lifecycle checks first (`InvitationServiceImpl.java:209-231`).
  - `P:invitation.yaml:47-94` embeds lifecycle state in the policy: revoke requires `status != ACCEPTED`; both accept rules require `status == SENT && isExpired == false`.

**Decision.** Conventions C1, C2 and C9, plus:
```graphql
"""<rewritten header: Rules 0-2 from §2 C1/C2>"""
interface Error { message: String! }
interface AuthorizationError implements Error { message: String! }
# InsufficientRoleError (existing, :96), InsufficientLeagueRoleError, InsufficientGroupRoleError,
# InsufficientOrganizationRoleError, InsufficientGameRoleError (N3) all: implements Error & AuthorizationError
type InvalidInputError implements Error { message: String!  field: String  code: String! }

union UpdateUserPreferencesResult = UpdateUserPreferencesResponse | InvalidInputError
union UpdateUserResult = UpdateUserResponse | InvalidInputError   # plus only errors the service really raises
union RotateIcalTokenResult = RotateIcalTokenResponse | RateLimitError
union CreateInviteLinkResult = CreateInviteLinkResponse | InvitationOwnerNotFoundError | InvalidInputError
                             | RateLimitError | InsufficientLeagueRoleError | InsufficientGroupRoleError
# Same role errors on SendInvitations, ResendInvitation, RevokeInvitation, RevokeInviteLink.
```

Policy change in `P:invitation.yaml` (identity-only rules):
- **accept:** two `roles: [user]` rules: (1) `R.attr.inviteeUserId == P.id`, (2) `R.attr.tokenMatches == true && R.attr.recipientMatches == true` (N9). Remove the `status` and `isExpired` terms.
- **decline:** a new explicit `decline` action with the same two identity rules (today `declineInvitation` reuses ACCEPT, `InvitationServiceImpl.java:269`); add `DECLINE` to `PlaygroundResourceAction`.
- **revoke:** league_admin or group_admin (derivedRoles only), with no `status` term.
- No rule may combine `roles:` and `derivedRoles:`.

The service runs `requireSentAndUnexpired` (or the revoke equivalent) immediately after authz. Before reordering any other service, audit its policy: move pure-lifecycle terms to the service first (C2). Role × state terms (the FINALIZED lock in game, team-instance, participant and stat policies) are out of scope for this audit and stay, because N1 depends on them.

**Rationale.**
- With identity-only policies, a legitimate invitee holding a stale link still passes authz and then gets `InvitationExpiredError`, so the UX skeptic defended is preserved without a special case.
- Typed role errors on unreadable resources would be a sharper existence oracle than FORBIDDEN, hence Rule 0.
- The interface lets one test assert Rule 2 structurally and gives the client one `... on AuthorizationError` branch.

**Backend plan.**
1. `G:errors.graphqls`:
   - Rewrite the header.
   - Add `AuthorizationError` and `InvalidInputError`.
   - Make all `Insufficient*RoleError` types (including the core `InsufficientRoleError`) declare `implements Error & AuthorizationError`.
2. Replace per-union registration with the C9 default resolver (`ClassNameTypeResolver` with the `GraphQLDto`-stripping extractor, set through one `GraphQlSourceBuilderCustomizer` → `builder.defaultTypeResolver(...)`). Keep every explicit resolver in `GraphQLConfig.java` (the C9 list of 13).
3. `SchemaConventionsTest` over `GraphQlSource`:
   - Every `*Result` union has an Error member.
   - No object or input type name ends in `Result`, except the allowlist {`GameResult`, `SendGameInvitationItemResult`} (C8).
   - Every mutation field whose `SourceLocation.sourceName` is under `league/`, `group/` or `invite/` returns a union with an `AuthorizationError` member.
   - Every union and interface resolves for at least one known DTO class, and every implementer of an explicitly resolved interface is returned for at least one DTO class (C9).
   - A reflection test: every `@MutationMapping` method carries `@PreAuthorize` (C1).
4. Add `common.exception.InvalidInputException(String field, String code)` (unchecked). Throw it instead of `IllegalArgumentException` at the user-facing sites: the field-specific branch of `ArgumentValueUtil.callIfNotOmittedRejectNull` (`fieldName + " must not be null"`, line 15; code `NULL_NOT_ALLOWED`), and `InviteLinkServiceImpl.java:93` (`maxUses`, `MUST_BE_POSITIVE`) and `:96` (`expiresAt`, `MUST_BE_FUTURE`). The "ArgumentValue must not be null" throws at `ArgumentValueUtil` lines 13 and 27 stay `IllegalArgumentException`: they are programming errors.
   - Controllers return `Object` and catch only `InvalidInputException`, building `InvalidInputError(message, field, code)` where `message` is a fixed per-code string, never `e.getMessage()` of an arbitrary exception: `UserPreferencesController.updateUserPreferences`, `UserController.updateUser` (source: `ArgumentValueUtil`, `J:user/service/UserPreferencesService.java:68`) and `InviteLinkController.createInviteLink`.
   - Controllers never catch `IllegalArgumentException`: it stays a programming-error signal (e.g. the `ParticipantMetadataServiceImpl` sport/metadata mismatch) and surfaces as INTERNAL_ERROR.
5. `UserIcalTokenController.rotateIcalToken` gains a rate limiter and maps `RateLimitException` to `RateLimitError`.
6. Add `permissionContext.requireReadable(resource)` and reorder:
   - `reportWithScore`: read (C2 step 2 for game-targeted league mutations), then assert, then validate.
   - `LeagueServiceImpl` update/archive.
   - `InvitationServiceImpl` accept, decline, revoke and resend: authz before lifecycle.
   - Token accept looks up by token regardless of status, so lifecycle errors stay typed.
   - Policy changes per the §4 policy table and the rules above, with AbstractIntegrationTest policy cases (C11).
7. A `@GraphQlTest` (AbstractGraphQlTest) test per controller error branch.

**Client.**
- **C0 hotfix:** drop `errorFragment` from the `updateUserPreferences` selection.
- **C2:** add to `W:src/lib/graphql-fragments.ts`:
  ```ts
  /** Spread ONLY into unions that contain an AuthorizationError implementer. */
  export const authorizationErrorFragment = { __typeName: "AuthorizationError", authorizationErrorType: { __aliasFor: "__typename" } };
  /** Spread ONLY into unions that contain InvalidInputError. */
  export const invalidInputErrorFragment = { __typeName: "InvalidInputError", field: true, code: true };
  ```
  These render `... on AuthorizationError { authorizationErrorType: __typename } ... on InvalidInputError { field code }`. `__typename` alone yields the concrete `Insufficient*RoleError`, so the aliased field is the structural discriminator for the one `... on AuthorizationError` branch.
- **Spread rule:** an inline fragment on a type the union cannot contain is a validation error that fails the whole operation (exactly today's preferences-save failure). Because C1 keeps legacy core mutations on top-level FORBIDDEN, these fragments are never added to a shared default selection; each mutation spreads them only when its SDL union lists a matching member.
- Extend `MutationError` / `extractMutationResult` (`W:src/lib/graphql-result.ts:16-41`) with `isAuthorizationError: boolean` (true when `authorizationErrorType != null`, and set by callers when `response.errors[*].extensions.classification === FORBIDDEN`), `field: string | null` and `code: string | null` (from InvalidInputError), so C2 maps `field` onto the TanStack form without per-action casts. Treat top-level FORBIDDEN and `AuthorizationError` the same.
- Re-add `errorFragment` and `invalidInputErrorFragment` to `updateUserPreferences` in C2 (after B3 is deployed).

**Dissent.** None remaining.
- skeptic's token-path exception is unnecessary under identity-only policies (same user-visible behaviour, no special case).
- skeptic's and graphql-expert's earlier opposition to the interface was withdrawn in ratification.

---

### I7 — Pre-submit discoverability; structured recurrence

**Problem.**
- Supported sports are learned only from `GameDefaultsRequiredError.supportedSports`.
- `G:group/game-series.graphqls:17-20` warns about SOFTBALL and SWIM, but GraphQL `SportType` has six values (`G:game.graphqls:73-81`), all in `GameDefaults.SUPPORTED_SPORTS`.
- `createGameSeries` takes raw RRULE text.

**Decision.**
- No sports-metadata query. Document "every SportType supports gameDefaults" on the enum, delete the SOFTBALL/SWIM sentence, and pin the invariant with a test.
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
# CreateGameSeriesInput.recurrence: WeeklyRecurrenceInput!  (rrule input removed)
# UpdateGameSeriesInput.recurrence: WeeklyRecurrenceInput
# GameSeries.recurrence: WeeklyRecurrence!; GameSeries.rrule: String! stays output-only
# RRuleInvalidError → RecurrenceInvalidError
```
`UpdateGameSeriesInput.recurrence` is the one exception to PATCH semantics *inside* the value. Omitting `recurrence` leaves the rule unchanged. Supplying it **replaces the whole rule**: an omitted `byDay` means dtstart's weekday and an omitted `end` means open-ended, not "unchanged". `recurrence: null` is rejected with `RecurrenceInvalidError(field: INTERVAL_WEEKS, code: "REQUIRED")` because `GameSeries.recurrence` is non-null. Document this on the input. The client types it as `recurrence?: WeeklyRecurrenceInput` (no `| null`) and always sends the full recurrence from the form.

**Backend plan.**
- Map the input to `RruleSubset(interval, Set<java.time.DayOfWeek>, Instant until, Integer count)` (`J:league/casual/rrule/RruleSubset.java`). The enum binds by name, so no converter is needed.
- Convert `untilDate` at end-of-day in the group timezone to UTC.
- Reuse the `RruleValidator` caps (interval 1-2, count ≤ 260, until ≤ 5y, upcoming ≤ 100), throwing `RecurrenceInvalidException(field)`.
- Store as an RRULE string (no migration). Output parses back through `RruleValidator`.
- If `CreateLeagueInput.gameDefaults` is service-required, make it non-null in the SDL.
- Tests:
  - every SportType value is in `SUPPORTED_SPORTS`
  - `untilDate` conversion across a DST boundary
  - `@oneOf` rejects both ends
  - each cap maps to its `RecurrenceField`

**Client.** None now. In the future series form:
- The Zod schema mirrors the caps.
- `byDay` is built as an `EnumType` array, and `end` as a one-key object.
- `field` maps to form fields.

**Dissent.** None (unanimous).

---

### I8 — Server-computed calendar feeds

**Problem.**
- The client would hardcode `/ical/league/{org}/{league}.ics` (tokenless for PUBLIC) and `/ical/group/{slug}.ics?token=`.
- The feed answers 200 with an empty calendar on any mismatch (`J:league/ical/controller/IcalFeedController.java:39-60`), so drift fails silently.
- One leaked user-wide `icalToken` opens every private feed the user can read.

**Decision.**
```graphql
type CalendarFeed {
  """Absolute https URL. Viewer-specific when isPersonal; never cache across viewers. webcal:// is a scheme swap."""
  url: String!
  """True when the URL embeds a viewer credential; UI must warn 'do not share'."""
  isPersonal: Boolean!
}
extend type League {
  """PUBLIC: tokenless for every viewer, members and anonymous viewers included. UNLISTED: personal for readers. Null when the viewer cannot read the league."""
  calendarFeed: CalendarFeed
}
extend type Group {
  """Members only; always personal. Null otherwise."""
  calendarFeed: CalendarFeed
}
```
- Personal URLs carry a feed-scoped token: `v1.<userId>.<HMAC(serverKey, userId|kind|ownerId|icalToken)>`.
- The existing `icalToken` is the per-user secret inside the MAC, so `rotateIcalToken` invalidates every scoped URL. No version column and no migration. Generate `icalToken` lazily if absent.
- **Amended in B8 (backend design-agent API review, 2026-10-29):**
  - `CurrentUser.icalToken` is deleted, not deprecated: no client ever selected it (gql-16: never deprecate an unselected field). `RotateIcalTokenResponse` returns `rotatedAt: DateTime!` instead of the secret, so no GraphQL output exposes a raw token.
  - Anonymous viewers of a PUBLIC league get the tokenless URL (the feed is already anonymous-readable). The SDL docs follow C6's "Null when …" form.
- **Hard gate:** no client UI shows copyable personal URLs until scoped tokens are live.

**Backend plan.**
1. Add the `playground.api-base-url` property with a startup check (a sibling of `web-base-url`; no default in `application.yaml`). Never derive it from request headers.
2. Add an `IcalUrlBuilder` that shares path constants (`IcalFeedPaths`) with `IcalFeedController`.
3. `@BatchMapping` for `League.calendarFeed` (org slugs from one `OrganizationService.findAllByIds`) and `Group.calendarFeed`, gated through `LeagueService.readableLeagueIds` and the membership batch.
4. The HMAC keyring `playground.ical.feed-hmac-keys` (`version → key`, e.g. `v1`) is declared in a `@Validated @ConfigurationProperties` class with no default in `application.yaml` (the repo has no `${...}` placeholders; secrets bind through Spring relaxed env binding). Prod and dev supply env `PLAYGROUND_ICAL_FEEDHMACKEYS_V1`; only `application-local.yaml` carries a labelled throwaway value; tests set it via `@DynamicPropertySource` in `AbstractIntegrationTest`. Startup fails fast if the keyring is empty, a version is not `v<positive int>`, or a key is shorter than 32 bytes (beside the api-base-url check). Use HmacSHA256 and encode the MAC base64url without padding. New tokens are signed with the highest version; removing a version from the keyring invalidates every personal URL signed with it, the same as an `icalToken` rotation (open question 7). `IcalFeedServiceImpl` does the following, in order:
   1. Load the user's `icalToken` by the token's userId.
   2. Recompute the MAC over (kind, ownerId) taken from the path.
   3. Compare with `MessageDigest.isEqual`.
   4. Run the live Cerbos read.

   An invalid MAC, a rotated `icalToken`, an unknown slug and a denied read all return the same 200 empty calendar, so the feed is not an existence oracle. Log invalid-MAC, rotated-token and denied-read cases at INFO (not WARN: a rotated token fails on every calendar poll) with userId and feed kind only.
5. Mask `token` in access logs and keep `Cache-Control: no-store, private`.
6. Tests:
   - PUBLIC league URL is tokenless even for a member
   - UNLISTED: personal for a member, null for a stranger
   - rotation invalidates old URLs
   - a group URL token fails on another group's feed and on a league feed
   - unknown slug and bad token produce identical responses

**Client.** None until the calendar UI. When built:
- Fetch with `authQuery` in a Server Component, never `unstable_cache` or force-cache (C3 client caching rule).
- Show the warning when `isPersonal`.
- Build `webcal://` by scheme swap.
- Call `revalidatePath` after rotate.
- Do not derive the origin from `NEXT_PUBLIC_API_SERVER_URL`.

**Dissent.** None remaining. skeptic's bare-string preference was not re-raised. backend-impl's derive-from-icalToken amendment is adopted and removes the migration.

---

### I9 — `User.leagues` (deferred)

**Decision.** Not built now. It is optional in `W:.claudedoc/0097-leagues/requirements.md:379`, there is no v1 UI, and it needs PM privacy sign-off: profile → public schedule → tokenless iCal is a location-tracking chain. Recorded contract:
```graphql
extend type User {
  """PUBLIC, ACTIVE leagues where this user has an active membership, ordered by joinedAt DESC.
  Empty when gated (profile not visible by the firstName predicate, showGameHistory=false, or a block either way).
  Never includes UNLISTED leagues."""
  leagues(first: Int, after: String): LeagueConnection!
}
```
- It returns `LeagueConnection`, not memberships, so `invitedBy` and departure data never reach profiles.
- `User.groups` is never added.
- Decide together with the N8 PUBLIC-roster question.
- When built: one SQL join with visibility/status/departed filters plus `isProfileVisibleTo` and the block check, with no per-league Cerbos calls, plus a parity test against `P:league.yaml`'s read rule (the SQL mirrors the policy, as `LeagueServiceImpl.java:274-277` already does).

**Dissent.** None (unanimous).

---

### I10 — GameStatus vs GameOutcome; winner; read gate

**Problem.**
- `GameStatus` gained CANCELLED and FORFEITED (`G:game.graphqls:46-53`), duplicated in `GameOutcome`.
- `GameResultSchemaContributor.result` (`:75-90`) and `outcome` (`:103-140`) load result rows with no league check. For a PUBLIC game in an UNLISTED league they expose `reportedBy`/`confirmedBy`, and `REPORTED_AWAITING_CONFIRM`/`CONFIRMED_WIN` reveal the association that d33c54c6 hid on `Game.league`.
- `findReadableByIds` costs one Cerbos call per league (`LeagueServiceImpl.java:235-239,339-342`), and this design applies the gate in about seven resolvers.

**Decision.**
- Keep both enums. GameStatus is authoritative; GameOutcome is a derived, total projection. Rename `GameOutcome.CONFIRMED_WIN` → `CONFIRMED`.
- `GameResult.forfeitWinnerTeamInstance` is replaced by:
  ```graphql
  """The winning team: the forfeit winner for forfeits, otherwise derived from current team scores.
  Null when the current scores are tied (a manager edited a FINALIZED game to a tie); such games are excluded from standings."""
  winnerTeamInstance: TeamInstance
  ```
  It is derived rather than persisted, by product-owner decision (N1), so manager corrections after confirmation flow through.
- No core `Game.winner` for now. It can be added later via a core SPI without a break.
- `Game.result` and `Game.outcome` are read-gated. For an unreadable league: `result = null`, and `outcome` is computed as for a non-league game (SCORE_ENTERED, NOT_REPORTED, or CANCELLED/FORFEITED from status).
- Upgrade `LeagueService` rather than adding a separate gate type: add `Set<Long> readableLeagueIds(Set<Long>, PlaygroundPrincipal)`, `@Transactional(readOnly = true)`.
  - It is memoised per request in the principal's attribute map (a `ConcurrentMap<Long,Boolean>` under a new `LeaguePrincipalAttributes` key, following `ATTR_ORG_ADMIN_IDS`).
  - Cache misses are filled with one batched `LeaguePermissionContext.isAllowedMany` call (I2 step 1).
  - Reimplement `findReadableByIds` (`LeagueServiceImpl.java:235-239`) on top of it, so existing callers get batching too and there is one read path.
  - Used by `Game.league` (`GameContextLeagueContributor.java:90`), `viewerLeagueRole`, `result`, `outcome`, league `viewerCan` flags, `Owner` fields and the membership back-refs.
  - **Memo lifetime over WebSocket.** "Per request" depends on two existing mechanisms that must stay in place: `AuthenticationGraphQlInterceptor.intercept` gives every operation `sessionPrincipal.withEmptyAttributes()`, and `SubscriptionEventPrincipalInstrumentation.beginSubscribedFieldEvent` clears `principal.attributes()` before each subscription event. The memo therefore lasts for one HTTP request or one pushed event, never for the session. It lives only in `principal.attributes()`, never in a bean or a static.

**Backend plan.**
- Java enum rename. Move `J:common/shared/GameOutcome.java` into the league module (`J:league/competition/domain`), since only league references it.
- `GameResult.winnerTeamInstance` batch resolver: forfeit column for FORFEITED games, otherwise `getGameWinners` for the batch, then a TeamInstance batch load.
- `result`/`outcome` call the gate once per batch and treat unreadable rows as non-league.
- Unit test: the GameStatus → GameOutcome mapping is exhaustive.
- Integration test: a stranger gets `result=null` and an outcome outside {REPORTED_AWAITING_CONFIRM, CONFIRMED}.
- Gate test: N resolvers on one page cost at most one Cerbos call per distinct league.
- Subscription test: a member removed from an UNLISTED league during an open `gameEvents` subscription gets `league`, `viewerLeagueRole` and `result` as null, and `outcome` outside {REPORTED_AWAITING_CONFIRM, CONFIRMED}, on the next push.
- No winner migration is needed (N1).

**Client.** N10 covers the enum. The future league UI reads `winnerTeamInstance`; the casual-game winner stays client-derived.

**Dissent.** None remaining. frontend-consumer and graphql-expert originally wanted a core `Game.winner`; both accepted deferral.

---

### I11 — Result dispute, void, audit, notifications

**Problem.**
- `GameResultServiceImpl.dispute` (`:229-253`) hard-deletes the row with no `confirmedAt` or status check.
- `P:game_result.yaml:61-70` grants dispute to `league_member`, contradicting requirements §5 (captain).
- `requireReportableStatus` (`:262-274`) omits FORFEITED.
- `GameResultDisputedEvent` is published (`:251`) but nothing listens, and once the row is deleted a listener cannot find the reporter.
- Captaincy survives departure: `findIdsWhereCaptain` filters only `archivedAt`, and nothing clears `captainUserId`. So removed captains can still report and confirm, and after narrowing they could still dispute.

**Decision.**
```graphql
"""Reject an UNCONFIRMED report. Captains of either team or league admins. Clears the report so it can be re-reported; notifies the reporter and admins with the note (≤ 1000 characters)."""
disputeGameResult(input: DisputeGameResultInput!): DisputeGameResultResult!
# DisputeGameResultInput.note: String  @Size(max = 1000); optional (open question 5)
type DisputeGameResultResponse { game: Game! }
union DisputeGameResultResult = DisputeGameResultResponse | GameNotFoundError | GameResultNotReportedError
  | GameResultAlreadyConfirmedError | GameNotReportableError | InsufficientLeagueRoleError | RateLimitError

"""League admin only. Voids a CONFIRMED, non-forfeit result: audit row, clears the result, moves the game FINALIZED → COMPLETE (scores become editable again), notifies both captains."""
voidGameResult(input: VoidGameResultInput!): VoidGameResultResult!
input VoidGameResultInput {
  gameId: ID!
  """Required, 1-1000 characters. Shown to both captains."""
  reason: String!   # @NotBlank @Size(max = 1000)
}
type VoidGameResultResponse { game: Game! }
type GameResultNotConfirmedError implements Error { message: String!  gameId: ID! }   # "use disputeGameResult"
union VoidGameResultResult = VoidGameResultResponse | GameNotFoundError | GameResultNotReportedError
  | GameResultNotConfirmedError | GameNotReportableError | InsufficientLeagueRoleError

# G:league/notification.graphqls, next to GameResultConfirmedNotification (:251)
"""A captain or league admin rejected a result you reported, or one in a league you administer."""
type GameResultDisputedNotification implements Notification & Node {
  id: ID!
  isRead: Boolean!
  createdDate: DateTime!
  """The game. Null if deleted or no longer visible to you."""
  game: Game
  disputedBy: User!
  """The disputer's note. Null when none was given (see open question 5)."""
  note: String
}
"""A league admin voided a confirmed result for a game your team played."""
type GameResultVoidedNotification implements Notification & Node {
  id: ID!
  isRead: Boolean!
  createdDate: DateTime!
  """The game. Null if deleted or no longer visible to you."""
  game: Game
  voidedBy: User!
  reason: String!
}
```
- Fix the `GameResultAlreadyConfirmedError` doc: remove "To re-report, dispute first".
- Undoing a forfeit is deferred (it needs a FORFEITED → COMPLETE FSM edge). Members who disagree with a confirmed result use `reportGameIssue`.
- Both mutations carry `@PreAuthorize("isAuthenticated()")` (C1). The 1000-character bound matches the existing `ReportGameIssueInputGraphQLDto.note` (`@Size(max = 1000)`); violations are top-level `BAD_REQUEST` (C1) and the client mirrors the bound in Zod.

**Backend plan.**
0. **Stale captain (security fix, ships in B2):**
   - `findIdsWhereCaptain` joins season → league_membership (same league, `departed_at IS NULL`). This membership-filtered query is the security guarantee; the clear below is data hygiene.
   - In every path that departs or removes a member (`LeagueMembershipServiceImpl.removeMember`, `leaveLeague`, and any `LeagueServiceImpl` path that publishes `LeagueMembershipChangedEvent` with `removedUserIds`), call the clear directly in the same transaction (same module, no cycle, so no after-commit listener and no stale window): derived `List<LeagueTeam> findByCaptainUserIdAndSeasonIdIn(Long userId, Collection<Long> seasonIds)` over the league's season ids, set `captainUserId = null`, `saveAll`. A JPQL bulk UPDATE is avoided because `LeagueTeam` has `@Version` (`LeagueTeam.java:42`). Publish one existing `LeagueTeamCaptainChangedEvent` per affected team, alongside the existing `LeagueMembershipChangedEvent`.
   - Tests (AbstractIntegrationTest): a removed captain gets `InsufficientLeagueRoleError` on report, confirm and dispute.
1. `dispute`, in C2 order: load and lock (`findWithLockById`, lock order per N1); read (C2 step 2: `game:read` AND `game_result:read`, else `GameNotFoundError`); Cerbos `game_result:dispute` → `InsufficientLeagueRoleError`; then state:
   1. FORFEITED or CANCELLED → `GameNotReportableException`.
   2. `confirmedAt != null` → AlreadyConfirmed.
   3. Write an audit row (DISPUTE, actor, note, snapshot).
   4. Delete the row.
   5. Publish `GameResultDisputedEvent` with `reportedById` captured before the delete.
   6. Return the Game.
2. `voidResult(gameId, reason, principal)`, in C2 order:
   1. Lock the game (`GameRepository.findWithLockById`, N1), then `gameResultRepository.findWithLockById`. Missing game, or `game:read` / `game_result:read` denied (UNLISTED league, stranger) → `GameNotFoundError` echoing only the input id.
   2. Cerbos `game_result:void` → `InsufficientLeagueRoleError`.
   3. No row → NotReported. `confirmedAt == null` → NotConfirmed. FORFEITED → NotReportable. These checks run after both locks are held.
   4. Write an audit row (VOID, reason, winner snapshot).
   5. Delete the row and `gameResultRepository.flush()`, then call core `GameLifecycleService.unfinalizeForVoidedResult(gameId, actorId)` (N1). It moves the game FINALIZED → COMPLETE and publishes `GameResultsUnfinalizedEvent` on `gameEvents`; the `GameFinalizationHook` it invokes finds no row and does nothing.
   6. Publish `GameResultVoidedEvent(Long gameId, Long leagueId, Long actorId, String reason, Long winnerTeamInstanceId, both source LeagueTeam ids)` in `J:league/competition/event` so the fan-out needs no lookup. All ids, including `actorId`, are Long (`playground_user.id`).
3. `requireReportableStatus` also rejects FORFEITED.
4. `P:game_result.yaml`: dispute = derivedRoles [`team_captain_for_game`, `league_admin`] (remove `league_member`); add a `void` action for derivedRoles [`league_admin`]; add `VOID` to `PlaygroundResourceAction`. AbstractIntegrationTest policy cases (C11).
5. Schema: edit `src/main/resources/db/migration/V1__initial_schema.sql` in place, per project convention (backend `CLAUDE.md:99`; no V2). Add after `game_result`:
   ```sql
   CREATE SEQUENCE game_result_audit_seq START WITH 1 INCREMENT BY 50 CACHE 50;
   CREATE TABLE game_result_audit (
       id                      BIGINT PRIMARY KEY DEFAULT nextval('game_result_audit_seq'),
       game_id                 BIGINT NOT NULL REFERENCES game(id) ON DELETE CASCADE,
       action                  TEXT NOT NULL,
       actor_id                BIGINT NOT NULL REFERENCES playground_user(id),   -- same FK behaviour as game_result.reported_by_id
       reason                  TEXT,
       winner_team_instance_id BIGINT REFERENCES team_instance(id),
       snapshot                JSONB NOT NULL,
       created_date            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
       last_modified_date      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
       created_by              BIGINT,
       last_modified_by        BIGINT,
       CONSTRAINT game_result_audit_action_chk CHECK (action IN ('DISPUTE','VOID','UNFINALIZE')),
       CONSTRAINT game_result_audit_reason_chk CHECK (action <> 'VOID' OR reason IS NOT NULL)
   );
   CREATE INDEX game_result_audit_game_idx ON game_result_audit (game_id, created_date);
   CREATE INDEX game_result_audit_winner_idx ON game_result_audit (winner_team_instance_id) WHERE winner_team_instance_id IS NOT NULL;
   ```
   - Sequence ids match V1 (47 `CREATE SEQUENCE ... INCREMENT BY 50`, zero IDENTITY columns) and every entity's `@SequenceGenerator`.
   - Entity `GameResultAudit extends AbstractAuditingEntity<Long>` in `J:league/competition/domain`, `@SequenceGenerator(sequenceName = "game_result_audit_seq", allocationSize = 50)`, `@Enumerated(EnumType.STRING) GameResultAuditAction action`, no setters after construction, and a repository with `save` only (append-only).
   - Drop the dead `disputed_by_id`, `disputed_at`, `dispute_note` columns and the `game_result_not_both_confirmed_and_disputed` constraint from `game_result` (V1:1648-1657) and the matching `GameResult.java:50-57` fields and accessors: nothing sets them (dispute deletes the row), and the audit table now records disputes.
6. `J:league/listener/LeagueNotificationFanoutListener.java`:
   - `on(GameResultDisputedEvent)` sends GAME_RESULT_DISPUTED to the reporter and league admins.
   - `on(GameResultVoidedEvent)` sends GAME_RESULT_VOIDED to both captains.
   - Add `GameResultDisputedNotificationGraphQLDto` / `GameResultVoidedNotificationGraphQLDto` cases to the `Notification` switch in `GraphQLConfig.java:270-326` (C9), and the matching notification-type enum values.
   - Test: a `notificationEvents` subscriber receives each type with a resolved `__typename`.
7. No data-fix migration. V1 is edited in place per backend `CLAUDE.md:99` ("Nothing is using this DB right now"). The dev deploy (`.github/workflows/deploy-dev.yml`, workflow_dispatch only) runs `docker compose up -d api` and does **not** reset Postgres, so each PR that edits V1 states in its description that the dev DB must be dropped and recreated manually (Flyway checksum validation fails otherwise). The I4 test "FORFEITED game with no row excluded" pins the invariant. If the dev DB turns out not to be disposable, see open question 8.
8. Expose `viewerCan.disputeResult` and `voidResult` (I2).
9. Update the PR-7 tests that assert member dispute.

**Client.** None now. Future league game page:
- "Dispute this report" dialog gated on `viewerCan.disputeResult`.
- "Void confirmed result" dialog with a required reason, gated on `viewerCan.voidResult`.
- The dispute and void server actions verify the session and Zod-validate `gameId` and `reason`/`note` (trimmed; reason non-empty; max 1000, the backend cap stated in the SDL) inside the action, before `authMutate`.
- Both refresh from the returned `game`.

**Dissent.** None remaining. skeptic withdrew the audit-table objection: after a void the audit snapshot is the only record of the confirmed score.

---

### N1 — Confirming a result finalizes the game; standings follow manager corrections

> **Revised by product-owner decision (2026-10-20), superseding the ratified draft.** The panel proposed persisting a winner snapshot at report time and adding a league-only `GameScoreEditGuard` that locked team scores once a result was reported. The product owner chose instead to reuse the existing `FINALIZED` lock so that game owners and editors (and league admins, via N2b) can still correct scores after confirmation. This closes former open question 4.

**Problem.**
- `GameResultServiceImpl.confirm` (`J:league/competition/service/impl/GameResultServiceImpl.java:195-230`) only sets `confirmedBy/confirmedAt`. It never touches `Game.gameStatus`, and no Cerbos policy reads the confirmed state. So a confirmed league game stays SCHEDULED/IN_PROGRESS/COMPLETE, and every participant who could edit scores before confirmation still can.
- `StandingsServiceImpl.java:53-68` derives winners from live scores (`getGameWinners`), while the outcome resolver reports `CONFIRMED_WIN` from the row alone. Its comment (`GameResultSchemaContributor.java:138-139`) calls the row "the source of truth", but the row stores no winner for non-forfeit games.
- League games are usually reported without ever being started or ended. Reporting only rejects CANCELLED (`requireReportableStatus`, `:267-273`), while the core FSM only allows `FINALIZE` from COMPLETE (`J:common/shared/GameStatus.java`). So `finalizeGameResults` cannot be reused as-is.
- The existing `FINALIZED` lock already does what is wanted (`docs/authorization.md:193,256-261,308`; `P:team_instance.yaml`): non-managers cannot change scores, rosters or participants, while game owners, editors and `game_group_admin` keep write access and can unfinalize.

**Decision.**
- **Confirming finalizes.** Add a lifecycle event `GameLifecycleEvent.CONFIRM_RESULT` that moves SCHEDULED, IN_PROGRESS and COMPLETE → FINALIZED. Only the league `confirm()` path uses it (through the core method `GameLifecycleService.finalizeForConfirmedResult`); core `finalizeGameResults` keeps its COMPLETE-only rule.
- **Managers can still correct.** After confirmation, the existing `FINALIZED` Cerbos rules apply unchanged: owners and editors (plus league admins once N2b ships `game_league_admin`) may edit team scores; participants may not. No new score lock, SPI or error type.
- **Standings follow current scores.** No winner snapshot. Standings and `GameResult.winnerTeamInstance` derive the winner from current team scores via the batched `GameOutcomeService.getGameWinners`, except for forfeits, which keep the stored `forfeit_winner_team_instance_id`. A manager's correction therefore updates standings immediately, by design.
- **A confirmed game with no derivable winner** (a manager edited it to a tie) is excluded from standings and logged, the same as I4's forfeit-without-row rule. `GameResult.winnerTeamInstance` is null in that state (see I10).
- **Unfinalizing clears confirmation.** When `unfinalizeGameResults` runs on a league game that has a confirmed result, the result goes back to REPORTED_AWAITING_CONFIRM (`confirmedBy/confirmedAt` set to null), in the same transaction. Participants regain edit rights only together with a fresh confirm cycle, so a confirmed result can never sit beside editable-by-anyone scores.
- **Between report and confirm**, scores remain editable under the normal `statEntryMode` rules. The confirmer confirms whatever the scores show at confirm time; the winner is derived then, and `doReport`/`confirm` reject a tie with `ScoreNotEnteredError`.
- **`voidGameResult` (I11)** also unfinalizes: it deletes the row and moves the game FINALIZED → COMPLETE.
- **The confirm response returns the game** (additive), matching I11's dispute and void responses:
  ```graphql
  type ConfirmGameResultResponse {
    result: GameResult!
    """The game, now FINALIZED, so callers can refresh status, outcome and viewerCan in one round trip."""
    game: Game!
  }
  ```

**Backend plan.**
- `GameStatus`: add `CONFIRM_RESULT` transitions to FINALIZED from SCHEDULED, IN_PROGRESS and COMPLETE. FSM unit tests (`@ParameterizedTest @EnumSource(GameStatus.class)`, C11) cover each source state and rejection from CANCELLED/FORFEITED/FINALIZED.
- **Core lifecycle methods.** League code never writes `Game.gameStatus` or constructs core subscription events; the FSM and `gameEvents` publishing stay in core, consistent with N3 moving cancel into core. Add to core `GameLifecycleService`:
  - `Game finalizeForConfirmedResult(Long gameId)`: locks the game, applies `GameLifecycleEvent.CONFIRM_RESULT`, saves, and calls `gameEventPublisher.publishAfterCommit(new GameResultsFinalizedEvent(gameId, now))` exactly as `finalizeGameResults` does (`GameLifecycleServiceImpl.java:110`).
  - `Game unfinalizeForVoidedResult(Long gameId, Long actorId)`: locks the game, applies `UNFINALIZE`, invokes the `GameFinalizationHook` list exactly as `unfinalizeGameResults` does, and publishes `GameResultsUnfinalizedEvent` (`GameLifecycleServiceImpl.java:124`).
  - Both are `@Transactional` (default REQUIRED, joining the caller's transaction), make **no** Cerbos call, and carry javadoc stating they may be called only after the league module has authorised `game_result:confirm` / `game_result:void`. No controller exposes them. Confirmers include captains, who hold no `game:update`, so confirm cannot reuse the authorized core path; void uses the same no-authz contract so it does not depend on N2b principal enrichment.
- `GameResultServiceImpl.confirm`: in C2 order (read via `game:read` AND `game_result:read`, then `game_result:confirm`), then under the locks below re-run `requireReportableStatus` and the not-confirmed check, derive the winner (reject a tie with `ScoreNotEnteredException`), set `confirmedAt/By`, and call `finalizeForConfirmedResult` in the same transaction.
- **Locking.** The existing lock is on `game_result` only, `confirm()` reads Game and runs `requireReportableStatus` before taking it (`GameResultServiceImpl.java:196-213`), and Game has no `@Version`. Once confirm writes `game_status`, a concurrent cancelGame/forfeitGame/endGame/unfinalize could be silently overwritten (a CANCELLED game ends up FINALIZED). So:
  - Add core `GameRepository.findWithLockById(Long id)` with `@Lock(LockModeType.PESSIMISTIC_WRITE)`, matching the existing `findWithLock*` convention (`GameResultRepository.java:22-23`, `TeamInstanceRepository.java:49-51`).
  - Every lifecycle transition (start, end, finalize, unfinalize, cancel, forfeit, `CONFIRM_RESULT`, and void's `UNFINALIZE`) loads the game through it as its first statement.
  - Lock order is always game → game_result → team_instance. League confirm and void take the game lock first (league may use `core :: repository`), then `gameResultRepository.findWithLockById`, and re-run the state checks after both locks are held.
  - `voidResult` calls `gameResultRepository.flush()` after `delete(result)` and before `unfinalizeForVoidedResult`, so the hook's locked lookup cannot see the removed row.
  - Known residual race: a participant score edit authorized just before confirm commits can still land after it. That race already exists for `finalizeGameResults`; it is accepted (or later closed by having score writes read game status under `PESSIMISTIC_READ`).
- **Unfinalize clear: synchronous SPI.** Core SPI `GameFinalizationHook { void beforeUnfinalize(Long gameId, Long actorId); }` (actor needed because `game_result_audit.actor_id` is NOT NULL) in `core.service`, next to `GameGroupAccessLookup`. It is injected into `GameLifecycleServiceImpl` as `List<GameFinalizationHook>` through its `@Autowired` constructor and invoked in order (zero or more implementations; no default bean, matching the `GameGroupAccessLookup` precedent and avoiding bean-registration-order reasoning). `unfinalizeGameResults` (`:117-125`) and `unfinalizeForVoidedResult` call it inside their transaction. The league implementation is a `@Component` in `J:league/competition/service/impl`: if a confirmed `game_result` exists, it takes the row lock (order game → game_result), clears `confirmedAt/By`, and writes an audit row (`UNFINALIZE`, actor) to the I11 `game_result_audit` table. Any failure rolls the unfinalize back. Why an SPI rather than a listener: `publishAfterCommit` does publish its ApplicationEvent synchronously inside the transaction (`GameEventPublisherImpl.java:39-47`), so a plain `@EventListener` would work today, but this codebase's dominant cross-module listener is `@ApplicationModuleListener` (after commit, async), and a routine "alignment" of the annotation would silently drop the protected clear. A typed SPI cannot drift that way.
- **Policies.** Do not remove any `game_status != "FINALIZED"` term while doing the I6 policy audit (C2): those terms are the lock this decision reuses.
- **Live game events.** Every N1 status change reaches open game pages through `gameEvents`:
  - confirm: `finalizeForConfirmedResult` publishes `GameResultsFinalizedEvent` via `publishAfterCommit`;
  - `voidGameResult` and every unfinalize path: `GameResultsUnfinalizedEvent` via `publishAfterCommit`;
  - N3 `cancelGame`: the new `GameCancelledEvent` `GameEvent` (N3).
  - Never call `applicationEventPublisher.publishEvent` a second time for the same record: `publishAfterCommit` already delivers it to in-process listeners (e.g. `LeagueNotificationFanoutListener`), so a second call would deliver it twice.
- `StandingsServiceImpl`: keep `getGameWinners` for non-forfeit games; add the exclude-and-log path (I4) for confirmed games with no derivable winner.
- **Contract text.** Fix the misleading comment at `GameResultSchemaContributor.java:138-139`, and rewrite the SDL descriptions in `G:league/game-result.graphqls`, which are the client-facing contract and currently describe the superseded model:
  - (a) file header (`:1-7`): drop `viewerCanReportResult`/`viewerCanConfirmResult` and point to `GameViewerCan`;
  - (b) `Game.result`: "Reported or confirmed result, or null when none is recorded or the viewer cannot read the league (C4). Disputes and voids clear it.";
  - (c) `enum GameOutcome`: replace "Once a GameResult row exists, that row is the source of truth — post-confirm score edits do not roll the state back" with "CONFIRMED means the result row is confirmed and the game is FINALIZED. Managers may still edit scores; the winner is always derived from current scores (GameResult.winnerTeamInstance). Unfinalizing returns the outcome to REPORTED_AWAITING_CONFIRM.";
  - (d) `CONFIRMED`: "Result confirmed; Game.gameStatus is FINALIZED. GameResult.winnerTeamInstance may be null if a manager has since edited the scores to a tie.";
  - (e) `FORFEITED`: refer to `GameResult.winnerTeamInstance`, not `forfeitWinnerTeamInstanceId`;
  - (f) `disputeGameResult`: the I11 description instead of "Hard-deletes the GameResult row".
- No column rename, backfill or NOT NULL migration for the winner. The I11 audit table still ships in B4.
- Tests (AbstractIntegrationTest unless noted, C11):
  - confirm moves a SCHEDULED, an IN_PROGRESS and a COMPLETE league game to FINALIZED
  - after confirm, a participant's score edit is denied and an owner's is allowed, parameterized over every SportType
  - an owner's post-confirm edit that flips the winner flips standings; one that creates a tie removes the game from standings
  - unfinalize on a confirmed league game returns the result to REPORTED_AWAITING_CONFIRM and writes an audit row; on a casual game it is unchanged; a failing hook rolls the unfinalize back
  - void moves the game to COMPLETE
  - two concurrent transactions (confirm vs `cancelGame`) leave the game in exactly one terminal state, with no lost update
  - a `gameEvents` subscriber sees FINALIZED with `outcome = CONFIRMED` after confirm, COMPLETE after void, and CANCELLED after `cancelGame`

**Client.** The game page already handles FINALIZED (`unfinalizeGameResults` and the edit gates), and C3 gates Unfinalize on `viewerCan.unfinalizeResults`. When `game.league != null` and `outcome == CONFIRMED`, the Unfinalize confirmation dialog states that it reopens result confirmation. The future league UI should also explain that standings reflect manager corrections. No new error mapping. Standings are fetched per request (C3 client caching rule), because manager corrections on the core game page never revalidate a season tag.

**Dissent.** The panel's design (snapshot plus a lock at report) is superseded by the product-owner decision. The trade-off accepted: managers can change a confirmed W/L without a second confirmation; the protection is that only managers can, and unfinalizing restarts confirmation. If silent post-confirm edits become a problem, the follow-up is an audit row or notification on manager score edits to FINALIZED league games (deferred).

---

### N2 — Admin derivation

**Problem.**
- `LeagueController.viewerIsAdmin` (`J:league/competition/controller/LeagueController.java:375-397`) checks only `membership.role == ADMIN`, while `P:league.yaml` grants `league_admin` to org admins.
- `P:game.yaml:51-59` has no league role, so only the admin who scheduled a league game can start or end it.
- `game_group_admin` appears only in `game.yaml`, `team_instance.yaml`, `individual_participant.yaml` and `derived_roles_game.yaml`, not in per-sport stat policies.

**Decision.**
- (a) `League.viewerIsAdmin` equals the Cerbos `league_admin` derived role (membership ADMIN OR admin of the owning org). Document: "viewerMembership may be null while viewerIsAdmin is true." It is deprecated once I2 phase 2 ships and removed after C4+ migrates (§4 deferred list). `Group.viewerIsAdmin` is already correct.
- (b) `game_league_admin` in `derived_roles_game.yaml`, mirroring `game_group_admin` exactly: `parentRoles: ["user"]`, condition `all: [has(P.attr.leagueAdminIds), size(P.attr.leagueAdminIds) > 0, R.attr.game_league_id in P.attr.leagueAdminIds]`. Both sides are **string-encoded** ids, like `groupAdminIds` (`GamePermissionPrincipals.java:64-68`) and `game_group_id` (`ResourceAttributeEnrichers.withGameGroup`); `leagueAdminIds` includes the leagues of administered orgs.
  - Action-led: append `game_league_admin` to the `derivedRoles` list of each existing rule that names `game_group_admin`, never as a rule with `roles:` and never duplicated: `P:game.yaml:47` (the PRIVATE `read` branch) and `:59` (update/start/end), the new `game:cancel` rule (N3), `P:team_instance.yaml:27-35` (create/update/delete/add_user/remove_user) and `P:individual_participant.yaml:29` (create/delete).
  - **Read is required.** League games take their visibility from the request (`LeagueScheduleServiceImpl.java:172`), so a PRIVATE league game is otherwise unreadable to a non-owner league admin. C2 step 2 would then return `GameNotFoundError`, and the N1 correction path would fail.
- Per-sport stat policies are unchanged: neither group nor league admins get per-player stat writes (open question Q3).
- N1 depends on (b): today only the admin who scheduled a league game is its owner (`LeagueScheduleServiceImpl.java:176`), so without `game_league_admin` no other league admin could correct a confirmed (FINALIZED) game.

**Backend plan.**
- (a) `League.viewerIsAdmin` = one batched Cerbos `league:update` check (`P:league.yaml` grants update/archive only to `league_admin`) over the batch's league resources, built with `LeaguePermissionContext.leagueResource` and `buildPrincipal`, through `LeaguePermissionContext.isAllowedMany` (I2 step 1). Delete the Java membership/role comparison (`LeagueController.java:375-397`), which is exactly the kind of Cerbos copy that drifts. Anonymous → false without a call.
- (b) Add a core SPI `GameLeagueAccessLookup` in `core.service`, a sibling of `GameGroupAccessLookup`, implemented by the league module (`LeaguePrincipalAttributeContributor`). Core cannot read league tables. Do not generalise or rename the existing SPI.
  - `GamePermissionPrincipals.build` attaches `leagueAdminIds` next to `groupAdminIds`, memoising `GameLeagueAccessLookup.load(userId)` with `principal.getAttribute("core.gameLeagueAccess", ...)` the same way it memoises group access, so `SubscriptionEventPrincipalInstrumentation` refreshes it per event.
  - `game_league_id` comes from the DB game row, never from input. Add a `ResourceAttributeEnrichers.withGameLeague(base, leagueId)` decorator, used by every game / team-instance / individual-participant resource builder.
  - Keep the `size() > 0` short-circuit so query plans stay simple.
  - **Query-plan adapters.** Adding `game_league_admin` to `game:read` puts `request.resource.attr.game_league_id` into every game read query plan for league admins. Register it in BOTH adapters, next to `game_group_id`: `GameVisibilityAttributeMaps` (JPA, `gamePath.get("leagueId").in(toLongIds(val))`, empty → disjunction) and `GameServiceImpl`'s SQL map (`g.league_id IN (:p)`, empty → FALSE). Without them `JpaQueryPlanAdapter.java:100` throws `Unknown attribute` and the game feed breaks for every league admin. `game_league_idx` / `game_league_start_idx` already index `league_id`.
  - Audit the 32 `GamePermissionPrincipals` call sites: start, end, update, cancel and team-instance writes must use the enriched principal, because the plain `SecurityUtil` principal never matches derived roles.
- Tests (AbstractIntegrationTest, C11):
  - an org admin of the owning org starts a league game they did not create; an org admin of another org cannot
  - a co-admin updates team scores (team_instance)
  - a PlanResources game-list test for a league admin: the PRIVATE league game is listed; a non-admin's plan is unchanged
  - query-plan list filters are unchanged for users with no leagues
  - principal attribute size for users in many leagues

**Client.** None directly; it surfaces through `viewerCan`. Future league UI must not assume `viewerMembership != null` for admins.

**Dissent.** None.

---

### N3 — `cancelGame` moves to core

**Problem.** `G:group/game-series.graphqls:293-297` tells group admins to "cancel its Game", but `LeagueScheduleServiceImpl.cancelGame` (`:236-251`) requires a league game and league UPDATE.

**Decision.**
```graphql
# G:game.graphqls
"""Cancel a SCHEDULED game. Owner, editor, group admin (group games) or league admin (league games)."""
cancelGame(input: CancelGameInput!): CancelGameResult!
input CancelGameInput {
  gameId: ID!
  """Optional, at most 1000 characters."""
  reason: String   # @Size(max = 1000)
}
type CancelGameResponse { game: Game! }
union CancelGameResult = CancelGameResponse | GameNotFoundError | InvalidGameStatusTransitionError | InsufficientGameRoleError
"""The game was cancelled."""
type GameCancelledEvent implements GameEvent { game: Game!  occurredAt: DateTime! }

# G:errors.graphqls, next to InsufficientRoleError
type InsufficientGameRoleError implements Error & AuthorizationError { message: String!  gameId: ID! }
```
- Remove the league `cancelGame` field (`G:league/schedule.graphqls:34-39`; it has no consumer) AND its types `CancelGameInput` (`:83`), `CancelGameResponse` (`:104`) and `union CancelGameResult` (`:179`), plus their Java DTOs. Spring merges every `.graphqls` file into one schema, so leaving the league copies fails the schema build. The `CancelGameResult` registration in `ResultUnionTypeResolverConfiguration` disappears with C9.
- Today's `J:league/competition/event/GameCancelledEvent(Long gameId, Long leagueId, Long cancelledById)` moves to `J:core/service/dto/event`, next to GameStartedEvent and GameEndedEvent, as `GameCancelledEvent(Long gameId, Long leagueId, Long groupId, Long actorId, String reason, Instant occurredAt)`. It joins the sealed `GameSubscriptionEvent` permits list (`J:core/service/dto/event/GameSubscriptionEvent.java`), which requires `occurredAt()`. The GraphQL `GameCancelledEvent` exposes only `game` and `occurredAt`, never `actorId` or `reason`.

**Backend plan.**
- `GameServiceImpl.cancelGame`, `@PreAuthorize("isAuthenticated()")` on the controller (C1), in C2 order: load the game through `GameRepository.findWithLockById` (N1 locking) → `game:read` with the enriched principal (`GamePermissionPrincipals`) → `GameNotFoundError` if missing or unreadable → Cerbos `game:cancel` (new action, derivedRoles [`game_owner`, `game_editor`, `game_group_admin`, `game_league_admin`] only; add `CANCEL` to `PlaygroundResourceAction`) → `InsufficientGameRoleError` → FSM transition (SCHEDULED only) → `gameEventPublisher.publishAfterCommit(new GameCancelledEvent(...))`. That single call also delivers the ApplicationEvent in-transaction to `LeagueNotificationFanoutListener` (`GameEventPublisherImpl.java:39-47`); do not call `publishEvent` again (it would deliver twice).
- Add `GameCancelledEventGraphQLDto` and the matching `case` to the `GameEvent` switch (`GraphQLConfig.java:200-224`, C9).
- Add `"core :: service.dto.event"` to the league `allowedDependencies`; it is missing today.
- Repoint `LeagueNotificationFanoutListener.on(GameCancelledEvent)` (`:176`) to the core event. Add the group occurrence/RSVP handler next to the `GameSeriesServiceImpl` cancel path (`:361`).
- Delete the league controller and service path.
- Tests (C11): owner/casual, group admin/occurrence, league admin/league game, non-SCHEDULED → transition error, stranger on a readable game → `InsufficientGameRoleError`, stranger on a PRIVATE game → exactly the `GameNotFoundError` a nonexistent id gets, anonymous → top-level `UNAUTHORIZED`, and a `gameEvents` subscriber receives `GameCancelledEvent`.

**Client.** N10 must be deployed first. The paired client change (C3) adds `GameCancelledEvent` to the `gameEvents` `__on` list, `KnownGameEvent`, `isKnownGameEventType` (`W:src/lib/types/game-event.ts:101-113`, which drops unknown typenames) and `game-live-reducer.ts`; until then an open page picks up a cancel on reload. Later, add a Cancel action gated by `viewerCan.cancel`.

**Dissent.** None.

---

### N4 — Implement `resolveInvite`

**Problem.**
- `InvitationServiceImpl.resolveInvite` (`:290-341`) hardcodes ownerName `""`, sport null, memberCount 0 and empty admins.
- `InvitePreviewGraphQLDto` exposes `invitedByUserId`/`displayAdminUserIds`, while the schema declares `invitedByUser`/`displayAdmins`, and no `@SchemaMapping` exists for InvitePreview.
- Non-null `displayAdmins` therefore null-bubbles for every valid token.

**Decision.** Implement it fully:
- `ownerName` and `sport` come from the League or Group.
- `memberCount`: exact for PUBLIC leagues; otherwise floored to a multiple of 5, minimum 5.
- `invitedByUser`, and `displayAdmins` (up to 3 admins by join date).
- `kind` (I5); null for non-actionable tokens (I5).

**Backend plan.**
- Enrich via the League/Group services plus a limit-3 admin query.
- `@BatchMapping(typeName="InvitePreview")` for the user fields via `BatchUserResolver`.
- Happy-path GraphQlTester tests for both token kinds.

**Client.** Unblocks `/invite/[token]`. **Dissent.** None.

---

### N5 — Nullable `chatRoom`

**Problem.** `LeagueController.leagueChatRoom` (`:353-373`) catches every RuntimeException and returns null into `chatRoom: ChatRoom!` (`G:league/league.graphqls:79`, `G:group/group.graphqls:76`). An anonymous viewer of a PUBLIC league gets `league=null` plus an error.

**Decision.** `"""Null when the viewer is not a member of the room (anonymous viewers and non-member org admins included).""" chatRoom: ChatRoom` on both types.

**Backend plan.**
- Replace the per-league `getChatRoomStrict` loop with one batched membership query, in both `LeagueController` and `GroupController`.
- Catch only access-denied and not-found.
- Test: anonymous viewer on a PUBLIC league gets the league with `chatRoom=null`.

**Client.** None; the future page treats null as "join to chat". **Dissent.** None.

---

### N6 — Managed chat rooms

**Problem.**
- `ChatRoomServiceImpl` add (`:368-379`), leave (`:555-569`) and rename (`:471-475`) exclude only DMs. A league member can add a mutual-follow outsider, who then reads an UNLISTED league's chat.
- Leaving desyncs membership. `requireAggregateChatRoom` (`:297-306`) is used only by sync.

**Decision.**
- `addChatRoomMember`, `removeChatRoomMember`, `leaveChatRoom`, `renameChatRoom` and `updateChatRoomMemberRole` reject LeagueChatRoom and CasualGroupChatRoom with a new error, added to those five unions:
  ```graphql
  type ManagedChatRoomError implements Error { message: String! }
  ```
- Membership changes only through league or group membership sync.
- UI gating goes through `ChatRoom.viewerCan` (I2).
- `GroupChatRoom.managedBy` is **deferred** until the chat header links back. When added it is `managedBy: Owner` (the I5 interface), read-gated, selected with `ownerRefFragment`.

**Backend plan.**
- Add `requireNotAggregate(chatRoom)` next to the DM guards. It checks entity type only, with no league import.
- Map it in `ChatRoomController`.
- Tests: each of the five paths on a league room and on a group room.

**Client (C3).**
- `member-list-panel.tsx:238-259` gates Leave and Add on `room.viewerCan.leave/addMember`, and the remove and role-change/ownership-transfer controls (`:171-200`) on `removeMember`/`updateMemberRole`.
- Map `ManagedChatRoomError` in the chat actions.

**Dissent.** None remaining. graphql-expert's amendment (one shared `Owner` type, now an interface) is honoured for when `managedBy` lands. skeptic's deferral is adopted because `viewerCan` already removes the client's need to type-sniff managed rooms.

---

### N7 — Object references instead of FK ids

**Decision.**
- `League.logo`, `Group.logo` and `Organization.logo: Resource` (nullable) replace output `logoResourceId` (`G:league/league.graphqls:73`, `G:group/group.graphqls:70`, `G:league/organization.graphqls:25`). Inputs keep `logoResourceId`.
- `Invitation/InviteLink.owner: Owner` replaces `ownerId` (I5). `logo: Resource` joins the `Owner` interface in the same PR (B7), since both implementers then have it.
- No `resource(id)` query exists, so the client cannot render ids today.

**Backend plan.** `@BatchMapping` reusing the `User.profilePicture` resource loader; drop the DTO fields; add an SDL snapshot test.

**Client.** The future UI selects `logo { url … }`. **Dissent.** None.

- **Amended in U4 (0105 upload hardening, 2026-11-09):**
  - `logo: Resource` on League, Group and Organization, and on the `Owner` interface, ships in 0105 U4, not B7. B7 shipped `Owner { id name slug }` under ruling R0 (B7, user): "adjust the existing file upload API". `logo` and `Owner.logo` are out of B7; logos become upload contexts resolved by owner.
  - The write path is the upload API, not an id input: `requestUpload` with the `leagueLogo` / `groupLogo` / `organizationLogo` context, then the PUT, then `confirmUpload`, which replaces the current logo. `deleteResource(logo.id)` removes it. `logo` resolves by owner (the owner's one current logo), never by a stored id.
  - `logoResourceId` is removed from the create and update inputs, the three output types, the three `logo_resource_id` columns (`organization`, `league`, `casual_group`), and the entities, DTOs, service requests and converters. This replaces "Inputs keep `logoResourceId`" above and the backend plan's "reuse the `User.profilePicture` loader".
  - The "Client" line above should read `logo { downloadUrl … }`; `Resource` has no `url` field.
  - Why: 0105 review S10. A writable `logoResourceId` is an unvalidated pointer: an admin could aim a PUBLIC league's logo at any resource id, such as another user's DM attachment, and `logo` would publish a download URL for it.
  - Detail: `.claudedoc/0105-upload-hardening/plan-U4.md`.

---

### N8 — Gate `League.members`

**Problem.** `LeagueController.leagueMembers` (`:305-322`) takes no principal and accepts `status: DEPARTED` from anyone. `P:league_membership.yaml` restricts read and list to members and admins, so the policy is dead code, and a public list of who was REMOVED is concrete harm.

**Decision.**
- Enforce the policy as written: list is for `league_member` and `league_admin` (org admins included). Everyone else gets an empty connection from one owner-level check.
- DEPARTED rows and the fields `departureReason`, `departedAt` and `invitedBy` are league-admin only (empty connection or null fields otherwise).
- Opening ACTIVE PUBLIC rosters is a PM decision (Q2). Restricting later would break clients; opening later is additive.

**Backend plan.**
- Add `@ContextValue(required = false) PlaygroundPrincipal principal` (null for anonymous; set by `AuthenticationGraphQlInterceptor`); one owner-level `league_membership:list` check through `LeaguePermissionContext.isAllowedMany`; on deny, an empty Window with no post-filtering.
- Add a `list_departed` action (derivedRoles [`league_admin`] only) to `P:league_membership.yaml` and `LIST_DEPARTED` to `PlaygroundResourceAction`. A DEPARTED request checks `league_membership:list_departed` at owner level; a deny returns an empty connection.
- `departureReason`, `departedAt` and `invitedBy` resolve through one batched `league_membership:list_departed` check per league; the batch resolver never computes an admin set in Java.
- Index: the ACTIVE listing uses the existing `league_membership_active_uidx`; add `league_membership_league_departed_idx ON league_membership(league_id, id) WHERE departed_at IS NOT NULL` in V1 for the admin DEPARTED view.
- Tests (AbstractIntegrationTest): anonymous on a PUBLIC league, member, org admin, non-admin requesting DEPARTED.

**Client.** The future members page requests DEPARTED only when `viewerCan.manageMembers` is true. **Dissent.** None.

---

### N9 — Recipient-bound invitation tokens

**Problem.**
- `acceptInvitation` checks only `request.token().equals(invitation.getToken())` (`InvitationServiceImpl.java:228-230`), and the `P:invitation.yaml:77-94` token rule checks `tokenMatches`, status and expiry.
- Its comment claims a "stored hash" that does not exist.
- The schema promises email matching (`G:invite/invitation.graphqls:290-298`), and `SendInvitationsInput.role` can be ADMIN, so one forwarded email grants admin.

**Decision.**
- Now: token accept requires `inviteeUserId == principal.id` OR a **verified** principal email equal to `invitation.email` (case-insensitive).
  ```graphql
  """This invitation was sent to a different account. Fixed copy; never echoes the invited email or account."""
  type InvitationRecipientMismatchError implements Error & AuthorizationError { message: String! }   # in AcceptInvitationResult
  ```
- Bearer semantics remain only for InviteLink, which is MEMBER-only.
- With email delivery (hard prerequisite, together with decline-by-token): store SHA-256(token) for invitations and links, and look up by hash.

**Backend plan.**
- `invitationResourceForAccept` gains `recipientMatches`, computed only from the persisted invitation plus the verified-email claim, never from request input. It joins the identity-only accept rule (I6).
- Carry email verification as a bare GrantedAuthority `EMAIL_VERIFIED` (no `ROLE_` prefix, so a Keycloak realm role, which the converter maps to `ROLE_*`, cannot collide), added by `PlaygroundPrincipalJwtAuthenticationConverter` only when the JWT `email_verified` claim is true AND the JWT `email` claim equalsIgnoreCase the persisted `playground_user.email`. `principal.email()` comes from the DB and is set only at provisioning (`PlaygroundUserServiceImpl:177`), while `email_verified` attests the current JWT email; without the equality check a user provisioned with an unverified victim address could later verify a different address and match the victim's invitations. Authorities survive `withEmptyAttributes()` and per-event clears; `PlaygroundPrincipal.attributes` is a per-request memo the code deliberately wipes (`AuthenticationGraphQlInterceptor.java:62`, `SubscriptionEventPrincipalInstrumentation.java:33`), so it must not carry identity. Adding an authority needs no record component or fixture churn. The WebSocket connection_init path uses the same converter.
- Exclude non-`ROLE_` authorities from the Cerbos role mapping in `SecurityUtil.convertPlaygroundUserToPermissionPrincipal` (`:338`), which today turns every authority into a Cerbos role.
- `recipientMatches` = authority present AND `principal.email().equalsIgnoreCase(invitation.email)`; false when either is absent (fail closed).
- Log `InvitationRecipientMismatch` at WARN with invitation id and principal id (no email) (C2).
- Correct the `invitation.yaml:77-80` comment until hashing ships.
- Tests (AbstractIntegrationTest): another signed-in user holding the token gets the mismatch error; a matching verified email succeeds; an unverified email fails; a WebSocket-executed `acceptInvitation` with a verified matching email succeeds; a user whose stored email differs from the verified JWT email is denied.

**Client.** The future invite page shows "This invitation was sent to a different account." **Dissent.** None.

---

### N10 — Client GameStatus (client-only)

**Problem.** `W:src/lib/constants.ts:17-22` has four values; the backend has six.

**Decision and client plan (C0).**
- Add CANCELLED and FORFEITED to `GameStatus`.
- Update every `Record<GameStatus, …>` map (`constants.ts:248,258`, `game-status-badge.tsx:6`, `discover-feed.tsx:35`).
- Change `GameStatusBadgeVariant` (`constants.ts:238-243`, an untyped `as const`) to `satisfies Record<GameStatus, …>` so tsc catches gaps.
- `game-list-filters.tsx:134-143` iterates `Object.values(GameStatus)`: add `messages/en.json` labels.
- `game-stats.tsx:143`: hide stats for CANCELLED as well as SCHEDULED.
- Add a Vitest test that every map (including `GameStatusBadgeVariant`) covers every value, and MSW fixtures with a cancelled game.

It must land before N3 deploys. **Dissent.** None.

---

## 3a. Project-skill alignment

The 2026-10-21 review loaded the repos' own skills (Status line), checked every SDL block and code claim against them, and voted on amendments (pass = at least 3 of 5). Skill paths are relative to `.claude/skills/` in the backend repo (client skills are under `W:.claude/skills/` or the user skill set). Where two passed amendments conflicted, the choice and reason are noted in the table.

### Applied amendments

| ID | Section | Change | Skill cited |
| --- | --- | --- | --- |
| gql-1, skeptic-5 | C9, I6 step 2 | Name-based `ClassNameTypeResolver` default for result unions/errors/Owner; all 13 explicit `GraphQLConfig` resolvers kept (GameMedia cannot be name-resolved); implementer-coverage test | graphql-best-practice/SKILL.md:110; references/resolvers.md:104-122 |
| gql-2 | I11 | SDL for `GameResultDisputedNotification`/`GameResultVoidedNotification`; `Notification` switch cases; subscriber test | references/schema-design.md:209,238 |
| gql-3 | I2 | Valid `ChatRoomViewerCan` SDL repeated on every implementer; adds `updateMemberRole`; `@BatchMapping` on the interface | references/schema-design.md:81-100 |
| gql-4, fe-9 | N1, N3, I11 | Live game events: confirm/void/unfinalize publish via core lifecycle methods; `GameCancelledEvent` (with `occurredAt`) joins `GameSubscriptionEvent` and `GameEvent`; single `publishAfterCommit`; client handles it in C3 | websocket-best-practice/references/patterns.md:61-63,128-146 |
| gql-5 | C3, I2 step 6 | Rule: no cached stable-key DataLoader reachable from subscriptions; identity-equality `*ViewerCanGraphQLDto`; league-flag push test | websocket-best-practice/references/patterns.md:93-126; references/resolvers.md:61-82 |
| gql-6 | I10 | Memo lifetime depends on `withEmptyAttributes()` + per-event clear; removed-member subscription test | websocket-best-practice/references/security.md:150 |
| gql-7, sec-8, skeptic-8, skeptic-9 | C1 | `UNAUTHORIZED` (no `UNAUTHENTICATED`); `@PreAuthorize` on every `@MutationMapping` with a reflection test (mutations only, per gql-18) | references/resolvers.md:162; references/security.md:129 |
| gql-8 | I9 | `User.leagues: LeagueConnection!`, empty when gated, ordered | references/schema-design.md:198 |
| gql-9, sec-3 | C2, I11, N3 | Read-first (`game:read` AND `game_result:read`) on every game-targeted league mutation, void and cancel; `InsufficientLeagueRoleError.leagueId` stays `ID!` (fix at the read step, per 4 of 5 modified votes, not a nullable field) | references/security.md:131 |
| gql-10 | N1 | Rewrite `game-result.graphqls` descriptions to match the PO decision | references/schema-design.md:238 |
| gql-11 | N1 | `ConfirmGameResultResponse.game: Game!` | references/schema-design.md:237 |
| gql-12, fe-3 | C8, I5, N6, N7 | `Owner` is an interface (`id name slug`, `logo` with N7); `ownerRefFragment` selects interface fields plus League routing arm | references/schema-design.md:233; json-to-graphql-query-guidelines/SKILL.md:38,62 |
| gql-13, impl-14 | I5, N8 | Group args written in full; documented order id DESC; keyset `Sort.by("id").descending()`; new invitation and departed-membership indexes | graphql-best-practice/SKILL.md:69; jpa-patterns/SKILL.md:106-107 |
| gql-14 | N3 | Remove league `cancelGame` types and DTOs, not just the field | references/schema-design.md:24 |
| gql-15 | C12 | SDL and Java placement table | references/schema-design.md:6-24 |
| gql-16 | I2, I8, §4 | Each deprecation names its removal PR (deferred list) | graphql-best-practice/SKILL.md:16 (stale) |
| gql-18 | C3, I2 | Anonymous per-resource subscriptions allowed with read-at-subscribe and per-push re-resolution; anonymous push test | websocket-best-practice/references/security.md:114 |
| gql-20 | I4 | `Season.standings` keeps the "bounded, not paginated" sentence | references/schema-design.md:233 |
| gql-21 | C8, I6, §4 | `Result` suffix reserved; allowlist {GameResult, SendGameInvitationItemResult}; rename `CreateScheduledGameRowResult` in B7 (gql's modified form; skeptic's no-rename modification outvoted) | graphql-best-practice/SKILL.md:72-78 |
| gql-22 | C8, I2 | `GameViewerCanGraphQLDto` / `ChatRoomViewerCanGraphQLDto` naming | references/resolvers.md:124-129 |
| impl-1 | N1 | `GameRepository.findWithLockById`; lock order game → game_result → team_instance; re-check after locks; flush before unfinalize; concurrency test | jpa-patterns/SKILL.md:85-87 (code convention `findWithLock*`) |
| impl-2 | I11 steps 5/7, I2 step 7, §4, §5 Q8 | V1 edited in place; no data-fix migration; PRs note the manual dev-DB reset | jpa-patterns:100; postgres-patterns:15,112; springboot-verification:61 |
| impl-3 | N1, I11 | Core `finalizeForConfirmedResult(gameId)` and `unfinalizeForVoidedResult(gameId, actorId)`, no authz, `publishAfterCommit` (no-authz void chosen 4-1 over re-running `game:update`) | springboot-patterns/SKILL.md:12 |
| impl-4 | N1 | `GameFinalizationHook` kept as constructor-injected `List<>`, no default bean (passed 3-2; skeptic-3's event-listener item outvoted 3-2) | springboot-patterns/SKILL.md:133-135,188 |
| impl-6, sec-14, skeptic-4 | C3, I2, I5, I10, N2, N8 | No `checkMany`/`PermissionContext`; existing `PermissionService.hasPermission` list overload; `LeaguePermissionContext.isAllowedMany`; one principal per call | cerbos-patterns/references/plan-resources.md:132; graphql-best-practice/references/security.md:130 |
| impl-7 | I11 step 5 | Typed `game_result_audit` DDL; reason CHECK only for VOID; dead `disputed_*` columns dropped. Id style: **sequence** (V1 has 47 sequences and 0 IDENTITY columns; all 48 entities use `@SequenceGenerator`), chosen over the identity preferred by two votes because the code evidence is unambiguous | jpa-patterns/SKILL.md:12,25-31; postgres-patterns/SKILL.md:37,115-116 |
| impl-8 | I6 steps 4-5 | `InvalidInputException(field, code)` at the throw sites; controllers never catch `IllegalArgumentException` | java-best-practice/SKILL.md:114-116; springboot-verification/SKILL.md:46-47 |
| impl-9 | C11 | Test-layer map; "policy tests" = AbstractIntegrationTest cases; `_test.yaml` optional | springboot-test-driven-development/SKILL.md:12-15,41,132-142 |
| impl-13 | §4 | Backend ready gate (springboot-verification loop) | springboot-verification/SKILL.md:8-63 |
| impl-15 | I3, I4, I10 | Parent-scoped lookups through `@Transactional(readOnly = true)` services; justified `@Query` | springboot-patterns/SKILL.md:12,189; jpa-patterns/SKILL.md:47 |
| impl-16 | I11 step 0 | Same-transaction captain clear via derived query + `saveAll` (`LeagueTeam` has `@Version`; impl's modification chosen over sec's bulk UPDATE) | springboot-patterns/SKILL.md:135; jpa-patterns/SKILL.md:108 |
| impl-17 | I1, I10 | Move `LeagueGameRole` and `GameOutcome` out of `common/shared` into league | java-best-practice/SKILL.md:15 |
| impl-18 | I4 | `standings_game_excluded` WARN log line | springboot-patterns/SKILL.md:179-184 |
| impl-20 | I1, I2, N8 | `@ContextValue(required = false) PlaygroundPrincipal` in field resolvers | springboot-patterns/SKILL.md:41,50 |
| impl-11, impl-12 | C12, I11 | Actor ids are Long/BIGINT; league events in `league/competition/event` | jpa-patterns/SKILL.md:32; springboot-patterns/SKILL.md:15-22 |
| sec-1, skeptic-1 | C2, I6, N1 | Role × state Cerbos terms (the FINALIZED lock) stay in policy; only pure-lifecycle terms move; token-lookup sentence kept | cerbos-patterns/SKILL.md:52-69; references/conditions.md:7-10 |
| sec-2, skeptic-11 | N2 | `game_league_admin` mirrors `game_group_admin`, appended action-led incl. `game:read`; both query-plan adapters; `withGameLeague`; memo key | cerbos-patterns/references/plan-resources.md:102-138; references/policies.md:56-73,113 |
| sec-4 | N2a, N8 | `viewerIsAdmin` = batched `league:update`; new `list_departed` action instead of a Java admin set | graphql-best-practice/references/security.md:133 |
| sec-5, skeptic-10 | I5, I6, I11, N3, N8, §4 policy table | Every new action named in policy and `PlaygroundResourceAction`; derivedRoles-only rules. Decline gets an explicit `decline` action (3 of 5 votes; sec/skeptic preferred reusing ACCEPT) | cerbos-patterns/SKILL.md:97-115; references/policies.md:73 |
| sec-6 | N9 | `EMAIL_VERIFIED` authority (not attributes), granted only when JWT email equals the stored email; non-`ROLE_` authorities excluded from Cerbos roles | graphql-best-practice/references/security.md:12,20-25 |
| sec-7 | C2, I8, N9 | WARN on mutation-path denials only; iCal at INFO | graphql-best-practice/references/security.md:132 |
| sec-9 | I8 | HMAC key via `@ConfigurationProperties` + env, fail fast (sec's modification: the repo has no `${...}` placeholders) | springboot-security/SKILL.md:99-103,113 |
| sec-10 | C1, C2, I11, N3 | Shape-only validation may precede load; bounds `@Size(max = 1000)` (existing `ReportGameIssueInputGraphQLDto.note` precedent) and top-level BAD_REQUEST, chosen over gql's 500 + `InvalidInputError` because it reuses an existing bound and handler and the client mirrors it in Zod | springboot-security/SKILL.md:63-75,110 |
| sec-12 | C8, N9 | `InvitationRecipientMismatchError implements Error & AuthorizationError` | graphql-best-practice/references/security.md:118-125,131 |
| skeptic-2 | I2 step 3 | Six league `@BatchMapping`s + principal-attribute memo instead of a custom DataLoader | graphql-best-practice/references/resolvers.md:61-78,167 |
| skeptic-3 (item 1 only) | N1 | Core confirm-finalize method (merged with impl-3 naming) | springboot-patterns/SKILL.md:135 |
| skeptic-12 | I2 step 2 | Capability computation and state predicates in core `GameCapabilityService`; converter to DTO | graphql-best-practice/references/resolvers.md:169-171 |
| skeptic-13 | C4, I1, I3, I5, I8, I10, §4 | `LeagueService.readableLeagueIds` replaces the proposed `LeagueReadGate`; `findReadableByIds` rebuilt on it | graphql-best-practice/references/security.md:53-66,130 |
| skeptic-15 | C3, I2 | Every `viewerCan` flag documented with its Cerbos action and state guard | graphql-best-practice/references/schema-design.md:238 |
| fe-1 | I6 client | `authorizationErrorFragment`/`invalidInputErrorFragment`, spread rule, `MutationError` fields (full form; skeptic's deferral of the authorization discriminator outvoted 4-1) | json-to-graphql-query-guidelines/SKILL.md:37-40,66,82 |
| fe-4 | C6 | Client `T \| null` mapping for every new nullable output | `W:CLAUDE.md:195-197`; coding-standards/SKILL.md:138-157 |
| fe-5 | I7 | `UpdateGameSeriesInput.recurrence` replaces the whole rule; null rejected | `W:CLAUDE.md:199-205` |
| fe-6 | I2, N1 | `unfinalizeResults` flag; `game-detail-actions.tsx` drops the role early return; Unfinalize dialog copy | coding-standards/SKILL.md:43-48 |
| fe-7 | I2 client | One `gameViewerCanFragment` in both the detail query and `gameEvents` | json-to-graphql-query-guidelines/SKILL.md:66; vercel-react-best-practices rules/server-serialization.md:10 |
| fe-8 | I2 client, N6 | Chat `viewerCan` only in `loadChatRoom`; drop `canMessage` before B6b; gate role-change controls | json-to-graphql-query-guidelines/SKILL.md:66-82 |
| fe-10 | C3 | Client caching rule: per-request `React.cache`, never cross-request, for viewer-dependent data | vercel-react-best-practices rules/server-cache-react.md, server-cache-lru.md |
| fe-11 | I5, I11 client | `authQuery` when signed in for the invite preview, `cache()`-wrapped; server actions validate in-action | `W:CLAUDE.md:172`; vercel-react-best-practices rules/server-auth-actions.md |
| fe-12 | §4 | C4 checklist for the 0097 plan | json-to-graphql-query-guidelines/SKILL.md:82 |

- **Amended in U4 (0105 upload hardening, 2026-11-09):** in the gql-12 row above, `logo` joins `Owner` in 0105 U4, not with N7 in B7 (N7 amendment).

### Recommended skill updates (not applied here; skill files were not edited)

Backend `graphql-best-practice`:
- `SKILL.md:16` (stale: "Nothing consumes this API yet") → "**Coordinated breaking changes**: the only consumer is `playground-web-client`. Aim for the most correct design, and pair every breaking change with a client PR (the client commits a regenerated `schema.graphqls` only after the backend deploys). Use `@deprecated(reason: \"Use <replacement>\")` only to bridge a field the deployed client still selects; name the removal PR and remove the field once the client PR that stops selecting it is deployed. Never deprecate a field the client does not select; delete it." (gql-16, sec-15, skeptic-16). Add the same rule as a "Deprecation" subsection in `references/schema-design.md`.
- `SKILL.md:34-35` → "User, CurrentUser | `playground_user.id` (BIGINT) | `ID!` (backed by `Long`)"; the JWT `sub` lives only in `playground_user.keycloak_sub` (gql-17b).
- `SKILL.md:72-78` Naming: add "The `Result` suffix is reserved for mutation result unions; new object and input types never end in `Result`." (gql-21).
- `SKILL.md` Core Principles: add "Result unions with typed errors (see schema-design Errors)" and "Capabilities via `viewerCan: <Type>ViewerCan!`" (gql-17).
- `SKILL.md:110` → "Type resolution has two tiers. (1) Default: one `ClassNameTypeResolver` set via `GraphQlSourceBuilderCustomizer.defaultTypeResolver` maps a DTO's simple class name minus `GraphQLDto` to the schema type; it covers every `*Result` union, the `Error`/`AuthorizationError` interfaces and `Owner`, so a new union needs no registration. (2) Explicit: polymorphic domain interfaces (ChatRoom, ChatMessage, GameEvent, Notification, GameMedia, ParticipantMetadata, ...) keep a switch in `GraphQLConfig.runtimeWiringConfigurer()`; a new implementer needs a new `case`. GameMedia must stay explicit (one DTO → four types). `SchemaConventionsTest` fails if any union or interface cannot resolve." (gql-1, skeptic-6). Mirror it above the example at `references/resolvers.md:104`, with the name-based default as the first pattern.
- `references/schema-design.md:10-24` → the real layout: root files plus `league-common.graphqls` and `user-ical.graphqls`; `league/` (league, season, league-team, league-player, organization, schedule, game-result, game-context, game-defaults, game-issue, notification), `group/` (group, game-series, rsvp, game-context), `invite/` (invitation). Line 24 → "Organize by domain; a large module uses a subdirectory with one file per aggregate. Cross-module types shared by league and group live in `league-common.graphqls`; a module that adds fields to a core type uses `extend type` in its own `<module>/game-context.graphqls`. `SchemaConventionsTest` keys rules off these paths." (gql-15, skeptic-16).
- `references/schema-design.md:49-55` → `interface Edge { cursor: String!  node: Node! }`, `interface Connection { edges: [Edge!]!  pageInfo: PageInfo! }` (matches `G:schema.graphqls:28-36`) (gql-17).
- `references/schema-design.md` after line 42: "Child aggregates are looked up through their parent (`League.season(id)`, `Group.series(id)`), returning null for not-found or another parent's id. No top-level by-id lookups for children." (gql-17).
- `references/schema-design.md:110-128` "Standard Mutations" → "Wrap arguments in one input and return a `*Result` union: `createGame(input: CreateGameInput!): CreateGameResult!` with `union CreateGameResult = CreateGameResponse | GameNotFoundError | ...`." plus a new "Errors" section copying C1, C2 (service order: load → read → action → lifecycle → validate → write), C8's naming rule and the `AuthorizationError` interface; controllers return `Object` and map domain exceptions to error DTOs. Update `references/resolvers.md:146-160` to the `Object`-returning try/catch form (gql-17, skeptic-7).
- `references/resolvers.md` annotation table and best practice 5: "Root `@QueryMapping`/`@MutationMapping` use `@AuthenticationPrincipal`. Field resolvers (`@SchemaMapping`/`@BatchMapping`), including those reachable from subscription payloads, use `@ContextValue(required = false) PlaygroundPrincipal` and treat null as anonymous." Best practice 2: "... except argument-bearing lookups (`League.season(id)`; `@BatchMapping` cannot bind `@Argument`) and single-entity fields (`Season.standings`), which use `@SchemaMapping`." (skeptic-17, impl-20).
- `references/security.md:123` → "`AccessDeniedException` → top-level `FORBIDDEN` (legacy core mutations only). `InsufficientAuthenticationException`/`AuthenticationException` from `@PreAuthorize` → top-level `UNAUTHORIZED`. League, group, invite, organization and new core mutations return a typed `AuthorizationError` union member instead." (gql-7, skeptic-9, sec-13).
- `references/security.md:57-63` → replace the authz-first example with the C2 order (`requireReadable` → `assertAllowed` → lifecycle → validate → write), linking 0104 C1/C2 (sec-13).
- `references/security.md:129` → "Mutations always carry `@PreAuthorize(\"isAuthenticated()\")`. Per-user subscriptions (`chatEvents`, `notificationEvents`) require it; per-resource subscriptions that mirror a public read (`gameEvents`) may be anonymous, run the full read check at subscribe time, and re-resolve viewer-dependent fields per push with the subscriber's principal (`GameEvent.game` re-runs the read gate, so a game that becomes unreadable resolves to null)." (gql-18).

Backend `websocket-best-practice`:
- `SKILL.md:16` → "Events are published via `Sinks.Many<T>`, keyed per user (chat, notifications) or per resource (`gameEvents`, keyed by gameId), with `publishAfterCommit` (ApplicationEvent published in-transaction; sink push after commit)." (gql-19).
- `references/patterns.md:78-89` → use `gameEventPublisher.publishAfterCommit(event)` and state its contract (`GameEventPublisherImpl.java:39-47`): the ApplicationEvent is delivered synchronously inside the caller's transaction (plain `@EventListener` runs in it; `@ApplicationModuleListener` runs after commit), and the sink push happens only after commit. Never publish the same record twice (gql-17a).
- `references/patterns.md` under "Subscription Controller with @BatchMapping": add the C3 DataLoader rule (stable-key DataLoaders reachable from a subscription disable caching; identity-equality DTOs are safe) (gql-5).
- `references/security.md:112-125` ("Always require authentication on subscriptions") → the gql-18 text above.
- `references/security.md:150` → "The token is validated at connection_init. `WebSocketExpiryScheduler` closes the session with 4403 at JWT expiry, so the client reconnects with a fresh token. `AuthenticationGraphQlInterceptor` gives each operation a copy of the principal with empty attributes, and `SubscriptionEventPrincipalInstrumentation` clears memoised attributes before every pushed event, so role changes take effect on the next push. Never memoise authorization anywhere except `principal.attributes()`." (gql-19, gql-6).

Backend `springboot-patterns`:
- `:14-22` module tree: add `league/` (submodules competition, casual, shared, ical, security, listener, job; events in `<submodule>/event`) and `resource/`; add "Cross-module access goes only through `@NamedInterface` packages listed in the consumer's `package-info.java` `allowedDependencies`; `ModularityTests` enforces it." (impl-12, skeptic-19). Mirror in `java-best-practice/SKILL.md:128-144`.
- `:140-176` example: `Long userId` (impl-11). `:191` → "Custom scalars: `DateTime`, `JSON`, `Long`, `Date`." (skeptic-19).
- After `:177`, new subsection: "Synchronous SPI for cross-module data lookups or same-transaction work the upstream module cannot do itself (`core.service.GameGroupAccessLookup`, `GameLeagueAccessLookup`, `GameFinalizationHook`): interface in the upstream `service` named interface, implemented downstream, constructor-injected (`List<T>` when zero implementations are valid). A plain `@EventListener` on an event published via `publishEvent`/`publishAfterCommit` also runs in the publisher's transaction; `@ApplicationModuleListener` is after-commit and async, so never use it when work must commit or roll back with the caller. Prefer no default bean; `LeagueFacadeDefaultConfiguration`'s `@ConditionalOnMissingBean` no-ops are a transitional exception." (impl-5).
- After `:89`: the `@ContextValue(required = false)` rule (impl-20).
- Backend `CLAUDE.md:83` ("Currently nothing is consuming this API") is stale; replace with the coordinated-breaking-change rule (impl-12).

Backend `jpa-patterns` / `postgres-patterns`:
- `jpa-patterns:30` ("Use `GenerationType.IDENTITY`") → "Use a per-table sequence (`CREATE SEQUENCE <t>_seq ... INCREMENT BY 50`, `@SequenceGenerator(allocationSize = 50)`), as every V1 table and entity does." (found while applying impl-7).
- `jpa-patterns:32` → "All IDs, including users, are Long/BIGINT (`playground_user.id`); the Keycloak `sub` lives only in `playground_user.keycloak_sub`." `jpa-patterns:12` → "provides `created_date`/`last_modified_date` (AbstractTimestampEntity) and `created_by`/`last_modified_by` (BIGINT)". `postgres-patterns:35` → "User IDs | bigint FK to playground_user(id)". `postgres-patterns:113` → "V1 is replayed on a fresh DB, so plain `CREATE INDEX` is the convention; use `IF NOT EXISTS` only if versioned migrations are introduced." (impl-11).
- `jpa-patterns` Transactions: add "Concurrency: use `findWithLock*` repository methods with `@Lock(PESSIMISTIC_WRITE)`; take locks at the start of the transaction in a documented order (game → child rows); re-check state after acquiring the lock." (impl-1).
- `jpa-patterns:100`, `postgres-patterns:15,112`, `springboot-verification:61`: unchanged unless open question 8 moves the project to V2+ (impl-2).

Backend `springboot-test-driven-development` (impl-10): unit tests use `MockitoAnnotations.openMocks(this)` with manual constructor injection and `@Nested` (never `@ExtendWith(MockitoExtension.class)`/`@InjectMocks`); `@GraphQlTest` classes extend `common/graphql/AbstractGraphQlTest` and use `@MockitoBean` (`@MockBean` was removed in Spring Boot 4; the repo has 0 uses and 42 of `@MockitoBean`); repository tests extend `common/repository/AbstractDataJpaTest`; integration tests extend `integration/AbstractIntegrationTest` (PostGIS and Cerbos Testcontainers, `authenticatedTester`, `getCurrentUserId`); replace the `@ApplicationModuleTest` example with `ModularityTests.verifyModularity`.

Backend `springboot-security` (sec-13): replace `SKILL.md:44-58` with the real entry points (`PermissionService.hasPermission`, `LeaguePermissionContext.assertAllowed`, `GamePermissionPrincipals.build` for derived game roles; the plain `SecurityUtil` principal never matches group/league derived roles); `SKILL.md:38` → "`PlaygroundPrincipal.id` is the internal `Long` user id; Cerbos receives it stringified."

Backend `cerbos-patterns`:
- `SKILL.md:77-80` "Write vs Read Authorization": add rows "Child list whose visibility is uniform per parent (invitations, invite links, memberships of one league) | one owner-level `CheckResources` (`<kind>:list`) before paging; deny → empty connection" and "Field-level read gating of known ids in a batch (`Game.league`, `Owner`, `viewerCan`) | one batched `CheckResources` per batch, memoised in the principal's per-request attributes"; plus "Where the policy relies on derived roles that `JpaQueryPlanAdapter` cannot translate, mirror the read rule in a JPA Specification/SQL with a parity test against the policy. PlanResources stays mandatory when row visibility differs within one list (the game feed). Never post-filter a keyset page." Mirror in `references/plan-resources.md:128-132` (sec-11, skeptic-18).
- `SKILL.md:97-115` repository layout → flat `cerbos/policies/<resource>.yaml` and `derived_roles_<module>.yaml`; `_schemas/` and subdirectories optional; policy behaviour is tested in Cerbos-backed integration tests under `src/test/java/.../integration/` (required); `<resource>_test.yaml` beside the policies is an optional supplement that CI's `cerbos compile /policies` runs (sec-15, skeptic-18).

Client skills:
- `json-to-graphql-query-guidelines/SKILL.md:16-23` → real operations (`query({ game: { __args: { id }, id: true, gameStatus: true } })`, `authQuery({ me: { id: true } })`, `authMutate({ updateGame: { __args: { input }, __typename: true, __on: [{ __typeName: "UpdateGameResponse", game: { id: true } }, errorFragment] } })`); there is no root `players`/`viewer`/`createPlayer`, and `updateGame` returns a union. Add a "Mutation result unions" section (select `__typename` plus `__on: [<Response>, errorFragment]`, then `extractMutationResult`; spread `authorizationErrorFragment`/`invalidInputErrorFragment` only when the SDL union lists a matching member) and: "Select `viewerCan` at the interface level when the interface declares it, and use one shared fragment object wherever a reducer merges it." (fe-2).
- `coding-standards/SKILL.md` above line 242: "**Project override (playground-web-client):** the API is GraphQL only. Server data is typed `field: T | null` (never optional) per CLAUDE.md, and mutation results use `*Result` unions with `extractMutationResult`, not `ApiResponse<T>`. The REST and `ApiResponse` examples below do not apply." (fe-13).

### Rejected or superseded

- **impl-19** (0-5): register one gameId-keyed `BatchLoaderRegistry` DataLoader for league flags. Superseded by skeptic-2: it would cache across `gameEvents` pushes and serve stale league flags, and `@BatchMapping` plus a principal-attribute memo already costs one Cerbos call.
- **skeptic-14** (1-4): clear stale captains in an after-commit `@ApplicationModuleListener`. Superseded by impl-16: a same-module, same-transaction call leaves no stale-captain window.
- Partial rejections inside passed amendments: skeptic-3 item 2 (replace the hook with an event listener, outvoted 3-2) and item 3 (void re-runs authorized `unfinalizeGameResults`, outvoted 4-1); the nullable `InsufficientLeagueRoleError.leagueId` in gql-9's original text; the new `checkMany` method in impl-6/sec-14 (an identical overload exists); mandatory Cerbos `_test.yaml` suites in sec-5 (made optional); the 500-character bound and union-mapped validation in sec-10 (see table).

---

## 4. PR sequencing

Each backend PR is paired with the client PR that consumes it. The client commits a regenerated `schema.graphqls` only after the backend PR is deployed (C10).

**Prerequisite (P0).** B1 builds on the unmerged backend branch `0102-leagues/league-read-cerbos` (commits `d33c54c6` league read gating and `6ffbf84f` notification-link gating), which must merge to `main` first. In addition, I2, I10, N2 and N9 rely on per-event principal refresh over WebSocket: `SubscriptionEventPrincipalInstrumentation` (new file) and the related changes to `PlaygroundPrincipal`, `AuthenticationGraphQlInterceptor` and `LeagueNotificationIntegrationTest`. As of 2026-10-21 these were **uncommitted work from a separate effort** in the backend working tree, not merged code. That work must merge before B1. If it is abandoned, the memo-lifetime rules in I2/I10 must be redesigned before B2.

| PR | Repo | Contents | Depends on |
| --- | --- | --- | --- |
| **C0** | client | Drop `errorFragment` from `updateUserPreferences` (I6); N10. Keep the local `schema.graphqls` out of the commit. | — |
| **B1** | backend | Hotfix: I1 (with the minimal form of `LeagueService.readableLeagueIds` and the membership-filtered captain derivation); N2a (batched `league:update`) | — |
| **C1** | client | Regenerate and commit `schema.graphqls`; no code changes | B1 deployed |
| **B2** | backend | Security/read-path: I11 step 0 (stale captain); N5; N8; I10 read gate on result/outcome (full memoised `LeagueService.readableLeagueIds`, `findReadableByIds` reimplemented on it); N9 binding (`EMAIL_VERIFIED` authority) plus the identity-only accept rule; N6 guards; N4; I3 membership back-refs nullable | B1 |
| **B3** | backend | I6: errors convention, `AuthorizationError`, `InvalidInputError`/`InvalidInputException`, C9 default type resolver (explicit resolvers kept), `SchemaConventionsTest` (incl. `Result`-suffix allowlist and `@PreAuthorize` reflection test), preferences/user/rotate unions, CreateInviteLink members, Rule 0 reorders plus remaining `invitation.yaml` changes (`decline` action) | B2 (shares the invitation policy) |
| **C2** | client | `authorizationErrorFragment`/`invalidInputErrorFragment`; extend `MutationError`; re-add `errorFragment` + `invalidInputErrorFragment` to preferences; map `InvalidInputError.field` | B3 deployed |
| **B4** | backend | Result integrity: N1 (`CONFIRM_RESULT` FSM edge, `GameRepository.findWithLockById` on every lifecycle transition, core `finalizeForConfirmedResult`/`unfinalizeForVoidedResult`, `GameFinalizationHook` list clears confirmation on unfinalize, `ConfirmGameResultResponse.game`, SDL description rewrite); I11 (read-first dispute guards, void with unfinalize, `game_result_audit` in V1, events, notification types; no data fix); I10 rename and derived `winnerTeamInstance`; I4 | B3; N2b (B5) must ship before or with B4 so league admins can correct FINALIZED league games |
| **B5** | backend | N2b (`game_league_admin` via `GameLeagueAccessLookup`, including `game:read` and both query-plan adapter mappings); N3 core `cancelGame` (league types removed, `GameCancelledEvent` as a `GameEvent`, league `allowedDependencies` += `core :: service.dto.event`) | C0 deployed; B3 |
| **B6** | backend | I2 phase 1: `Game.viewerCan` (core `GameCapabilityService` plus six league `@BatchMapping`s; no custom DataLoader), `ChatRoom.viewerCan` (sendMessage = member; includes `updateMemberRole`), deprecate `canMessage`, delete `viewerCanReportResult/ConfirmResult` | B4, B5 |
| **C3** | client | Migrate all role-composition sites to `viewerCan` (I2 list, incl. `unfinalizeResults`); one shared `gameViewerCanFragment` in the detail query and `gameEvents`; chat panels (`viewerCan` only in `loadChatRoom`, drop `canMessage`); map `ManagedChatRoomError`; handle `GameCancelledEvent`; MSW fixtures; bare three-browser Playwright run | B6 deployed |
| **B6a** | backend | Archive → chat read-only (league-module listeners, `markReadOnly`, `read_only_at` in V1, send rejection, `sendMessage` AND-term) | B6 |
| **B6b** | backend | Remove `DirectMessageChatRoom.canMessage` | C3 deployed |
| **B7** | backend | League/group surface (no consumers; parallel with B5/B6 after B3): I3 lookups; N7; I5 (listings with `list` policy actions and the new invitation index, kind, `Owner` interface incl. `logo`, email rejection); I7; rename `CreateScheduledGameRowResult` → `CreateScheduledGameRowOutcome` | B3 |
| **B8** | backend | I8 `CalendarFeed`, api-base-url, HMAC scoped tokens (`@ConfigurationProperties` key, fail-fast); delete `CurrentUser.icalToken` (amended from "deprecate") | B7 |
| **C4+** | client | League/group UI. First update `W:.claudedoc/0097-leagues/implementation.md` per the checklist below. **Each screen's PR pairs with a backend PR adding the I2 phase-2 `viewerCan` fields it reads.** The calendar UI ships only after B8. | B2–B8 |

- **Amended in U4 (0105 upload hardening, 2026-11-09):** B7 shipped without N7 and without `Owner.logo` (ruling R0). Both ship in 0105 U4, after B7, which also removes `logoResourceId` (N7 amendment). The C4+ logo UI depends on U4.

Policy changes (every rule uses `derivedRoles:` alone or `roles:` alone, never both; each new action gets allow and deny cases in AbstractIntegrationTest, C11):

| Policy | Change | Action enum | PR |
| --- | --- | --- | --- |
| `P:invitation.yaml` | `list` → derivedRoles [league_admin, group_admin]; accept → two `roles: [user]` identity rules, no status/isExpired terms; new `decline` action with the same rules; revoke without the status term | `DECLINE` | B2 (accept), B3 (rest), B7 (`list`) |
| `P:invite_link.yaml` | `list` → derivedRoles [league_admin, group_admin] | (existing `LIST`) | B7 |
| `P:derived_roles_game.yaml` | new `game_league_admin` (N2b) | — | B5 |
| `P:game.yaml` | `game_league_admin` appended to the PRIVATE `read` and update/start/end rules; new `cancel` → derivedRoles [game_owner, game_editor, game_group_admin, game_league_admin] | `CANCEL` | B5 |
| `P:team_instance.yaml`, `P:individual_participant.yaml` | `game_league_admin` appended wherever `game_group_admin` appears; `game_status != "FINALIZED"` terms unchanged (C2) | — | B5 |
| `P:game_result.yaml` | dispute → derivedRoles [team_captain_for_game, league_admin] (remove league_member); new `void` → derivedRoles [league_admin] | `VOID` | B4 |
| `P:league_membership.yaml` | list enforced as written; new `list_departed` → derivedRoles [league_admin] | `LIST_DEPARTED` | B2 |

Backend ready gate. Every B-PR is marked ready only after the `springboot-verification` loop passes, with the VERIFICATION REPORT pasted into the PR: `./gradlew clean assemble -x test`, `./gradlew spotlessApply` (no diff), `./gradlew test` (including `ModularityTests` and the `AbstractIntegrationTest` suites with Cerbos), the Phase 4 greps (no new `e.getMessage()` on non-domain exceptions; I6 step 4), and the Phase 5 checklist, including "Flyway migrations are correct (V1 file)". Every backend PR that edits `V1__initial_schema.sql` (B2 for N8's index, B4, B6a, B7) says in its description that the dev DB must be dropped and recreated (I11 step 7).

C4 prerequisite checklist for `W:.claudedoc/0097-leagues/implementation.md`:
- (a) `standingRowFragment` (`:660`): drop `draws`; render a dash for null `winPct`.
- (b) Replace `viewerCanReportResult`/`viewerCanConfirmResult` (`:324`, `:1897`, `:2045`, `:2065`) with `viewerCan.reportResult/confirmResult/disputeResult/voidResult`.
- (c) `CONFIRMED_WIN` → `CONFIRMED`, and the winner from `result.winnerTeamInstance` (`:883`, `:897`, `:2047`, `:2069`).
- (d) `resolveInvite` is nullable, `status` is always SENT, branch on `kind` (`:330`, `:1241-1261`).
- (e) Drop the `LeagueChatRoom`/`CasualGroupChatRoom` `__on` entries (`:2237-2241`): the schema exposes only `DirectMessageChatRoom | GroupChatRoom`, so an unknown `__typeName` fails validation. Use nullable `league.chatRoom { id }` instead of `chatRoomId` (`:2243`).
- (f) Read `calendarFeed` instead of building URLs from `icalToken` (`:2296-2304`).
- (g) Gate admin UI on phase-2 `viewerCan` once each screen's PR adds it, with `viewerIsAdmin` only until then (`:734`, `:1462`, `:1868`).
- (h) `logo { ... }` instead of `logoResourceId` outputs; `owner` via `ownerRefFragment`.
- (i) The SP-5 caching rule from C3.

Deferred, gated on future work:
- **Email delivery:** token hashing (N9), decline-by-token `@oneOf` (I5), `CurrentUser.pendingInvitations`.
- **Profile "Leagues" section plus PM privacy decision:** I9 `User.leagues`; PUBLIC roster visibility (N8).
- **Policy divergence:** `viewerCan` on Season, LeagueTeam or GameSeries.
- **When the chat header links back:** `GroupChatRoom.managedBy: Owner`.
- **Casual-winner burden:** core `Game.winner` via SPI.
- **FSM edge:** forfeit un-void.
- **Draw-capable sport:** nullable winner and a `draws` column.
- **Deprecation removals** (each only after the client PR that stops selecting the field is deployed): `DirectMessageChatRoom.canMessage` (B6b, after C3); `League.viewerIsAdmin` (after C4+ migrates to phase-2 `viewerCan`). `CurrentUser.icalToken` was deleted outright in B8, because no client selected it.
- **Concurrency follow-up:** close the participant-score-edit-vs-confirm race (N1 Locking) with `PESSIMISTIC_READ` on game status, if it shows up.

---

## 5. Product-owner decisions (2026-10-24)

All questions below were decided by the product owner after an adversarial review of the recommendations ([recommendations-review.md](recommendations-review.md)). The plans implement them.

1. **Profile leagues (I9): deferred.** No profile UI consumes it yet.
2. **League member lists (N8): members and admins only in v1.** Opening them later is additive; closing them later would break users. Because `LeagueTeam.roster` is public, B2.6a stops it exposing removed players (`removedAt`, REMOVED status) to non-admins.
3. **Stat entry by admins (N2/I2): yes.** League and group admins may enter per-player stats. A B5 task carries `game_group_id` / `game_league_id` into the stat permission path, uses the enriched principal there, and adds `game_group_admin` / `game_league_admin` to the per-sport stat policies (FINALIZED and SELF_REPORT semantics unchanged). `viewerCan.enterStats` is then true for admins.
4. **Score correction (N1): resolved 2026-10-20** — confirming finalizes; managers can still correct; unfinalizing reopens confirmation. **Manager edits to a confirmed (FINALIZED) league game write a `SCORE_EDIT` audit row (actor, before/after scores); no notification.** A B4 task adds it.
5. **Dispute notes (I11): included, ≤1000 characters,** except when the reporter and disputer have blocked each other in either direction — then the notification is sent without the note.
6. **Email invitations (I5): hidden in 0104.** Email delivery is not near-term: the template enum is empty, nothing calls the email publisher, SES is in sandbox, and bounces are unhandled. Email invites (and N9 token hashing) are a separate follow-up.
7. **Calendar feeds (I8): the one-time break is accepted.** Feed tokens carry a version prefix and the HMAC key is a keyring keyed by it (`v1.` → key v1), so future key rotations ship as `v2.` without breaking existing feeds. A bad or rotated token reads as anonymous. The calendar UI ships only after the infra access-log fix (nginx no longer logs query strings or invite tokens) is deployed.
8. **Migrations (I11 step 7): keep editing `V1__initial_schema.sql` in place** — prod is not deployed anywhere. Switch to V2+ migrations before the backend's first production deploy.

Also decided: all 14 mutations without a typed `AuthorizationError` are permanently exempt (I6); `rotateIcalToken` reuses the existing `RateLimitedError` at 5/hour; the feed base URL is `playground.api-base-url` (local `http://localhost:8080`, dev `https://api.dev.sports-playground.fyi`, prod `https://api.sports-playground.fyi`, no default in `application.yaml`).
