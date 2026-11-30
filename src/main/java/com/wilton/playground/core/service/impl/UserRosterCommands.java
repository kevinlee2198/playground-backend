package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.collections4.SetUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only entry point for user-initiated roster adds. Authorizes on unlocked scalar rows before any lock, then
 * admits, then delegates to GameParticipantService, which authorizes again on its locked state. League, group and
 * system callers use GameParticipantService directly and never reach this class.
 */
@Service
public class UserRosterCommands {

    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String BATCH_UPDATE_DENIED =
            "User cannot update all requested team instances. Batch operations require authorization for every item.";

    private final GameParticipantService gameParticipantService;
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    public UserRosterCommands(
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    /** What a game's roster checks read: its scope, ownership and invitees, none of it locked. */
    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    /** A team instance's game and current roster, read unlocked. */
    private record TeamAccess(GameAccess game, List<Long> rosterUserIds) {}

    @Transactional
    public IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        GameAccess game = gameAccess(request.getGameId());
        assertMayAddIndividuals(game, List.of(request.getUserId()), principal);
        admit(game, List.of(request.getUserId()), principal);
        return gameParticipantService.createIndividualParticipant(request, principal);
    }

    /** All or nothing: every account is authorized first, and the adds share this transaction. */
    @Transactional
    public List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividuals(game, userIds, principal);
        admit(game, userIds, principal);
        List<IndividualParticipant> added = new ArrayList<>();
        for (Long userId : userIds) {
            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(gameId);
            request.setUserId(userId);
            added.add(gameParticipantService.createIndividualParticipant(request, principal));
        }
        return added;
    }

    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        GameAccess game = gameAccess(request.getGameId());
        assertMayCreateTeam(game, principal);
        admit(game, SetUtils.emptyIfNull(request.getUserIds()), principal);
        return gameParticipantService.createTeamInstance(request, principal);
    }

    @Transactional
    public List<TeamInstance> createTeamInstances(
            List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.isEmpty()) {
            return gameParticipantService.createTeamInstances(requests, principal);
        }
        Long gameId = requests.getFirst().getGameId();
        if (!requests.stream().allMatch(r -> gameId.equals(r.getGameId()))) {
            throw new IllegalArgumentException("All team instance requests in a batch must target the same game");
        }
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        Set<Long> userIds = new HashSet<>();
        requests.forEach(r -> userIds.addAll(SetUtils.emptyIfNull(r.getUserIds())));
        admit(game, userIds, principal);
        return gameParticipantService.createTeamInstances(requests, principal);
    }

    /** Checked here only when it replaces the roster; any other edit goes straight to the service. */
    @Transactional
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        if (!request.getUserIds().isPresent()) {
            return gameParticipantService.updateTeamInstance(request, principal);
        }
        TeamAccess team = teamAccess(request.getId());
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE,
                PlaygroundResourceAction.UPDATE,
                List.of(teamUpdateCheck(request.getId(), team.game())),
                deniedText(PlaygroundResourceAction.UPDATE, TEAM_INSTANCE));
        admit(team.game(), request.getUserIds().value(), principal);
        return gameParticipantService.updateTeamInstance(request, principal);
    }

    /**
     * Checked here only when some request replaces a roster and at least one requested team exists; otherwise the
     * batch goes straight to the service, which answers it as before. Requested teams that do not exist are skipped,
     * as the service skips them.
     */
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.stream().noneMatch(r -> r.getUserIds().isPresent())) {
            return gameParticipantService.updateTeamInstances(requests, principal);
        }
        Map<Long, Long> gameIdByTeamId = new HashMap<>();
        for (TeamRosterRow row : teamInstanceRepository.findRosterRowsByIdIn(
                requests.stream().map(UpdateTeamInstanceRequest::getId).toList())) {
            gameIdByTeamId.put(row.getTeamInstanceId(), row.getGameId());
        }
        if (gameIdByTeamId.isEmpty()) {
            return gameParticipantService.updateTeamInstances(requests, principal);
        }
        Map<Long, GameAccess> gamesById = new HashMap<>();
        for (GameAuthRow row : gameRepository.findAuthRowsByIdIn(new HashSet<>(gameIdByTeamId.values()))) {
            gamesById.put(row.getId(), gameAccess(row));
        }

        // One check per requested team that exists, in request order.
        Map<Long, GameAccess> foundTeams = new LinkedHashMap<>();
        for (UpdateTeamInstanceRequest request : requests) {
            Long gameId = gameIdByTeamId.get(request.getId());
            if (gameId != null) {
                foundTeams.putIfAbsent(request.getId(), gamesById.get(gameId));
            }
        }
        List<RosterCheck> checks = new ArrayList<>();
        foundTeams.forEach((teamId, game) -> checks.add(teamUpdateCheck(teamId, game)));
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE,
                PlaygroundResourceAction.UPDATE,
                checks,
                BATCH_UPDATE_DENIED);

        for (UpdateTeamInstanceRequest request : requests) {
            GameAccess game = foundTeams.get(request.getId());
            if (game != null && request.getUserIds().isPresent()) {
                admit(game, request.getUserIds().value(), principal);
            }
        }
        return gameParticipantService.updateTeamInstances(requests, principal);
    }

    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, List.of(userId), principal);
        admit(team.game(), List.of(userId), principal);
        return gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal);
    }

    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        admit(team.game(), SetUtils.emptyIfNull(userIds), principal);
        return gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal);
    }

    /** The admission checks on the accounts an authorized add brings onto {@code game}, before the write: none yet. */
    private void admit(GameAccess game, Collection<Long> userIds, PlaygroundPrincipal principal) {}

    private void assertMayAddIndividuals(GameAccess game, Collection<Long> userIds, PlaygroundPrincipal principal) {
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                INDIVIDUAL_PARTICIPANT,
                PlaygroundResourceAction.CREATE,
                RosterResources.individualPerUser(game.scope(), game.ownership(), game.invitees(), userIds),
                deniedText(PlaygroundResourceAction.CREATE, INDIVIDUAL_PARTICIPANT));
    }

    /** The service's create check: no roster, no target. */
    private void assertMayCreateTeam(GameAccess game, PlaygroundPrincipal principal) {
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE,
                PlaygroundResourceAction.CREATE,
                List.of(new RosterCheck(
                        null,
                        RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null))),
                deniedText(PlaygroundResourceAction.CREATE, TEAM_INSTANCE));
    }

    private void assertMayAddUsers(
            Long teamInstanceId, TeamAccess team, Collection<Long> userIds, PlaygroundPrincipal principal) {
        GameAccess game = team.game();
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                TEAM_INSTANCE,
                PlaygroundResourceAction.ADD_USER,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, game.scope(), game.ownership(), game.invitees(), team.rosterUserIds(), userIds),
                deniedText(PlaygroundResourceAction.ADD_USER, TEAM_INSTANCE));
    }

    /** The service's update check: the team's id, no roster, no target. */
    private static RosterCheck teamUpdateCheck(Long teamInstanceId, GameAccess game) {
        return new RosterCheck(
                teamInstanceId,
                RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null));
    }

    /** The text the service's own check would throw, so the WARN log reads the same. */
    private static String deniedText(PlaygroundResourceAction action, String kind) {
        return "User cannot " + action + " on " + kind;
    }

    private GameAccess gameAccess(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .map(this::gameAccess)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private GameAccess gameAccess(GameAuthRow row) {
        return new GameAccess(
                GameAuthScope.of(row),
                gameOwnershipResolver.resolve(row.getId()),
                gameInviteeResolver.resolve(row.getId()));
    }

    private TeamAccess teamAccess(Long teamInstanceId) {
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId);
        }
        List<Long> rosterUserIds = rows.stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        return new TeamAccess(gameAccess(rows.getFirst().getGameId()), rosterUserIds);
    }
}
