package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.exception.PlayerLeftGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamGuestCount;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class UserRosterCommandsImpl implements UserRosterCommands {

    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String BATCH_UPDATE_DENIED =
            "User cannot update all requested team instances. Batch operations require authorization for every item.";
    private static final String USER_ID = "userId";
    private static final String USER_IDS = "userIds";
    private static final String DUPLICATE_PLAYER = "DUPLICATE_PLAYER";
    private static final String SIDE_SIZE = "SIDE_SIZE";
    private static final int SINGLES_SIDES = 2;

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
    private final GameMetadataService gameMetadataService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final SelfJoinAcrossABlock selfJoinAcrossABlock;

    @Autowired
    UserRosterCommandsImpl(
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
            RecordedGamePlayers recordedGamePlayers,
            GameMetadataService gameMetadataService,
            PlaygroundUserRepository playgroundUserRepository,
            SelfJoinAcrossABlock selfJoinAcrossABlock) {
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
        this.gameMetadataService = gameMetadataService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.selfJoinAcrossABlock = selfJoinAcrossABlock;
    }

    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    private record TeamAccess(GameAccess game, List<Long> rosterUserIds) {}

    private record TargetGame(Long id, boolean recorded, Game locked) {}

    private record TeamAdd(
            TargetGame game,
            Long teamInstanceId,
            boolean replacesRoster,
            Collection<Long> userIds,
            Collection<Long> roster) {}

    private record WrittenTeam(Long teamInstanceId, Set<Long> after) {}

    @Override
    @Transactional
    public IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        List<Long> userIds = List.of(request.getUserId());
        assertMayAddIndividuals(game, userIds, principal);
        refuseSelfJoinAcrossABlock(game, userIds, principal);
        TargetGame target = lockedGame(gameId, game.scope());
        admitIndividuals(target, userIds, USER_ID, principal);
        return joining(
                target.recorded() ? Set.of(gameId) : Set.of(),
                () -> gameParticipantService.createIndividualParticipant(request, principal),
                principal);
    }

    @Override
    @Transactional
    public List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividuals(game, userIds, principal);
        refuseSelfJoinAcrossABlock(game, userIds, principal);
        TargetGame target = lockedGame(gameId, game.scope());
        admitIndividuals(target, userIds, USER_IDS, principal);
        return joining(
                target.recorded() ? Set.of(gameId) : Set.of(),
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

    @Override
    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        List<TeamAdd> adds = List.of(createdTeam(lockedGame(gameId, game.scope()), request));
        admitToTeams(adds, USER_IDS, principal);
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.createTeamInstance(request, principal), principal);
    }

    @Override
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
        TargetGame target = lockedGame(gameId, game.scope());
        List<TeamAdd> adds = requests.stream().map(r -> createdTeam(target, r)).toList();
        admitToTeams(adds, USER_IDS, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.createTeamInstances(requests, principal),
                principal);
    }

    @Override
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
                lockedTeamAdd(request.getId(), team, true, request.getUserIds().value()));
        admitToTeams(adds, USER_IDS, principal);
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.updateTeamInstance(request, principal), principal);
    }

    @Override
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.stream().map(UpdateTeamInstanceRequest::getId).distinct().count() < requests.size()) {
            throw new IllegalArgumentException("A batch may name each team instance once");
        }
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
            admitToTeams(adds, USER_IDS, principal);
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
            if (team == null || request.getUserIds().isOmitted()) {
                continue;
            }
            GameAuthScope scope = team.game().scope();
            Game game = lockedGames.get(scope.gameId());
            List<Long> roster = scope.standalone() ? lockedRosters.get(request.getId()) : team.rosterUserIds();
            if (game != null && roster != null) {
                adds.add(new TeamAdd(
                        new TargetGame(scope.gameId(), game.isRecorded(), game),
                        request.getId(),
                        true,
                        Objects.requireNonNullElse(request.getUserIds().value(), Collections.emptySet()),
                        roster));
            }
        }
        return adds;
    }

    @Override
    @Transactional
    public TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, List.of(userId), principal);
        List<TeamAdd> adds = List.of(lockedTeamAdd(teamInstanceId, team, false, List.of(userId)));
        admitToTeams(adds, USER_ID, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal),
                principal);
    }

    @Override
    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        List<TeamAdd> adds = List.of(lockedTeamAdd(
                teamInstanceId, team, false, Objects.requireNonNullElse(userIds, Collections.emptySet())));
        admitToTeams(adds, USER_IDS, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal),
                principal);
    }

    private static Set<Long> recordedGameIds(List<TeamAdd> adds) {
        return adds.stream()
                .map(TeamAdd::game)
                .filter(TargetGame::recorded)
                .map(TargetGame::id)
                .collect(Collectors.toSet());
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
            recordedGamePlayers.added(gameId, joined, principal.id());
        });
        return written;
    }

    private static TeamAdd createdTeam(TargetGame game, CreateTeamInstanceRequest request) {
        return new TeamAdd(
                game, null, true, Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet()), List.of());
    }

    private TargetGame lockedGame(Long gameId, GameAuthScope scope) {
        return lockedGame(scope, () -> new ResourceNotFoundException("game", "id", gameId));
    }

    private TeamAdd lockedTeamAdd(
            Long teamInstanceId, TeamAccess team, boolean replacesRoster, Collection<Long> userIds) {
        Supplier<ResourceNotFoundException> teamNotFound =
                () -> new ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId);
        TargetGame game = lockedGame(team.game().scope(), teamNotFound);
        if (game.locked() == null) {
            return new TeamAdd(game, teamInstanceId, replacesRoster, userIds, team.rosterUserIds());
        }
        List<Long> roster = rostersByTeamId(List.of(teamInstanceId)).get(teamInstanceId);
        if (roster == null) {
            throw teamNotFound.get();
        }
        return new TeamAdd(game, teamInstanceId, replacesRoster, userIds, roster);
    }

    private TargetGame lockedGame(GameAuthScope scope, Supplier<ResourceNotFoundException> notFound) {
        if (!scope.standalone()) {
            return new TargetGame(scope.gameId(), scope.recorded(), null);
        }
        Game game = gameRepository.findWithLockById(scope.gameId()).orElseThrow(notFound);
        return new TargetGame(scope.gameId(), game.isRecorded(), game);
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
            TargetGame game, Collection<Long> userIds, String field, PlaygroundPrincipal principal) {
        refuseMissingOrBlocked(addedBySomeoneElse(userIds, List.of(), principal), Set.of(), principal);
        if (game.recorded()) {
            Set<Long> onIndividualRows = individualParticipantRepository.findUserIdsByGameId(game.id());
            if (userIds.stream().anyMatch(onIndividualRows::contains)) {
                throw new InvalidInputException(field, DUPLICATE_PLAYER);
            }
            if (individualParticipantRepository.countByGame_Id(game.id()) + userIds.size() > SINGLES_SIDES) {
                throw new InvalidInputException(field, SIDE_SIZE);
            }
            refuseSelfRemoved(Map.of(game.id(), Set.copyOf(userIds)), principal);
        }
    }

    private void admitToTeams(List<TeamAdd> adds, String field, PlaygroundPrincipal principal) {
        Set<Long> added = new HashSet<>();
        Set<Long> placedOnRecordedRosters = new HashSet<>();
        for (TeamAdd add : adds) {
            Set<Long> others = addedBySomeoneElse(add.userIds(), add.roster(), principal);
            added.addAll(others);
            if (add.game().recorded() && add.replacesRoster()) {
                placedOnRecordedRosters.addAll(others);
            }
        }
        refuseMissingOrBlocked(added, placedOnRecordedRosters, principal);
        Map<Long, List<TeamAdd>> recordedAddsByGameId = adds.stream()
                .filter(add -> add.game().recorded())
                .collect(Collectors.groupingBy(add -> add.game().id(), TreeMap::new, Collectors.toList()));
        Map<Long, Set<Long>> newcomersByGameId = new TreeMap<>();
        recordedAddsByGameId.forEach(
                (gameId, gameAdds) -> newcomersByGameId.put(gameId, admitToRecordedTeams(gameId, gameAdds, field)));
        refuseSelfRemoved(newcomersByGameId, principal);
    }

    private Set<Long> admitToRecordedTeams(Long gameId, List<TeamAdd> gameAdds, String field) {
        Map<Long, List<Long>> current = rostersOf(teamInstanceRepository.findRosterRowsByGameId(gameId));
        Map<Long, Set<Long>> finalRosters = new HashMap<>();
        current.forEach((teamInstanceId, roster) -> finalRosters.put(teamInstanceId, new HashSet<>(roster)));
        List<WrittenTeam> written = new ArrayList<>();
        List<Set<Long>> rosters = new ArrayList<>();
        Set<Long> newcomers = new HashSet<>();
        for (TeamAdd add : gameAdds) {
            if (add.teamInstanceId() == null) {
                Set<Long> created = new HashSet<>(add.userIds());
                written.add(new WrittenTeam(null, created));
                rosters.add(created);
                newcomers.addAll(created);
                continue;
            }
            Set<Long> after = finalRosters.computeIfAbsent(add.teamInstanceId(), id -> new HashSet<>());
            if (add.replacesRoster()) {
                after.clear();
            }
            after.addAll(add.userIds());
            written.add(new WrittenTeam(add.teamInstanceId(), after));
            List<Long> before = current.getOrDefault(add.teamInstanceId(), List.of());
            add.userIds().stream().filter(userId -> !before.contains(userId)).forEach(newcomers::add);
        }
        rosters.addAll(finalRosters.values());

        Map<Long, Integer> sidesPerAccount = new HashMap<>();
        rosters.forEach(roster -> roster.forEach(userId -> sidesPerAccount.merge(userId, 1, Integer::sum)));
        Set<Long> onIndividualRows = individualParticipantRepository.findUserIdsByGameId(gameId);
        if (newcomers.stream()
                .anyMatch(userId -> sidesPerAccount.get(userId) > 1 || onIndividualRows.contains(userId))) {
            throw new InvalidInputException(field, DUPLICATE_PLAYER);
        }

        Game locked = gameAdds.getFirst().game().locked();
        Integer maxTeamSize = locked == null
                ? null
                : gameMetadataService.getGameMetadata(locked).getMaxTeamSize();
        if (maxTeamSize != null) {
            Map<Long, Long> guestCounts = new HashMap<>();
            for (TeamGuestCount count : teamInstanceRepository.findGuestCountsByGameId(gameId)) {
                guestCounts.put(count.getTeamInstanceId(), count.getGuestCount());
            }
            for (WrittenTeam team : written) {
                if (team.after().size() + guestCounts.getOrDefault(team.teamInstanceId(), 0L) > maxTeamSize) {
                    throw new InvalidInputException(field, SIDE_SIZE);
                }
            }
        }
        return newcomers;
    }

    private void refuseSelfRemoved(Map<Long, Set<Long>> newcomersByGameId, PlaygroundPrincipal principal) {
        Set<Long> refused = new HashSet<>();
        newcomersByGameId.forEach((gameId, newcomers) -> {
            Set<Long> others = new HashSet<>(newcomers);
            others.remove(principal.id());
            refused.addAll(recordedGamePlayers.selfRemoved(gameId, others));
        });
        if (!refused.isEmpty()) {
            throw new PlayerLeftGameException(refused);
        }
    }

    private void refuseMissingOrBlocked(Set<Long> added, Set<Long> mustExist, PlaygroundPrincipal principal) {
        if (added.isEmpty()) {
            return;
        }
        Set<Long> refused = new HashSet<>(mustExist);
        if (!mustExist.isEmpty()) {
            refused.removeAll(playgroundUserRepository.findIdsByIdIn(mustExist));
        }
        refused.addAll(followService.blockedAmong(added, Set.of(principal.id())));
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

    private void refuseSelfJoinAcrossABlock(GameAccess game, Collection<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.contains(principal.id())) {
            selfJoinAcrossABlock.refuse(
                    game.scope(),
                    game.ownership(),
                    principal.id(),
                    denied(PlaygroundResourceAction.CREATE, INDIVIDUAL_PARTICIPANT));
        }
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
        authorize(kind, action, checks, denied(action, kind), principal);
    }

    private static String denied(PlaygroundResourceAction action, String kind) {
        return "User cannot " + action + " on " + kind;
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
