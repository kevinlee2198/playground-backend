# Game Invitations & Privacy -- Implementation Plan

This document covers the phased implementation of three-tier game privacy and game invitations. Each phase lists new files first, then modified files, with brief descriptions of what changes. Dependencies between phases are called out at the top of each section.

This is the plan as it was built. The answers have changed since: `sendGameInvitation` and the error types this plan adds for the invitation mutations are gone, every refusal is a `RefusedError`, and `sendGameInvitations` names the people it did not invite in `notInvited`. Section 7.5 of `game-invitations-and-privacy-design.md` has the present contract. `Game.viewerGameRole` is gone too: the app shows a button when `Game.can` or `TeamInstance.can` says so, never by a role as in 7.4.

---

## Phase 1: Privacy Enum Migration

**Dependencies:** None. This is the foundation phase.

**Goal:** Rename the current `PRIVATE` value to `PROTECTED` and introduce a new `PRIVATE` with stronger semantics (fully hidden). Update all code and policy references.

### New Files

_(none)_

### Modified Files

1. **`src/main/java/com/wilton/playground/common/core/GameVisibility.java`**
   - Rename `PRIVATE` to `PROTECTED`, add new `PRIVATE` value. Final enum: `PUBLIC`, `PROTECTED`, `PRIVATE`.

2. **`src/main/resources/db/migration/V1__initial_schema.sql`**
   - Change the `visibility` column default from `'PUBLIC'` to `'PUBLIC'` (no change needed -- default stays PUBLIC).
   - No data migration needed since all DB changes go in V1 and there is no production data.

3. **`src/main/resources/graphql/game.graphqls`**
   - Update the `GameVisibility` enum: rename `PRIVATE` to `PROTECTED`, add `PRIVATE`. Update the doc string to explain all three tiers:
     - `PUBLIC` -- Anyone can view and self-join.
     - `PROTECTED` -- Anyone can view, only organizers/editors or invited users can join.
     - `PRIVATE` -- Only organizers, participants, and invitees can view or join.

4. **`cerbos/policies/individual_participant.yaml`**
   - Change `request.resource.attr.game_visibility == "PUBLIC"` -- no change needed (this rule already checks for PUBLIC, which remains the same). Confirm no references to `"PRIVATE"`.

5. **`cerbos/policies/team_instance.yaml`**
   - Same as above -- confirm the `add_player` rule references `"PUBLIC"`, not `"PRIVATE"`. No change needed.

6. **`docs/authorization.md`**
   - Update the Game Properties table: change `PUBLIC / PRIVATE` to `PUBLIC / PROTECTED / PRIVATE` with updated descriptions.
   - Update Quick Reference Matrix: add `PROTECTED` column behavior.
   - Update all text references to "PRIVATE games" that actually describe the current (now PROTECTED) behavior.

7. **Test files referencing `GameVisibility.PRIVATE`** (all need `PRIVATE` -> `PROTECTED`):
   - `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java`
   - `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java`
   - `src/test/java/com/wilton/playground/core/service/impl/GameParticipantServiceImplTest.java`
   - `src/test/java/com/wilton/playground/core/service/impl/GameServiceImplTest.java`
   - `src/test/java/com/wilton/playground/core/controller/GameControllerGraphQlTest.java`
   - `src/test/java/com/wilton/playground/core/controller/GameMemberControllerGraphQlTest.java`
   - `src/test/java/com/wilton/playground/core/controller/GameParticipantControllerGraphQlTest.java`
   - `src/test/java/com/wilton/playground/core/controller/LivestreamControllerGraphQlTest.java`
   - `src/test/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImplTest.java`
   - `src/test/java/com/wilton/playground/core/service/impl/LivestreamServiceImplTest.java`
   - `src/test/java/com/wilton/playground/core/service/impl/GameMemberServiceImplTest.java`
   - `src/test/java/com/wilton/playground/core/controller/converter/GameToGameGraphQLDtoTest.java`
   - `src/test/java/com/wilton/playground/common/security/ResourceAttributeEnrichersTest.java`
   - `src/test/java/com/wilton/playground/common/file/controller/ResourceControllerGraphQlTest.java`
   - `src/test/java/com/wilton/playground/common/api/geo/controller/LocationControllerGraphQlTest.java`
   - All statistic service tests (`BasketballBoxScoreServiceImplTest`, `FootballOffensiveStatsServiceImplTest`, `FootballDefensiveStatsServiceImplTest`, `FootballSpecialTeamsStatsServiceImplTest`, `BaseballBattingStatsServiceImplTest`, `BaseballPitchingStatsServiceImplTest`, `BaseballFieldingStatsServiceImplTest`)
   - Note: `PickleballStatisticsServiceImplTest` and `TennisStatisticsServiceImplTest` do not exist. Verify via grep that `GameVisibility.PRIVATE` does not appear in the pickleball/tennis statistic source files; no test changes needed for those sport types.

**Approach:** Do a global search for `GameVisibility.PRIVATE` and the string `"PRIVATE"` in Cerbos YAML. Every reference to the old `PRIVATE` that means "invite-only joining but still viewable" must become `PROTECTED`. Then add the new `PRIVATE` enum value.

---

## Phase 2: Authorization Overhaul

**Dependencies:** Phase 1 (needs PROTECTED/PRIVATE enum values).

**Goal:** Fix the GAME_ATTR_MAP stub, make game READ conditional on visibility, add the `game_pending_invitee` and `game_accepted_invitee` derived roles (empty until Phase 4 wires them), move the statistic enricher to `ResourceAttributeEnrichers`, and update the feed query to exclude inaccessible PRIVATE games.

### New Files

_(none)_

### Modified Files

#### 2a. Fix GAME_ATTR_MAP and add auth to `getGames(Set<Long> ids)`

1. **`src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`**
   - **Replace the `GAME_ATTR_MAP` stub.** The current mapping uses `createdBy` as a proxy for `game_owner_id`, which is incorrect after ownership transfer. Replace with a proper JPA join to `game_member` that resolves the actual owner. Add mappings for `game_visibility` (from `root.get("visibility")`), `game_editor_ids` (subquery join to `game_member` for EDITOR role), and `game_participant_ids` (subqueries to participant tables).
   - **Note:** Do NOT add `game_pending_invitee_ids` or `game_accepted_invitee_ids` to `GAME_ATTR_MAP` in this phase -- the `game_invitation` table does not exist yet. Those mappings are added in Phase 4 after the table is created.
   - **Add authorization to `getGames(Set<Long> ids, ...)`** -- currently this overload skips all auth checks. Add a `planResources` + `JpaQueryPlanAdapter` filter like the `getGames(QueryGameRequest, ...)` method. This also requires passing `BlockedUserContext` and using `SecurityUtil.buildPrincipalWithBlockedIds`.
   - **Update `getGame(Long id, ...)`** -- add `game_visibility` to the enricher so Cerbos can evaluate the conditional READ rule. Change from `gameOwnership(...)` to a new enricher that includes visibility + participant IDs + invitee IDs.

#### 2b. Cerbos policy changes

2. **`cerbos/policies/game.yaml`**
   - Make `read` conditional instead of always-allowed. Rules:
     - `PUBLIC` and `PROTECTED` games: allow read for `user` and `anonymous` (same as today).
     - `PRIVATE` games: allow read only for `game_owner`, `game_editor`, `game_participant`, `game_pending_invitee`, `game_accepted_invitee`.
   - Add new actions: `send_invitation`, `cancel_invitation` -- allowed for `game_owner` and `game_editor`.

3. **`cerbos/policies/derived_roles_game.yaml`**
   - Add TWO derived roles for invitees:
     - `game_pending_invitee`: `request.principal.id in request.resource.attr.game_pending_invitee_ids` -- used for PRIVATE game READ access (pending invitees can see the game).
     - `game_accepted_invitee`: `request.principal.id in request.resource.attr.game_accepted_invitee_ids` -- used for PROTECTED/PRIVATE game self-join (only accepted invitees can join).
   - These roles will be populated with real data in Phase 4; for now they are defined but the attributes will not be supplied in most enrichers.

4. **`cerbos/policies/individual_participant.yaml`**
   - Add a create rule for `PROTECTED` games: allow `user` role when `game_visibility == "PROTECTED"` AND the user is a `game_accepted_invitee` (meaning they have an ACCEPTED invitation). This prevents the current behavior where PROTECTED blocks all self-joins -- invitees with ACCEPTED status should be able to join.
   - Note: This rule depends on Phase 4 to actually supply the invitee IDs. For Phase 2 it can be added but will have no practical effect until the enrichers are wired.

5. **`cerbos/policies/team_instance.yaml`**
   - Same as `individual_participant.yaml` -- add `add_player` rule for `PROTECTED` games + `game_accepted_invitee`.

#### 2c. Move statistic enricher

> **Note:** This is a cleanup item bundled with the auth overhaul for convenience. It is not strictly required for privacy/invitation functionality but consolidates enricher logic while we are already modifying `ResourceAttributeEnrichers`.

6. **`src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`**
   - Add a new factory method `statisticContext(String ownerUserId, List<String> editorUserIds, List<String> participantUserIds, boolean resultsFinalized, String statEntryMode, String targetPlayerUserId)` that produces the same attribute map currently built by the `private statisticEnricher(...)` method in `AbstractStatisticService`.

7. **`src/main/java/com/wilton/playground/statistic/service/impl/AbstractStatisticService.java`**
   - Replace the private `statisticEnricher(...)` method with a call to `ResourceAttributeEnrichers.statisticContext(...)`. This consolidates all enricher logic into the shared utility class.

#### 2d. Update GameSpecificationBuilder for PRIVATE visibility

8. **`src/main/java/com/wilton/playground/core/service/impl/GameSpecificationBuilder.java`**
   - No immediate changes needed here in Phase 2. The PRIVATE game filtering will be handled by Cerbos planResources returning a CONDITIONAL result that `JpaQueryPlanAdapter` translates into a JPA specification. The `GAME_ATTR_MAP` fix in `GameServiceImpl` is what enables this. However, if the `myGames` filter (Phase 5) needs JPA-level invitation awareness, the builder will be updated then.

#### 2e. Update friends activity feed

9. **`src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java`**
   - Update the `FEED_QUERY` native SQL to exclude `PRIVATE` games where the viewer is not a participant, organizer, or invitee. Add a `WHERE` clause: `AND (g.visibility != 'PRIVATE' OR EXISTS (... check for membership/invitation ...))`. The exact subquery needs to check:
     - The viewer is a participant (player on a team or individual participant).
     - The viewer is a game member (owner or editor).
     - The viewer has a PENDING or ACCEPTED invitation in `game_invitation`.
   - Note: The `game_invitation` table does not exist yet (Phase 3), so this change can either be deferred to Phase 4 or added with a safe check (`OR EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id AND gi.invitee_id = :userId AND gi.status IN ('PENDING', 'ACCEPTED'))` that will simply return no rows until Phase 3 creates the table). **Recommended: defer the invitation part of this clause to Phase 4 and only add the participant/organizer check now.**

#### 2f. Add PRIVATE game check to `gameEvents` subscription

10. **`src/main/java/com/wilton/playground/core/controller/GameSubscriptionController.java`**
    - In the `gameEvents()` subscription method, before allowing subscription to a PRIVATE game, verify the subscriber is involved (game member, participant, or pending/accepted invitee).
    - Throw `AccessDeniedException` if the subscriber is not authorized.
    - Note: The invitee check portion of this will not be functional until Phase 4 wires the invitation data, but the member/participant check can be enforced immediately.

#### 2g. Update ResourceAttributeEnrichers

11. **`src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`**
    - Add a `gameVisibility(GameVisibility visibility)` enricher method for simple string attribute.
    - Update `gameOwnership(...)` to have an overload that also accepts `GameVisibility` -- or create a new `gameReadContext(...)` method that combines ownership + visibility + participant IDs + invitee IDs for game READ checks.

#### 2h. Update PlaygroundResourceAction

12. **`src/main/java/com/wilton/playground/common/security/service/dto/PlaygroundResourceAction.java`**
    - Add `SEND_INVITATION` and `CANCEL_INVITATION` action values.

#### 2i. Visibility change handling

13. **`src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`**
    - In `updateGame()`: when game visibility changes, existing participants and invitees retain access. No cascading deletes or status changes on invitations.
    - Add a comment in the method documenting this intentional behavior (e.g., changing from PUBLIC to PRIVATE does not remove existing participants or invalidate outstanding invitations).

---

## Phase 3: Game Invitation Domain

**Dependencies:** Phase 1 (needs PROTECTED/PRIVATE visibility). Phase 2 is recommended but not strictly required for the domain layer.

**Goal:** Build the complete game invitation domain -- DB table, entity, repository, service, GraphQL schema, controller, DTOs, and converters. The invitation lifecycle is: PENDING -> ACCEPTED / CANCELLED (declining deletes the row).

### Design Decisions Recap

- **Invitation statuses:** `PENDING`, `ACCEPTED`, `CANCELLED` only. Declining an invitation DELETEs the row entirely (no `DECLINED` status stored).
- **UNIQUE(game_id, invitee_id)** constraint enforced. Row reuse applies in two scenarios:
  1. Re-inviting after **cancellation** (CANCELLED row updated back to PENDING).
  2. Re-inviting after an **accepted user left the game** (the ACCEPTED row is updated back to PENDING).
  - Since declining deletes the row, re-inviting after decline simply creates a new row.
- **Accept does NOT auto-join.** Accepting an invitation changes the status to ACCEPTED. The invitee must then self-join via existing participant flows (the ACCEPTED status grants them permission to join PROTECTED/PRIVATE games via the `game_accepted_invitee` Cerbos role).
- **No invitation expiry.** PENDING invitations persist indefinitely. Game deletion cascade-deletes invitations.

### New Files

#### Database

1. **`src/main/resources/db/migration/V1__initial_schema.sql`** (modified -- add to end)
   - Add sequence: `CREATE SEQUENCE game_invitation_seq START WITH 1 INCREMENT BY 50 CACHE 50;`
   - Add table:
     ```sql
     CREATE TABLE game_invitation (
         id BIGINT PRIMARY KEY DEFAULT nextval('game_invitation_seq'),
         game_id BIGINT NOT NULL,
         inviter_id TEXT NOT NULL,
         invitee_id TEXT NOT NULL,
         status TEXT NOT NULL,
         accepted_date TIMESTAMPTZ,
         created_by TEXT,
         last_modified_by TEXT,
         created_date TIMESTAMPTZ,
         last_modified_date TIMESTAMPTZ,
         CONSTRAINT game_invitation_game_invitee_uq UNIQUE (game_id, invitee_id),
         CONSTRAINT fk_game_invitation_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
         CONSTRAINT fk_game_invitation_inviter FOREIGN KEY (inviter_id) REFERENCES playground_user (id),
         CONSTRAINT fk_game_invitation_invitee FOREIGN KEY (invitee_id) REFERENCES playground_user (id)
     );
     CREATE INDEX game_invitation_invitee_status_idx ON game_invitation (invitee_id, status);
     CREATE INDEX game_invitation_game_status_idx ON game_invitation (game_id, status);
     ```

#### Enum

2. **`src/main/java/com/wilton/playground/common/core/GameInvitationStatus.java`**
   - New enum in `common.core` (shared between modules): `PENDING`, `ACCEPTED`, `CANCELLED`.

#### Entity

3. **`src/main/java/com/wilton/playground/core/domain/GameInvitation.java`**
   - New JPA entity extending `AbstractAuditingEntity<Long>`.
   - Fields: `id` (Long, sequence `game_invitation_seq`), `game` (ManyToOne, lazy), `inviter` (ManyToOne to PlaygroundUser, lazy), `invitee` (ManyToOne to PlaygroundUser, lazy), `status` (GameInvitationStatus, EnumType.STRING), `acceptedDate` (Instant, nullable -- set when invitation is accepted, cleared on re-invite back to PENDING).
   - Table: `game_invitation`, unique constraint on `(game_id, invitee_id)`.
   - Follows `GameMember` entity pattern.

#### Repository

4. **`src/main/java/com/wilton/playground/core/repository/GameInvitationRepository.java`**
   - Extends `JpaRepository<GameInvitation, Long>`.
   - Query methods (Spring Data derived queries):
     - `Optional<GameInvitation> findByGameIdAndInviteeId(Long gameId, String inviteeId)` -- for UNIQUE constraint lookup and re-invite check.
     - `Window<GameInvitation> findByGameIdAndStatus(Long gameId, GameInvitationStatus status, ScrollPosition, Limit, Sort)` -- for listing invitations for a game.
     - `Window<GameInvitation> findByGameId(Long gameId, ScrollPosition, Limit, Sort)` -- for listing all invitations.
     - `Window<GameInvitation> findByInviteeIdAndStatus(String inviteeId, GameInvitationStatus status, ScrollPosition, Limit, Sort)` -- for "my invitations" query.
     - `Window<GameInvitation> findByInviteeId(String inviteeId, ScrollPosition, Limit, Sort)` -- for "my invitations" without status filter.
     - `List<String> findInviteeIdsByGameIdAndStatus(Long gameId, GameInvitationStatus status)` -- for resolving invitee user IDs for Cerbos enricher.
     - `@EntityGraph(attributePaths = "invitee") Window<GameInvitation> findWithInviteeByGameId(...)` -- for batch loading.
     - `Optional<GameInvitation> findByGameIdAndInviteeIdAndStatus(Long gameId, String inviteeId, GameInvitationStatus status)` -- for checking PENDING/ACCEPTED status.
     - `Window<GameInvitation> findByGameIdInAndInviteeId(Set<Long> gameIds, String inviteeId, ScrollPosition, Limit, Sort)` -- for batch mapping `viewerInvitation`.

#### Service

5. **`src/main/java/com/wilton/playground/core/service/GameInvitationService.java`**
   - Interface with methods:
     - `GameInvitation sendInvitation(Long gameId, String inviteeUserId, PlaygroundPrincipal principal)` -- send single invitation.
     - `SendGameInvitationsResult sendInvitations(Long gameId, List<String> inviteeUserIds, PlaygroundPrincipal principal)` -- send bulk invitations (partial success, returns per-invitee results).
     - `GameInvitation acceptInvitation(Long invitationId, PlaygroundPrincipal principal)` -- accept (status -> ACCEPTED).
     - `void declineInvitation(Long invitationId, PlaygroundPrincipal principal)` -- decline (deletes the row).
     - `GameInvitation cancelInvitation(Long invitationId, PlaygroundPrincipal principal)` -- cancel (status -> CANCELLED).
     - `Window<GameInvitation> getGameInvitations(Long gameId, GameInvitationStatus status, Scrollable scrollable, PlaygroundPrincipal principal)` -- list for a game.
     - `Window<GameInvitation> getMyInvitations(GameInvitationStatus status, Scrollable scrollable, PlaygroundPrincipal principal)` -- list for current user.
     - `GameInvitation getViewerInvitation(Long gameId, String userId)` -- for `viewerInvitation` field.
     - `Map<Long, GameInvitation> getViewerInvitationsByGameIds(Set<Long> gameIds, String userId)` -- for batch mapping.

6. **`src/main/java/com/wilton/playground/core/service/impl/GameInvitationServiceImpl.java`**
   - Implements `GameInvitationService`.
   - **sendInvitation:**
     - Resolve game ownership via `GameOwnershipResolver`.
     - Cerbos check: `canUserPerformActionStrict(permissionService, principal, "game", game, SEND_INVITATION, enricher)`.
     - **Edge case -- game status:** Reject with error if game status is COMPLETE (cannot invite to finished games).
     - **Edge case -- self-invitation:** Silently skip if invitee is the calling user (manager already has access).
     - Check invitee is not blocked (query `UserBlockRepository` for a block record between principal and invitee). Return existing `UserBlockedError` if blocked.
     - **Edge case -- existing managers:** Silently skip (manager already has full access, invitation is redundant).
     - **Edge case -- existing participants:** Return `AlreadyParticipantError`. Invitations are user-level (not player-level), so check if invitee's user ID is in the set of participant user IDs via `GameParticipantUserIdResolver`.
     - Check no existing PENDING invitation (via `findByGameIdAndInviteeId` -- if found and PENDING, throw `AlreadyInvitedError`).
     - If existing CANCELLED or ACCEPTED (user left game) invitation found: update status to PENDING, update inviter, clear `acceptedDate`. Otherwise create new.
     - Publish a Spring event for notification (or directly call `NotificationService`).
   - **sendInvitations (bulk):**
     - Process each invitee individually, collecting per-invitee results (success or error).
     - Return `SendGameInvitationsResponse` containing a list of `SendGameInvitationItemResult` (see C2 in GraphQL schema).
     - Partial failures do not roll back successful invitations.
   - **acceptInvitation:**
     - Load invitation by ID, verify invitee matches principal.
     - Verify status is PENDING.
     - Set status to ACCEPTED.
     - Set `acceptedDate` to `Instant.now()`.
     - Save.
     - Note: Does NOT auto-join. The invitee joins via existing participant mutation.
   - **declineInvitation:**
     - Load invitation by ID, verify invitee matches principal.
     - Verify status is PENDING.
     - **Delete the row entirely** (no DECLINED status stored).
   - **cancelInvitation:**
     - Load invitation by ID.
     - Cerbos check: `cancel_invitation` action on game resource (any organizer/editor can cancel).
     - Verify status is PENDING.
     - Set status to CANCELLED.
   - Constructor dependencies: `GameInvitationRepository`, `GameRepository`, `PermissionService`, `GameOwnershipResolver`, `GameParticipantUserIdResolver`, `UserBlockRepository` (for block check), `PlaygroundUserRepository`, `NotificationService`.
   - Follows `GameMemberServiceImpl` pattern.

#### Cerbos Policies

7. **`cerbos/policies/game_invitation.yaml`** (new file)
   - New resource policy for `game_invitation` resource.
   - Actions: `read`, `send`, `cancel`, `accept`, `decline`.
   - Follows pattern of other resource policies in the project (e.g., `game.yaml`).
   - `send` and `cancel`: allowed for `game_owner` and `game_editor`.
   - `accept` and `decline`: allowed when `request.principal.id == request.resource.attr.invitee_id`.
   - `read`: allowed for `game_owner`, `game_editor`, and the invitee themselves.

8. **`cerbos/policies/game.yaml`** (modified)
   - Add `send_invitation` and `cancel_invitation` actions allowed for `game_owner` and `game_editor` (if not already added in Phase 2).

#### GraphQL Schema

9. **`src/main/resources/graphql/game.graphqls`** (modified -- add invitation types)
   - Add to the end of the file:
     ```graphql
     # ============================================================================
     # Game Invitations
     # ============================================================================

     enum GameInvitationStatus {
       PENDING
       ACCEPTED
       CANCELLED
     }

     type GameInvitation implements Node {
       id: ID!
       game: Game!
       """The user who sent the invitation."""
       inviter: User!
       """The user being invited."""
       invitee: User!
       status: GameInvitationStatus!
       """When the invitation was accepted. Null if not yet accepted."""
       acceptedDate: DateTime
       createdDate: DateTime!
     }

     type GameInvitationEdge implements Edge {
       cursor: String!
       node: GameInvitation!
     }

     type GameInvitationConnection implements Connection {
       edges: [GameInvitationEdge!]!
       pageInfo: PageInfo!
     }

     # --- Mutations ---

     input SendGameInvitationInput {
       gameId: ID!
       userId: ID!
     }

     input SendGameInvitationsInput {
       gameId: ID!
       userIds: [ID!]!
     }

     input AcceptGameInvitationInput {
       invitationId: ID!
     }

     input DeclineGameInvitationInput {
       invitationId: ID!
     }

     input CancelGameInvitationInput {
       invitationId: ID!
     }

     type SendGameInvitationResponse {
       invitation: GameInvitation!
     }

     """Per-invitee result for bulk invitation sending."""
     type SendGameInvitationItemResult {
       """The user ID this result corresponds to."""
       userId: ID!
       """The created/updated invitation, if successful."""
       invitation: GameInvitation
       """The error, if this invitee could not be invited."""
       error: Error
     }

     type SendGameInvitationsResponse {
       results: [SendGameInvitationItemResult!]!
     }

     type AcceptGameInvitationResponse {
       invitation: GameInvitation!
     }

     type DeclineGameInvitationResponse {
       """The ID of the deleted invitation."""
       id: ID!
     }

     type CancelGameInvitationResponse {
       invitation: GameInvitation!
     }

     # --- Invitation Errors ---
     # Note: UserBlockedError already exists in errors.graphqls and is reused here.
     # All error types have only `message: String!` to match existing patterns.

     type AlreadyInvitedError implements Error {
       message: String!
     }

     type AlreadyParticipantError implements Error {
       message: String!
     }

     type InvitationNotFoundError implements Error {
       message: String!
     }

     type InvalidInvitationStatusError implements Error {
       message: String!
     }

     type GameCompleteError implements Error {
       message: String!
     }

     # --- Result Unions ---

     union SendGameInvitationResult = SendGameInvitationResponse | GameNotFoundError | UserNotFoundError | AlreadyInvitedError | AlreadyParticipantError | UserBlockedError | GameCompleteError
     union SendGameInvitationsResult = SendGameInvitationsResponse | GameNotFoundError | GameCompleteError
     union AcceptGameInvitationResult = AcceptGameInvitationResponse | InvitationNotFoundError | InvalidInvitationStatusError
     union DeclineGameInvitationResult = DeclineGameInvitationResponse | InvitationNotFoundError | InvalidInvitationStatusError
     union CancelGameInvitationResult = CancelGameInvitationResponse | InvitationNotFoundError | InvalidInvitationStatusError
     ```

10. **`src/main/resources/graphql/game.graphqls`** (modified -- add fields to Game type)
   - Add to the `Game` type:
     ```graphql
     """
     Invitations to this game. Only visible to organizers (owner/editor).
     """
     invitations(
       status: GameInvitationStatus
       first: Int
       after: String
       last: Int
       before: String
     ): GameInvitationConnection!
     """
     The current viewer's invitation to this game, if any.
     Null if the viewer has no invitation (or is unauthenticated).
     Only returns PENDING or ACCEPTED invitations.
     """
     viewerInvitation: GameInvitation
     ```

11. **`src/main/resources/graphql/schema.graphqls`** (modified)
    - Add mutations to the `Mutation` type:
      ```graphql
      sendGameInvitation(input: SendGameInvitationInput!): SendGameInvitationResult!
      sendGameInvitations(input: SendGameInvitationsInput!): SendGameInvitationsResult!
      acceptGameInvitation(input: AcceptGameInvitationInput!): AcceptGameInvitationResult!
      declineGameInvitation(input: DeclineGameInvitationInput!): DeclineGameInvitationResult!
      cancelGameInvitation(input: CancelGameInvitationInput!): CancelGameInvitationResult!
      ```

#### DTOs

12. **`src/main/java/com/wilton/playground/core/controller/dto/GameInvitationGraphQLDto.java`**
    - DTO with fields: `Long id`, `Long gameId`, `String inviterId`, `String inviteeId`, `GameInvitationStatus status`, `Instant acceptedDate` (nullable), `Instant createdDate`.
    - Follows `GameMemberGraphQLDto` pattern.

13. **`src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationInputGraphQLDto.java`**
    - Record: `record SendGameInvitationInputGraphQLDto(Long gameId, String userId)`.

14. **`src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationsInputGraphQLDto.java`**
    - Record: `record SendGameInvitationsInputGraphQLDto(Long gameId, List<String> userIds)`.

15. **`src/main/java/com/wilton/playground/core/controller/dto/AcceptGameInvitationInputGraphQLDto.java`**
    - Record: `record AcceptGameInvitationInputGraphQLDto(Long invitationId)`.

16. **`src/main/java/com/wilton/playground/core/controller/dto/DeclineGameInvitationInputGraphQLDto.java`**
    - Record: `record DeclineGameInvitationInputGraphQLDto(Long invitationId)`.

17. **`src/main/java/com/wilton/playground/core/controller/dto/CancelGameInvitationInputGraphQLDto.java`**
    - Record: `record CancelGameInvitationInputGraphQLDto(Long invitationId)`.

18. **`src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationResponseGraphQLDto.java`**
    - Record with `GameInvitationGraphQLDto invitation`.

19. **`src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationItemResultGraphQLDto.java`**
    - Record: `record SendGameInvitationItemResultGraphQLDto(String userId, GameInvitationGraphQLDto invitation, Object error)`. The `invitation` field is nullable (null on error) and the `error` field is nullable (null on success). This enables per-invitee partial-failure semantics in the bulk mutation.

20. **`src/main/java/com/wilton/playground/core/controller/dto/SendGameInvitationsResponseGraphQLDto.java`**
    - Record with `List<SendGameInvitationItemResultGraphQLDto> results`.

21. **`src/main/java/com/wilton/playground/core/controller/dto/AcceptGameInvitationResponseGraphQLDto.java`**
    - Record with `GameInvitationGraphQLDto invitation`.

22. **`src/main/java/com/wilton/playground/core/controller/dto/DeclineGameInvitationResponseGraphQLDto.java`**
    - Record with `Long id`.

23. **`src/main/java/com/wilton/playground/core/controller/dto/CancelGameInvitationResponseGraphQLDto.java`**
    - Record with `GameInvitationGraphQLDto invitation`.

#### Error DTOs

24. **`src/main/java/com/wilton/playground/common/controller/dto/error/AlreadyInvitedError.java`**
    - Record implementing the GraphQL error pattern. Follows `GameNotFoundError` structure. Only has `message: String` field.

25. **`src/main/java/com/wilton/playground/common/controller/dto/error/AlreadyParticipantError.java`**
    - Same pattern. Only has `message: String` field.

26. **`src/main/java/com/wilton/playground/common/controller/dto/error/InvitationNotFoundError.java`**
    - Same pattern. Only has `message: String` field.

27. **`src/main/java/com/wilton/playground/common/controller/dto/error/InvalidInvitationStatusError.java`**
    - Same pattern. Only has `message: String` field (no `currentStatus` field, matching existing error patterns).

28. **`src/main/java/com/wilton/playground/common/controller/dto/error/GameCompleteError.java`**
    - Same pattern. Only has `message: String` field.

    Note: `UserBlockedError` already exists at `src/main/java/com/wilton/playground/common/controller/dto/error/UserBlockedError.java` and is reused directly.

#### Converters

29. **`src/main/java/com/wilton/playground/core/controller/converter/GameInvitationToGameInvitationGraphQLDto.java`**
    - Spring `Converter<GameInvitation, GameInvitationGraphQLDto>` implementation. Follows existing pattern (e.g., `GameToGameGraphQLDto`). Maps entity fields including `acceptedDate`.

#### Controller

30. **`src/main/java/com/wilton/playground/core/controller/GameInvitationController.java`**
    - Follows `GameMemberController` pattern.
    - **Add `@PreAuthorize("isAuthenticated()")` to the class** -- all invitation mutations require authentication, matching the `GameMemberController` pattern.
    - `@MutationMapping sendGameInvitation(...)` -- calls service, catches exceptions, returns result union.
    - `@MutationMapping sendGameInvitations(...)` -- bulk version, returns `SendGameInvitationsResponse` with per-invitee results.
    - `@MutationMapping acceptGameInvitation(...)` -- calls service.
    - `@MutationMapping declineGameInvitation(...)` -- calls service.
    - `@MutationMapping cancelGameInvitation(...)` -- calls service.
    - `@SchemaMapping(typeName = "Game", field = "invitations")` -- paginated connection resolver. Calls `GameInvitationService.getGameInvitations(...)`.
    - `@BatchMapping(typeName = "Game", field = "viewerInvitation")` -- batch resolver for viewer's invitation. Returns `Map<GameGraphQLDto, GameInvitationGraphQLDto>`. Follows `viewerGameRole` batch mapping pattern. **Important: Must use `HashMap` (not `Collectors.toMap`) because null values are expected for games where the viewer has no invitation.** Reference `GameMemberController.viewerGameRole` for the pattern.
    - `@BatchMapping(typeName = "GameInvitation", field = "inviter")` -- resolves User for inviter.
    - `@BatchMapping(typeName = "GameInvitation", field = "invitee")` -- resolves User for invitee.
    - `@BatchMapping(typeName = "GameInvitation", field = "game")` -- resolves Game for invitation.
    - Uses injected `GameInvitationToGameInvitationGraphQLDto` converter (not private helper methods) for entity-to-DTO mapping.

### Modified Files

31. **`src/main/java/com/wilton/playground/core/domain/Game.java`**
    - Add `@OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true) private Set<GameInvitation> gameInvitations = new HashSet<>()` with getter/setter. This enables cascade delete when a game is deleted.
    - **Note:** This `@OneToMany` exists purely for JPA cascade delete semantics. It should never be eagerly fetched or navigated in application code -- use `GameInvitationRepository` methods instead for all invitation queries.

32. **`src/main/resources/graphql/errors.graphqls`**
    - Invitation error types are defined in `game.graphqls` alongside the invitation types (keeps them co-located). No changes needed here unless the team prefers all errors in one file.

---

## Phase 4: Invitation-Aware Authorization

**Dependencies:** Phase 2 (Cerbos policy changes), Phase 3 (invitation domain exists).

> **Note:** Phase 4 is thin enough that it can be combined with Phase 3 into a single PR if desired, since the authorization wiring is a natural extension of the domain work.

**Goal:** Wire the `game_pending_invitee` and `game_accepted_invitee` derived roles to actual invitation data. Update all enrichers to supply `game_pending_invitee_ids` and `game_accepted_invitee_ids`. Enable PROTECTED/PRIVATE games to grant access to invitees.

### New Files

1. **`src/main/java/com/wilton/playground/core/service/GameInviteeResolver.java`**
   - New service (follows `GameParticipantUserIdResolver` pattern).
   - Method: `Set<String> resolvePendingInviteeUserIds(Long gameId)` -- queries `GameInvitationRepository.findInviteeIdsByGameIdAndStatus(gameId, PENDING)`.
   - Method: `Set<String> resolveAcceptedInviteeUserIds(Long gameId)` -- queries `GameInvitationRepository.findInviteeIdsByGameIdAndStatus(gameId, ACCEPTED)`. Used for join-permission checks (only ACCEPTED invitees can join) and for the `game_accepted_invitee` derived role.

### Modified Files

#### 4a. Enricher updates

2. **`src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`**
   - Add TWO constants: `game_pending_invitee_ids` and `game_accepted_invitee_ids`.
   - Update `participantGameContext(...)` to accept additional `List<String> pendingInviteeUserIds` and `List<String> acceptedInviteeUserIds` parameters.
   - Update `individualParticipantContext(...)` similarly.
   - Update `teamInstanceContext(...)` similarly.
   - Add new `gameReadContext(...)` method that combines ownership + visibility + participant IDs + pending invitee IDs + accepted invitee IDs -- used for game READ checks on PRIVATE games.

3. **`src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`**
   - Inject `GameInviteeResolver`.
   - In `getGame(Long id, ...)`: resolve pending and accepted invitee IDs separately and pass to the enricher so Cerbos can evaluate both derived roles for PRIVATE games.
   - **Add `game_pending_invitee_ids` and `game_accepted_invitee_ids` to `GAME_ATTR_MAP`** for planResources. These mappings were deferred from Phase 2 because the `game_invitation` table did not exist yet -- now that Phase 3 has created the table, these subquery mappings can be added.

4. **`src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`**
   - Inject `GameInviteeResolver`.
   - In methods that build enrichers for individual participant and team instance authorization, resolve pending and accepted invitee IDs and pass to the updated `participantGameContext` / `individualParticipantContext` / `teamInstanceContext` enrichers.

#### 4b. Cerbos policy finalization

5. **`cerbos/policies/derived_roles_game.yaml`**
   - The `game_pending_invitee` and `game_accepted_invitee` roles were added in Phase 2. No changes needed -- they already check `game_pending_invitee_ids` and `game_accepted_invitee_ids` respectively.

6. **`cerbos/policies/game.yaml`**
   - Add `game_pending_invitee` and `game_accepted_invitee` to the PRIVATE game READ rule (alongside `game_owner`, `game_editor`, `game_participant`). Both pending and accepted invitees can view private games.

7. **`cerbos/policies/individual_participant.yaml`**
   - The PROTECTED + `game_accepted_invitee` create rule was added in Phase 2. Confirm it works now that `game_accepted_invitee_ids` is supplied.

8. **`cerbos/policies/team_instance.yaml`**
   - Same confirmation as above.

#### 4c. Feed query and subscription finalization

9. **`src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java`**
   - Add the invitation subquery to the `followingActivityFeed` native SQL (deferred from Phase 2): `OR EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id AND gi.invitee_id = :userId AND gi.status IN ('PENDING', 'ACCEPTED'))`.
   - This completes the PRIVATE game exclusion: the full `WHERE` clause now checks participant OR member OR invitee.

10. **`src/main/java/com/wilton/playground/core/controller/GameSubscriptionController.java`**
    - The PRIVATE game subscription check was added in Phase 2 (section 2f) with member/participant checks only. Now wire the invitee check: query `GameInvitationRepository` to verify subscriber has a PENDING or ACCEPTED invitation before allowing subscription to a PRIVATE game.

---

## Phase 5: Search & Filtering

**Dependencies:** Phase 3 (invitation table exists), Phase 4 (auth checks for PRIVATE games are enforced).

**Goal:** Add `invitedToMe` and `myGames` filters to the game query.

### New Files

_(none)_

### Modified Files

1. **`src/main/resources/graphql/game.graphqls`**
   - Add to `GameFilterInput`:
     ```graphql
     """
     When true, only returns games where the current viewer has a PENDING invitation (i.e., "needs response" filter).
     Does NOT include ACCEPTED invitations -- use myGames for the broader view.
     """
     invitedToMe: Boolean
     """
     When true, returns games where the current viewer is a participant, organizer, or has a PENDING/ACCEPTED invitation.
     Combines the effects of organizedByMe, playerId (for own player), and invitedToMe into a single unified filter.
     """
     myGames: Boolean
     ```

2. **`src/main/java/com/wilton/playground/core/controller/dto/GameFilterInputGraphQLDto.java`**
   - Add `Boolean invitedToMe` and `Boolean myGames` fields to the record.

3. **`src/main/java/com/wilton/playground/core/service/dto/QueryGameRequest.java`**
   - Add `Boolean invitedToMe` and `Boolean myGames` fields with getters/setters.

4. **`src/main/java/com/wilton/playground/core/controller/converter/GameFilterInputGraphQLDtoToQueryGameRequest.java`**
   - Map the new `invitedToMe` and `myGames` fields.

5. **`src/main/java/com/wilton/playground/core/service/impl/GameSpecificationBuilder.java`**
   - Add `invitedToMe` filter: when `true` and `viewerUserId` is set, join `game_invitation` table where `invitee_id = viewerUserId AND status = 'PENDING'`. This returns only games that need a response (matching the "needs response" semantics described in the design doc). `myGames` covers the broader PENDING + ACCEPTED case.
   - Add `myGames` filter: when `true` and `viewerUserId` is set, OR three predicates:
     - Player is a participant: use a subquery through the `player` table (`player.user_id = :viewerUserId`) to check individual participant or team member status. This avoids needing to resolve the viewer's player ID in the service layer.
     - Viewer is a game member (owner/editor): subquery on `game_member` table.
     - Viewer has a PENDING or ACCEPTED invitation: subquery on `game_invitation` table.
   - **Approach:** All three predicates use subqueries keyed on `viewerUserId`. The player participation check uses `EXISTS (SELECT 1 FROM player p WHERE p.user_id = :viewerUserId AND (...team_instance_player or individual_participant join...))`. This keeps the specification self-contained without requiring pre-resolution of the viewer's player ID.

6. **`src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`**
   - In `getGames(QueryGameRequest, ...)`: set `viewerUserId` on the request for `invitedToMe` and `myGames` filters (same pattern as `organizedByMe`).

---

## Phase 6: Notifications

**Dependencies:** Phase 3 (invitation domain exists).

**Goal:** Send a notification when an invitation is sent, using the existing notification infrastructure.

### New Files

1. **`src/main/java/com/wilton/playground/notification/controller/dto/GameInvitationReceivedNotificationGraphQLDto.java`**
   - Extends `NotificationGraphQLDto`.
   - Fields: `Long gameId`, `String inviterId`, `Long invitationId`.
   - Follows `GameStartedNotificationGraphQLDto` pattern.

### Modified Files

2. **`src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java`**
   - Add `GAME_INVITATION_RECEIVED` to the enum.

3. **`src/main/java/com/wilton/playground/core/service/impl/GameInvitationServiceImpl.java`**
   - In `sendInvitation(...)`: after saving the invitation, create a notification:
     ```java
     CreateNotificationRequest.builder()
         .recipientId(inviteeUserId)
         .template(NotificationTemplate.GAME_INVITATION_RECEIVED)
         .tokenMap(Map.of("gameId", gameId, "inviterId", principal.id(), "invitationId", invitation.getId()))
         .build()
     ```
   - Call `notificationService.createNotification(...)`.

4. **`src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java`**
   - Add `case GAME_INVITATION_RECEIVED` to the switch:
     ```java
     case GAME_INVITATION_RECEIVED -> {
         var dto = new GameInvitationReceivedNotificationGraphQLDto();
         dto.setId(source.getId());
         dto.setRead(source.isRead());
         dto.setCreatedDate(source.getCreatedDate());
         dto.setGameId(((Number) source.getTokenMap().get("gameId")).longValue());
         dto.setInviterId(source.getTokenMap().get("inviterId").toString());
         dto.setInvitationId(((Number) source.getTokenMap().get("invitationId")).longValue());
         yield dto;
     }
     ```

5. **`src/main/resources/graphql/user.graphqls`**
   - Add the new notification type:
     ```graphql
     type GameInvitationReceivedNotification implements Notification & Node {
         id: ID!
         isRead: Boolean!
         createdDate: DateTime!
         """The user who sent the invitation."""
         inviter: User!
         """The game the invitation is for."""
         game: Game!
         """The invitation itself."""
         invitation: GameInvitation!
     }
     ```

6. **`src/main/java/com/wilton/playground/notification/controller/NotificationController.java`** (or the appropriate batch mapping location)
   - Add batch mappings for the new notification type's nested fields (`inviter`, `game`, `invitation`), or add them to the `GameInvitationController` if they are already handled by existing User/Game batch resolvers.

---

## Phase 7: Frontend Implementation

**Dependencies:** Phases 1-6 (full backend API available).

> **Note:** All file paths in this phase refer to the `playground-web-client` repository, NOT this backend repository.

**Goal:** Implement the frontend surfaces for privacy selection, invitation management, and invitation response.

### 7.1 Privacy Selector

**Modified files:**
- `src/lib/constants.ts` -- Add `PROTECTED` to `GameVisibility` enum.
- `src/components/game/game-form-fields.tsx` -- Add `visibility` to Zod schemas and form interfaces.
- `src/components/game/create-game-form.tsx` -- Add visibility radio group / select field.
- `src/components/game/update-game-form.tsx` -- Add visibility field, pre-populate with current value.
- `src/app/[locale]/game/actions.ts` -- Send `visibility` in create/update mutations.
- `src/components/game/game-detail-hero.tsx` -- Show a visibility badge (Public/Protected/Private).
- `messages/en.json` -- Add i18n strings for visibility labels and descriptions.

### 7.2 Invite Players Dialog

**New files:**
- `src/components/game/invite-players-dialog.tsx` -- Dialog for organizers. Follows `ManageEditorsDialog` pattern: user search input, pending invitations list, bulk select, send/cancel actions.

**Modified files:**
- `src/components/game/game-detail-actions.tsx` -- Add "Invite Players" menu item in the overflow menu. Renders `InvitePlayersDialog`.

**New server actions:**
- `src/app/[locale]/game/invitation-actions.ts` -- `sendGameInvitation`, `sendGameInvitations`, `cancelGameInvitation`, `acceptGameInvitation`, `declineGameInvitation`.

### 7.3 Invitation Action Card

**New files:**
- `src/components/game/invitation-action-card.tsx` -- Prominent card shown on game detail when viewer has a PENDING or ACCEPTED invitation. Accept/Decline buttons. For team sports after acceptance: shows "Choose a team to join" message.

**Modified files:**
- `src/components/game/live/game-detail-client.tsx` -- Insert `InvitationActionCard` between hero and participants. Pass `viewerInvitation` data.
- Game detail page query (`src/app/[locale]/game/[id]/page.tsx`) -- Add `viewerInvitation { id status invitedBy { id displayName } }` to the game query fragment.

### 7.4 Self-Join Logic Updates

**Modified files:**
- `src/components/game/game-participants.tsx` -- Update canAdd logic: `viewerGameRole != null || visibility === PUBLIC || viewerInvitation?.status === "ACCEPTED"`.
- `src/components/game/team-card.tsx` -- Same update to `canJoinOrLeave`.
- `src/components/game/individual-participant-list.tsx` -- Same update to `canJoin`.

### 7.5 Search & Filter Updates

**Modified files:**
- `src/lib/types/game.ts` -- Add `invitedToMe?: boolean` and `myGames?: boolean` to filter params. Add `viewerInvitation` to game types.
- `src/components/game/game-list-sort.tsx` -- Expand tabs: "All Games", "Playing", "Managing", "Invited". Map to appropriate filters.
- `src/components/game/game-list-filters.tsx` -- Optionally add an "Invited to me" checkbox.
- `src/app/[locale]/games/page.tsx` -- Parse new filter params from URL.
- `src/app/[locale]/game/actions.ts` -- Send new filter fields in `loadMoreGames`.

### 7.6 Game Card Updates

**Modified files:**
- `src/components/game/game-card.tsx` -- Show "Invited" badge when `viewerInvitation` has PENDING status. Show visibility badge (lock icon for PROTECTED/PRIVATE).

### 7.7 Notification Extension

**Modified files:**
- `src/lib/types/notification.ts` -- Add `GameInvitationReceivedNotification` interface. Update `KnownNotification` union and `isKnownNotificationType` guard.
- `src/components/notification/notification-item.tsx` -- Add case to `getKnownNotificationContent`: template key `"gameInvitationReceived"`, href `/game/${notification.game.id}`, rich params with inviter name and sport type.
- `src/lib/graphql-fragments.ts` -- Add inline fragment for `GameInvitationReceivedNotification`.
- `messages/en.json` -- Add `notificationTemplates.gameInvitationReceived.title` and `.body`.

### 7.8 New Types

**New files:**
- `src/lib/types/game-invitation.ts` -- `GameInvitationStatus` enum (`PENDING`, `ACCEPTED`, `CANCELLED`), `GameInvitation` interface, `ViewerGameInvitation` interface.

---

## Phase 8: Documentation & Testing

**Dependencies:** All previous phases.

### Documentation Updates

1. **`docs/authorization.md`**
   - Update Game section: add PROTECTED/PRIVATE visibility descriptions, conditional READ rules.
   - Add Game Invitations section: who can send, accept, decline, cancel; auth rules.
   - Update Quick Reference Matrix with invitation operations.
   - Add `game_pending_invitee` and `game_accepted_invitee` to Derived Roles table.
   - Update Blocking section: add "Sending game invitation to blocked user is rejected" entry.

### Backend Tests

#### New Test Files

2. **`src/test/java/com/wilton/playground/core/service/impl/GameInvitationServiceImplTest.java`**
   - Unit tests for all service methods.
   - Key scenarios:
     - Send invitation: success, already invited, already participant, blocked user, game not found, user not found, game complete, self-invitation (silently skipped), existing manager (silently skipped).
     - Accept: success, not PENDING, not the invitee.
     - Decline: success (row deleted), not PENDING, not the invitee.
     - Cancel: success, not PENDING, not organizer/editor.
     - Re-invite after CANCELLED.
     - Bulk send with partial failures.

3. **`src/test/java/com/wilton/playground/core/controller/GameInvitationControllerGraphQlTest.java`**
   - Controller-level GraphQL tests following `GameMemberControllerGraphQlTest` pattern.
   - Tests for each mutation, schema mapping, and batch mapping.

4. **`src/test/java/com/wilton/playground/integration/GameInvitationIntegrationTest.java`**
   - Full lifecycle integration tests:
     - Send -> Accept -> Join game.
     - Send -> Decline (verify row deleted).
     - Send -> Cancel -> Re-invite -> Accept.
     - PRIVATE game: uninvited user cannot read game.
     - PROTECTED game: uninvited user cannot self-join.
     - PROTECTED game: invited + accepted user can self-join.
     - Bulk send with mix of valid/blocked users.
     - Cascade delete: delete game -> invitations gone.

5. **`src/test/java/com/wilton/playground/core/service/GameInviteeResolverTest.java`**
   - Unit tests for invitee ID resolution.

#### Modified Test Files

6. **Existing test files** -- update any tests that rely on `GameVisibility.PRIVATE` to use `GameVisibility.PROTECTED` (already listed in Phase 1).

7. **`src/test/java/com/wilton/playground/common/security/ResourceAttributeEnrichersTest.java`**
   - Add tests for the new `statisticContext(...)` factory method.
   - Add tests for enrichers with `game_pending_invitee_ids` and `game_accepted_invitee_ids`.

8. **`src/test/java/com/wilton/playground/core/service/impl/GameServiceImplTest.java`**
   - Add tests for PRIVATE game visibility filtering (planResources returns CONDITIONAL).
   - Add tests for `getGames(Set<Long> ids, ...)` with auth checks.

### Frontend Tests

9. **New component tests:**
   - `invite-players-dialog.test.tsx` -- Search, select, send, cancel, error handling.
   - `invitation-action-card.test.tsx` -- Accept/decline for individual and team sports.
   - Visibility selector in create/update forms.

10. **Modified component tests:**
    - `game-participants.test.tsx` -- Test self-join logic with PROTECTED + accepted invitation.
    - `notification-item.test.tsx` -- Test new notification type rendering.
    - `game-list-sort.test.tsx` -- Test new tab options.

### Key Test Scenarios (End-to-End)

| Scenario | Expected Behavior |
|---|---|
| Owner invites user to PUBLIC game | Invitation created, notification sent, user can accept |
| Owner invites user to PROTECTED game, user accepts + joins | User joins as participant |
| Owner invites user to PRIVATE game | Invitee can now see game, accept, and join |
| Non-organizer tries to send invitation | FORBIDDEN |
| Send invitation to blocked user | `UserBlockedError` returned |
| Send invitation to existing participant | `AlreadyParticipantError` returned |
| Send duplicate PENDING invitation | `AlreadyInvitedError` returned |
| Decline invitation | Row deleted, user can be re-invited |
| Cancel invitation | Status -> CANCELLED, user can be re-invited |
| Accept then join (individual sport) | User self-joins via existing mutation |
| Accept then join team (team sport) | User joins team via existing `addPlayerToTeamInstance` |
| Delete game with pending invitations | All invitations cascade-deleted |
| Uninvited user queries PRIVATE game by ID | `game(id)` returns null |
| Uninvited user in games list | PRIVATE games filtered out by planResources |
| `myGames` filter | Returns union of participation + management + invitations |
| `invitedToMe` filter | Returns only games with PENDING invitations (needs response) |
| Send invitation to COMPLETE game | `GameCompleteError` returned |
| Self-invitation (manager invites self) | Silently skipped |
| Invite existing manager | Silently skipped |
| Invite user who accepted but left game | Existing row reused, status reset to PENDING, `acceptedDate` cleared |
| Bulk invite with partial failures | `SendGameInvitationsResponse` contains per-invitee success/error results |
| Subscribe to PRIVATE game events (uninvited) | `AccessDeniedException` |

---

## Phase Dependency Summary

```
Phase 1: Privacy Enum Migration
    |
    v
Phase 2: Authorization Overhaul ----+
    |                                |
    v                                v
Phase 3: Game Invitation Domain --> Phase 4: Invitation-Aware Authorization
    |                                |
    v                                v
Phase 6: Notifications             Phase 5: Search & Filtering
    |                                |
    +------------ + ----------------+
                  |
                  v
         Phase 7: Frontend Implementation
                  |
                  v
         Phase 8: Documentation & Testing
```

Phases 3 and 2 can be worked on in parallel. Phase 4 requires both 2 and 3. Phase 5 requires 3 and 4. Phase 6 requires 3. Phase 7 requires all backend phases. Phase 8 is ongoing throughout but the full test suite needs all phases.
