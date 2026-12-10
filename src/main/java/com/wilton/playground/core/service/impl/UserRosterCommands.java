package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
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
import com.wilton.playground.core.service.GameWriteGate;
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
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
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
    private final GameWriteGate gameWriteGate;
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;
    private final FollowService followService;
    private final RecordedGamePlayers recordedGamePlayers;

    @Autowired
    public UserRosterCommands(
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            FollowService followService,
            RecordedGamePlayers recordedGamePlayers) {
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.gameWriteGate = gameWriteGate;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.followService = followService;
        this.recordedGamePlayers = recordedGamePlayers;
    }

    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    private record TeamAccess(GameAccess game, List<Long> rosterUserIds) {}

    private record TeamAdd(Long gameId, boolean recorded, Collection<Long> userIds, Collection<Long> roster) {}

    @Transactional
    public IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        List<Long> userIds = List.of(request.getUserId());
        assertMayAddIndividuals(game, userIds, principal);
        boolean recorded = recordedUnderLock(gameId, game.scope());
        admitIndividuals(gameId, recorded, userIds, principal);
        return joining(
                recorded ? Set.of(gameId) : Set.of(),
                () -> gameParticipantService.createIndividualParticipant(request, principal),
                principal);
    }

    @Transactional
    public List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividuals(game, userIds, principal);
        boolean recorded = recordedUnderLock(gameId, game.scope());
        admitIndividuals(gameId, recorded, userIds, principal);
        return joining(
                recorded ? Set.of(gameId) : Set.of(),
                () -> {
                    List<IndividualParticipant> added = new ArrayList<>();
                    for (Long userId : userIds) {
                        CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
                        request.setGameId(gameId);
                        request.setUserId(userId);
                        added.add(gameParticipantService.createIndividualParticipant(request, principal));
                    }
                    return added;
                },
                principal);
    }

    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        List<TeamAdd> adds = List.of(new TeamAdd(
                gameId,
                recordedUnderLock(gameId, game.scope()),
                SetUtils.emptyIfNull(request.getUserIds()),
                List.of()));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.createTeamInstance(request, principal), principal);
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
        boolean recorded = recordedUnderLock(gameId, game.scope());
        List<TeamAdd> adds = requests.stream()
                .map(r -> new TeamAdd(gameId, recorded, SetUtils.emptyIfNull(r.getUserIds()), List.of()))
                .toList();
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.createTeamInstances(requests, principal),
                principal);
    }

    @Transactional
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        if (request.getUserIds().isOmitted()) {
            return gameParticipantService.updateTeamInstance(request, principal);
        }
        TeamAccess team = teamAccess(request.getId());
        authorize(
                TEAM_INSTANCE,
                PlaygroundResourceAction.UPDATE,
                List.of(teamCheckWithoutRoster(request.getId(), team.game())),
                principal);
        if (!request.getUserIds().isPresent()) {
            return gameParticipantService.updateTeamInstance(request, principal);
        }
        List<TeamAdd> adds = List.of(
                lockedTeamAdd(request.getId(), team, request.getUserIds().value()));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.updateTeamInstance(request, principal), principal);
    }

    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.stream().allMatch(r -> r.getUserIds().isOmitted())) {
            return gameParticipantService.updateTeamInstances(requests, principal);
        }
        Map<Long, TeamAccess> foundTeams = existingTeams(requests);
        if (foundTeams.isEmpty()) {
            return List.of();
        }
        List<RosterCheck> checks = foundTeams.entrySet().stream()
                .map(team ->
                        teamCheckWithoutRoster(team.getKey(), team.getValue().game()))
                .toList();
        authorize(TEAM_INSTANCE, PlaygroundResourceAction.UPDATE, checks, BATCH_UPDATE_DENIED, principal);
        List<TeamAdd> adds = List.of();
        if (requests.stream().anyMatch(r -> r.getUserIds().isPresent())) {
            adds = lockedTeamAdds(requests, foundTeams);
            admitToTeams(adds, principal);
        }
        List<UpdateTeamInstanceRequest> found = requests.stream()
                .filter(request -> foundTeams.containsKey(request.getId()))
                .toList();
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.updateTeamInstances(found, principal), principal);
    }

    private List<TeamAdd> lockedTeamAdds(List<UpdateTeamInstanceRequest> requests, Map<Long, TeamAccess> foundTeams) {
        Set<Long> gameIds = foundTeams.values().stream()
                .map(team -> team.game().scope().gameId())
                .collect(Collectors.toSet());
        gameWriteGate.lockParentsOf(gameIds);
        Map<Long, Game> lockedGames = new HashMap<>();
        gameRepository.findWithLockByIdInOrderByIdAsc(gameIds).forEach(game -> lockedGames.put(game.getId(), game));
        Map<Long, List<Long>> lockedRosters = rostersByTeamId(foundTeams.entrySet().stream()
                .filter(team -> team.getValue().game().scope().standalone())
                .map(Map.Entry::getKey)
                .toList());
        List<TeamAdd> adds = new ArrayList<>();
        for (UpdateTeamInstanceRequest request : requests) {
            TeamAccess team = foundTeams.get(request.getId());
            if (team == null || !request.getUserIds().isPresent()) {
                continue;
            }
            GameAuthScope scope = team.game().scope();
            Game game = lockedGames.get(scope.gameId());
            List<Long> roster = scope.standalone() ? lockedRosters.get(request.getId()) : team.rosterUserIds();
            if (game != null && roster != null) {
                adds.add(new TeamAdd(
                        scope.gameId(), game.isRecorded(), request.getUserIds().value(), roster));
            }
        }
        return adds;
    }

    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, List.of(userId), principal);
        List<TeamAdd> adds = List.of(lockedTeamAdd(teamInstanceId, team, List.of(userId)));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal),
                principal);
    }

    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        List<TeamAdd> adds = List.of(lockedTeamAdd(teamInstanceId, team, SetUtils.emptyIfNull(userIds)));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal),
                principal);
    }

    private static Set<Long> recordedGameIds(List<TeamAdd> adds) {
        return adds.stream().filter(TeamAdd::recorded).map(TeamAdd::gameId).collect(Collectors.toSet());
    }

    private <T> T joining(Set<Long> recordedGameIds, Supplier<T> write, PlaygroundPrincipal principal) {
        if (recordedGameIds.isEmpty()) {
            return write.get();
        }
        Map<Long, Set<Long>> before = new TreeMap<>();
        for (Long gameId : recordedGameIds) {
            before.put(gameId, recordedGamePlayers.accountsOn(gameId));
        }
        T written = write.get();
        teamInstanceRepository.flush();
        before.forEach((gameId, accounts) -> {
            Set<Long> joined = new HashSet<>(recordedGamePlayers.accountsOn(gameId));
            joined.removeAll(accounts);
            if (joined.contains(principal.id())) {
                recordedGamePlayers.rejoined(gameId, principal.id());
            }
        });
        return written;
    }

    private boolean recordedUnderLock(Long gameId, GameAuthScope scope) {
        return lockIfStandalone(scope, () -> new ResourceNotFoundException("game", "id", gameId))
                .map(Game::isRecorded)
                .orElse(scope.recorded());
    }

    private TeamAdd lockedTeamAdd(Long teamInstanceId, TeamAccess team, Collection<Long> userIds) {
        GameAuthScope scope = team.game().scope();
        Supplier<ResourceNotFoundException> teamNotFound =
                () -> new ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId);
        Optional<Game> locked = lockIfStandalone(scope, teamNotFound);
        if (locked.isEmpty()) {
            return new TeamAdd(scope.gameId(), scope.recorded(), userIds, team.rosterUserIds());
        }
        List<Long> roster = rostersByTeamId(List.of(teamInstanceId)).get(teamInstanceId);
        if (roster == null) {
            throw teamNotFound.get();
        }
        return new TeamAdd(scope.gameId(), locked.get().isRecorded(), userIds, roster);
    }

    private Optional<Game> lockIfStandalone(GameAuthScope scope, Supplier<ResourceNotFoundException> notFound) {
        if (!scope.standalone()) {
            return Optional.empty();
        }
        return Optional.of(gameRepository.findWithLockById(scope.gameId()).orElseThrow(notFound));
    }

    private Map<Long, List<Long>> rostersByTeamId(Collection<Long> teamInstanceIds) {
        if (teamInstanceIds.isEmpty()) {
            return Map.of();
        }
        return rostersOf(teamInstanceRepository.findRosterRowsByIdIn(teamInstanceIds));
    }

    private static Map<Long, List<Long>> rostersOf(List<TeamRosterRow> rows) {
        Map<Long, List<Long>> rosters = new HashMap<>();
        for (TeamRosterRow row : rows) {
            List<Long> roster = rosters.computeIfAbsent(row.getTeamInstanceId(), id -> new ArrayList<>());
            if (row.getUserId() != null) {
                roster.add(row.getUserId());
            }
        }
        return rosters;
    }

    private void admitIndividuals(
            Long gameId, boolean recorded, Collection<Long> userIds, PlaygroundPrincipal principal) {
        if (recorded) {
            refuseOnRecordedSingles(gameId, userIds, principal);
        }
        refuseBlocked(addedBySomeoneElse(userIds, List.of(), principal), principal);
    }

    private void admitToTeams(List<TeamAdd> adds, PlaygroundPrincipal principal) {
        refuseOnRecordedTeams(adds, principal);
        Set<Long> added = new HashSet<>();
        for (TeamAdd add : adds) {
            added.addAll(addedBySomeoneElse(add.userIds(), add.roster(), principal));
        }
        refuseBlocked(added, principal);
    }

    private void refuseOnRecordedSingles(Long gameId, Collection<Long> userIds, PlaygroundPrincipal principal) {
        refuseOtherAccounts(addedBySomeoneElse(userIds, List.of(), principal));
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
        List<TeamAdd> recorded = adds.stream().filter(TeamAdd::recorded).toList();
        Set<Long> others = new HashSet<>();
        Map<Long, Integer> callerAddsByGameId = new HashMap<>();
        for (TeamAdd add : recorded) {
            others.addAll(addedBySomeoneElse(add.userIds(), add.roster(), principal));
            if (add.userIds().contains(principal.id()) && !add.roster().contains(principal.id())) {
                callerAddsByGameId.merge(add.gameId(), 1, Integer::sum);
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
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(
                requests.stream().map(UpdateTeamInstanceRequest::getId).toList());
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> gameIdByTeamId = new HashMap<>();
        for (TeamRosterRow row : rows) {
            gameIdByTeamId.put(row.getTeamInstanceId(), row.getGameId());
        }
        Map<Long, List<Long>> rosterByTeamId = rostersOf(rows);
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
