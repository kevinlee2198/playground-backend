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
import com.wilton.playground.core.repository.IndividualParticipantRepository;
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

@Service
public class UserRosterCommands {

    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String BATCH_UPDATE_DENIED =
            "User cannot update all requested team instances. Batch operations require authorization for every item.";

    private final GameParticipantService gameParticipantService;
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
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
            IndividualParticipantRepository individualParticipantRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            FollowService followService) {
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.followService = followService;
    }

    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    private record TeamAccess(GameAccess game, List<Long> rosterUserIds) {}

    private record TeamAdd(GameAccess game, Collection<Long> userIds, Collection<Long> roster) {}

    @Transactional
    public IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        GameAccess game = gameAccess(request.getGameId());
        List<Long> userIds = List.of(request.getUserId());
        assertMayAddIndividuals(game, userIds, principal);
        refuseOnRecordedSingles(game, userIds, principal);
        admit(userIds, List.of(), principal);
        return gameParticipantService.createIndividualParticipant(request, principal);
    }

    @Transactional
    public List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividuals(game, userIds, principal);
        refuseOnRecordedSingles(game, userIds, principal);
        admit(userIds, List.of(), principal);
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
        Set<Long> userIds = SetUtils.emptyIfNull(request.getUserIds());
        refuseOnRecordedTeams(List.of(new TeamAdd(game, userIds, List.of())), principal);
        admit(userIds, List.of(), principal);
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
        refuseOnRecordedTeams(
                requests.stream()
                        .map(r -> new TeamAdd(game, SetUtils.emptyIfNull(r.getUserIds()), List.of()))
                        .toList(),
                principal);
        Set<Long> userIds = new HashSet<>();
        requests.forEach(r -> userIds.addAll(SetUtils.emptyIfNull(r.getUserIds())));
        admit(userIds, List.of(), principal);
        return gameParticipantService.createTeamInstances(requests, principal);
    }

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
        refuseOnRecordedTeams(
                List.of(new TeamAdd(team.game(), request.getUserIds().value(), team.rosterUserIds())), principal);
        admit(request.getUserIds().value(), team.rosterUserIds(), principal);
        return gameParticipantService.updateTeamInstance(request, principal);
    }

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
        List<TeamAdd> adds = new ArrayList<>();
        for (UpdateTeamInstanceRequest request : requests) {
            TeamAccess team = foundTeams.get(request.getId());
            if (team != null && request.getUserIds().isPresent()) {
                adds.add(new TeamAdd(team.game(), request.getUserIds().value(), team.rosterUserIds()));
            }
        }
        refuseOnRecordedTeams(adds, principal);
        Set<Long> added = new HashSet<>();
        for (TeamAdd add : adds) {
            added.addAll(addedBySomeoneElse(add.userIds(), add.roster(), principal));
        }
        refuseBlocked(added, principal);
        return gameParticipantService.updateTeamInstances(requests, principal);
    }

    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, List.of(userId), principal);
        refuseOnRecordedTeams(List.of(new TeamAdd(team.game(), List.of(userId), team.rosterUserIds())), principal);
        admit(List.of(userId), team.rosterUserIds(), principal);
        return gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal);
    }

    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        refuseOnRecordedTeams(
                List.of(new TeamAdd(team.game(), SetUtils.emptyIfNull(userIds), team.rosterUserIds())), principal);
        admit(SetUtils.emptyIfNull(userIds), team.rosterUserIds(), principal);
        return gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal);
    }

    private void refuseOnRecordedSingles(GameAccess game, Collection<Long> userIds, PlaygroundPrincipal principal) {
        if (!game.scope().recorded()) {
            return;
        }
        refuseOtherAccounts(addedBySomeoneElse(userIds, List.of(), principal));
        Long gameId = game.scope().gameId();
        Set<Long> caller = Set.of(principal.id());
        if (userIds.contains(principal.id())
                && (individualParticipantRepository.countByGame_Id(gameId) >= 2
                        || !individualParticipantRepository
                                .findUserIdsInGame(gameId, caller)
                                .isEmpty())) {
            throw new PlayerNotAddableException(caller);
        }
    }

    private void refuseOnRecordedTeams(List<TeamAdd> adds, PlaygroundPrincipal principal) {
        List<TeamAdd> recorded =
                adds.stream().filter(add -> add.game().scope().recorded()).toList();
        Set<Long> others = new HashSet<>();
        Map<Long, Integer> callerAddsByGameId = new HashMap<>();
        for (TeamAdd add : recorded) {
            others.addAll(addedBySomeoneElse(add.userIds(), add.roster(), principal));
            if (add.userIds().contains(principal.id()) && !add.roster().contains(principal.id())) {
                callerAddsByGameId.merge(add.game().scope().gameId(), 1, Integer::sum);
            }
        }
        refuseOtherAccounts(others);
        Set<Long> caller = Set.of(principal.id());
        for (Map.Entry<Long, Integer> callerAdds : callerAddsByGameId.entrySet()) {
            if (callerAdds.getValue() > 1
                    || !teamInstanceRepository
                            .findUserIdsInGame(callerAdds.getKey(), caller)
                            .isEmpty()) {
                throw new PlayerNotAddableException(caller);
            }
        }
    }

    private static void refuseOtherAccounts(Set<Long> others) {
        if (!others.isEmpty()) {
            throw new PlayerNotAddableException(others);
        }
    }

    private void admit(Collection<Long> userIds, Collection<Long> roster, PlaygroundPrincipal principal) {
        refuseBlocked(addedBySomeoneElse(userIds, roster, principal), principal);
    }

    private void refuseBlocked(Set<Long> added, PlaygroundPrincipal principal) {
        if (added.isEmpty()) {
            return;
        }
        Set<Long> refused = followService.blockedAmong(added, Set.of(principal.id()));
        if (!refused.isEmpty()) {
            throw new PlayerNotAddableException(refused);
        }
    }

    private static Set<Long> addedBySomeoneElse(
            Collection<Long> userIds, Collection<Long> roster, PlaygroundPrincipal principal) {
        Set<Long> added = new HashSet<>(userIds);
        added.removeAll(roster);
        added.remove(principal.id());
        return added;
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

    private static RosterCheck teamCheckWithoutRoster(Long teamInstanceId, GameAccess game) {
        return new RosterCheck(
                teamInstanceId,
                RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null));
    }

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
