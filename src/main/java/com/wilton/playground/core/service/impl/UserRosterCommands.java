package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.exception.PlayerNotAddableException;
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
import com.wilton.playground.user.service.FollowService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.collections4.SetUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only entry point for user-initiated roster adds. Authorizes on unlocked scalar rows before any lock, then
 * admits (refusing accounts blocked across the caller or the game's owner), then delegates to GameParticipantService,
 * which authorizes again on its locked state. Every game is checked, league and group games included, when a user
 * adds to it. System paths never come through this class, so blocks never stop them: league scheduling, group
 * materialization and waitlist promotion (after an RSVP withdrawal or a group departure) call GameParticipantService
 * directly, and the league roster refresh writes the roster itself.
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
    private final FollowService followService;

    @Autowired
    public UserRosterCommands(
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            FollowService followService) {
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.followService = followService;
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
        admit(game, List.of(request.getUserId()), List.of(), principal);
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
        admit(game, userIds, List.of(), principal);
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
        admit(game, SetUtils.emptyIfNull(request.getUserIds()), List.of(), principal);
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
        admit(game, userIds, List.of(), principal);
        return gameParticipantService.createTeamInstances(requests, principal);
    }

    /** Checked here only when it replaces the roster; any other edit goes straight to the service. */
    @Transactional
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        if (!request.getUserIds().isPresent()) {
            return gameParticipantService.updateTeamInstance(request, principal);
        }
        TeamAccess team = teamAccess(request.getId());
        authorize(
                TEAM_INSTANCE,
                PlaygroundResourceAction.UPDATE,
                List.of(teamCheckWithoutRoster(request.getId(), team.game())),
                principal);
        admit(team.game(), request.getUserIds().value(), team.rosterUserIds(), principal);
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
        Map<Long, TeamAccess> foundTeams = existingTeams(requests);
        if (foundTeams.isEmpty()) {
            return gameParticipantService.updateTeamInstances(requests, principal);
        }
        List<RosterCheck> checks = foundTeams.entrySet().stream()
                .map(team ->
                        teamCheckWithoutRoster(team.getKey(), team.getValue().game()))
                .toList();
        authorize(TEAM_INSTANCE, PlaygroundResourceAction.UPDATE, checks, BATCH_UPDATE_DENIED, principal);
        // A team listed twice is checked on the union of its new accounts, each against its roster before the batch.
        Map<GameAccess, Set<Long>> addedByGame = new LinkedHashMap<>();
        for (UpdateTeamInstanceRequest request : requests) {
            TeamAccess team = foundTeams.get(request.getId());
            if (team != null && request.getUserIds().isPresent()) {
                addedByGame
                        .computeIfAbsent(team.game(), game -> new HashSet<>())
                        .addAll(addedBySomeoneElse(request.getUserIds().value(), team.rosterUserIds(), principal));
            }
        }
        admit(addedByGame, principal);
        return gameParticipantService.updateTeamInstances(requests, principal);
    }

    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, List.of(userId), principal);
        admit(team.game(), List.of(userId), team.rosterUserIds(), principal);
        return gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal);
    }

    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        admit(team.game(), SetUtils.emptyIfNull(userIds), team.rosterUserIds(), principal);
        return gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal);
    }

    /** {@link #admit(Map, PlaygroundPrincipal)} for an add of {@code userIds} onto one game, {@code roster} kept. */
    private void admit(
            GameAccess game, Collection<Long> userIds, Collection<Long> roster, PlaygroundPrincipal principal) {
        admit(Map.of(game, addedBySomeoneElse(userIds, roster, principal)), principal);
    }

    /**
     * The checks on the accounts an authorized add brings onto each game, before anything is written: every account
     * that blocks, or is blocked by, the caller or that game's owner is refused, with one error for the whole request
     * that says neither why nor who. One block query per game that has accounts; none when there are none.
     */
    private void admit(Map<GameAccess, Set<Long>> addedByGame, PlaygroundPrincipal principal) {
        Set<Long> refused = new HashSet<>();
        addedByGame.forEach((game, userIds) -> {
            if (!userIds.isEmpty()) {
                refused.addAll(followService.blockedAmong(userIds, callerAndOwner(game, principal)));
            }
        });
        if (!refused.isEmpty()) {
            throw new PlayerNotAddableException(refused);
        }
    }

    /** The accounts someone else asked to add: not the caller, and not already on the team's {@code roster}. */
    private static Set<Long> addedBySomeoneElse(
            Collection<Long> userIds, Collection<Long> roster, PlaygroundPrincipal principal) {
        Set<Long> added = new HashSet<>(userIds);
        added.removeAll(roster);
        added.remove(principal.id());
        return added;
    }

    /** The caller and the game's owner, once each; a game may have no owner. */
    private static Set<Long> callerAndOwner(GameAccess game, PlaygroundPrincipal principal) {
        Set<Long> others = new HashSet<>();
        others.add(principal.id());
        Long ownerId = game.ownership().ownerId();
        if (ownerId != null) {
            others.add(ownerId);
        }
        return others;
    }

    private void assertMayAddIndividuals(GameAccess game, Collection<Long> userIds, PlaygroundPrincipal principal) {
        authorize(
                INDIVIDUAL_PARTICIPANT,
                PlaygroundResourceAction.CREATE,
                RosterResources.individualPerUser(game.scope(), game.ownership(), game.invitees(), userIds),
                principal);
    }

    private void assertMayCreateTeam(GameAccess game, PlaygroundPrincipal principal) {
        authorize(
                TEAM_INSTANCE, PlaygroundResourceAction.CREATE, List.of(teamCheckWithoutRoster(null, game)), principal);
    }

    private void assertMayAddUsers(
            Long teamInstanceId, TeamAccess team, Collection<Long> userIds, PlaygroundPrincipal principal) {
        GameAccess game = team.game();
        authorize(
                TEAM_INSTANCE,
                PlaygroundResourceAction.ADD_USER,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId, game.scope(), game.ownership(), game.invitees(), team.rosterUserIds(), userIds),
                principal);
    }

    /** Denies with the text the service's own check would throw, so the WARN log reads the same. */
    private void authorize(
            String kind, PlaygroundResourceAction action, List<RosterCheck> checks, PlaygroundPrincipal principal) {
        authorize(kind, action, checks, "User cannot " + action + " on " + kind, principal);
    }

    private void authorize(
            String kind,
            PlaygroundResourceAction action,
            List<RosterCheck> checks,
            String denyMessage,
            PlaygroundPrincipal principal) {
        RosterResources.assertAllPermitted(
                permissionService, gamePermissionPrincipals.build(principal), kind, action, checks, denyMessage);
    }

    /** The service's create and update check: no roster, no target. The id is null for a team not yet created. */
    private static RosterCheck teamCheckWithoutRoster(Long teamInstanceId, GameAccess game) {
        return new RosterCheck(
                teamInstanceId,
                RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null));
    }

    /**
     * Each requested team that exists, in request order and once, with its game and current roster. Empty, without
     * reading any game, when none exists. A team whose game was deleted after its row was read counts as missing, as
     * the service skips it.
     */
    private Map<Long, TeamAccess> existingTeams(List<UpdateTeamInstanceRequest> requests) {
        Map<Long, Long> gameIdByTeamId = new HashMap<>();
        Map<Long, List<Long>> rosterByTeamId = new HashMap<>();
        for (TeamRosterRow row : teamInstanceRepository.findRosterRowsByIdIn(
                requests.stream().map(UpdateTeamInstanceRequest::getId).toList())) {
            gameIdByTeamId.put(row.getTeamInstanceId(), row.getGameId());
            List<Long> roster = rosterByTeamId.computeIfAbsent(row.getTeamInstanceId(), id -> new ArrayList<>());
            if (row.getUserId() != null) {
                roster.add(row.getUserId());
            }
        }
        if (gameIdByTeamId.isEmpty()) {
            return Map.of();
        }
        Map<Long, GameAccess> gamesById = new HashMap<>();
        for (GameAuthRow row : gameRepository.findAuthRowsByIdIn(new HashSet<>(gameIdByTeamId.values()))) {
            gamesById.put(row.getId(), gameAccess(row));
        }
        Map<Long, TeamAccess> foundTeams = new LinkedHashMap<>();
        for (UpdateTeamInstanceRequest request : requests) {
            GameAccess game = gamesById.get(gameIdByTeamId.get(request.getId()));
            if (game != null) {
                foundTeams.putIfAbsent(request.getId(), new TeamAccess(game, rosterByTeamId.get(request.getId())));
            }
        }
        return foundTeams;
    }

    private GameAccess gameAccess(Long gameId) {
        return findGameAccess(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private Optional<GameAccess> findGameAccess(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .map(this::gameAccess);
    }

    private GameAccess gameAccess(GameAuthRow row) {
        return new GameAccess(
                GameAuthScope.of(row),
                gameOwnershipResolver.resolve(row.getId()),
                gameInviteeResolver.resolve(row.getId()));
    }

    /**
     * The team, answered as not found when its row is missing, or when its game was deleted after the row was read
     * (the delete cascades to the team, so the team is gone too).
     */
    private TeamAccess teamAccess(Long teamInstanceId) {
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        GameAccess game = rows.stream()
                .findFirst()
                .flatMap(row -> findGameAccess(row.getGameId()))
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId));
        List<Long> rosterUserIds = rows.stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        return new TeamAccess(game, rosterUserIds);
    }
}
