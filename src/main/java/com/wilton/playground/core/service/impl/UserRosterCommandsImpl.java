package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeExceededException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.exception.ParticipantBatchException;
import com.wilton.playground.core.exception.PlayerAlreadyInGameException;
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
import java.util.LinkedHashSet;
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

    private record TeamAdd(
            Game game, Long teamInstanceId, boolean replacesRoster, Collection<Long> userIds, Collection<Long> roster) {

        private Set<Long> newcomers() {
            Set<Long> newcomers = new HashSet<>(userIds);
            newcomers.removeAll(roster);
            return newcomers;
        }

        private Collection<Long> mustBeAddable() {
            return replacesRoster ? newcomers() : userIds;
        }

        private Set<Long> rosterAfter() {
            Set<Long> after = new HashSet<>(userIds);
            if (!replacesRoster) {
                after.addAll(roster);
            }
            return after;
        }
    }

    @Override
    @Transactional
    public IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        return addIndividuals(request.getGameId(), List.of(request.getUserId()), principal)
                .getFirst();
    }

    @Override
    @Transactional
    public List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        return addIndividuals(gameId, List.copyOf(userIds), principal);
    }

    private List<IndividualParticipant> addIndividuals(Long gameId, List<Long> userIds, PlaygroundPrincipal principal) {
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividuals(game, userIds, principal);
        refuseSelfJoinAcrossABlock(game, userIds, principal);
        Game locked = lockedGame(gameId);
        refuseMissingOrBlocked(userIds, principal);
        Map<Long, IndividualParticipant> participants = new HashMap<>();
        for (IndividualParticipant there : individualParticipantRepository.findByGame_IdAndUserIdIn(gameId, userIds)) {
            participants.put(there.getUserId(), there);
        }
        Set<Long> missing = new LinkedHashSet<>(userIds);
        missing.removeAll(participants.keySet());
        if (!missing.isEmpty()) {
            admitIndividuals(locked, missing, principal);
            joining(
                    locked.isRecorded() ? Set.of(gameId) : Set.of(),
                    () -> {
                        for (Long userId : missing) {
                            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
                            request.setGameId(gameId);
                            request.setUserId(userId);
                            participants.put(
                                    userId, gameParticipantService.createIndividualParticipant(request, principal));
                        }
                        return participants;
                    },
                    principal);
        }
        return userIds.stream().map(participants::get).toList();
    }

    @Override
    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        Game locked = lockedGame(gameId);
        Optional<TeamInstance> created =
                teamInstanceRepository.findByGame_IdAndRequestId(gameId, request.getRequestId());
        if (created.isPresent()) {
            return created.get();
        }
        List<TeamAdd> adds = List.of(createdTeam(locked, request));
        admitToTeams(adds, principal);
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
            throw new ParticipantBatchException();
        }
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        Game locked = lockedGame(gameId);
        List<TeamAdd> adds = requests.stream().map(r -> createdTeam(locked, r)).toList();
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.createTeamInstances(requests, principal),
                principal);
    }

    @Override
    @Transactional
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(request.getId());
        authorize(
                TEAM_INSTANCE,
                PlaygroundResourceAction.UPDATE,
                List.of(teamCheckWithoutRoster(request.getId(), team.game())),
                principal);
        if (!request.getUserIds().isPresent()) {
            return gameParticipantService.updateTeamInstance(request, principal);
        }
        List<TeamAdd> adds = lockedTeamAdds(List.of(request), Map.of(request.getId(), team));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds), () -> gameParticipantService.updateTeamInstance(request, principal), principal);
    }

    @Override
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        if (requests.stream().map(UpdateTeamInstanceRequest::getId).distinct().count() < requests.size()) {
            throw new ParticipantBatchException();
        }
        if (requests.isEmpty()) {
            return gameParticipantService.updateTeamInstances(requests, principal);
        }
        Map<Long, TeamAccess> teams = existingTeams(requests);
        if (!teams.isEmpty()) {
            List<RosterCheck> checks = teams.entrySet().stream()
                    .map(team -> teamCheckWithoutRoster(
                            team.getKey(), team.getValue().game()))
                    .toList();
            authorize(TEAM_INSTANCE, PlaygroundResourceAction.UPDATE, checks, BATCH_UPDATE_DENIED, principal);
        }
        for (UpdateTeamInstanceRequest request : requests) {
            if (!teams.containsKey(request.getId())) {
                throw teamNotFound(request.getId());
            }
        }
        List<TeamAdd> adds = List.of();
        if (requests.stream().anyMatch(r -> r.getUserIds().isPresent())) {
            adds = lockedTeamAdds(requests, teams);
            admitToTeams(adds, principal);
        }
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.updateTeamInstances(requests, principal),
                principal);
    }

    private List<TeamAdd> lockedTeamAdds(List<UpdateTeamInstanceRequest> requests, Map<Long, TeamAccess> teams) {
        Set<Long> gameIds = teams.values().stream()
                .map(team -> team.game().scope().gameId())
                .collect(Collectors.toSet());
        gameWriteGate.lockParentsOf(gameIds);
        Map<Long, Game> lockedGames = new HashMap<>();
        gameRepository.findWithLockByIdInOrderByIdAsc(gameIds).forEach(game -> lockedGames.put(game.getId(), game));
        teamInstanceRepository.findWithLockByIdInOrderByIdAsc(teams.keySet());
        Map<Long, List<Long>> lockedRosters = rostersByTeamId(teams.keySet());
        List<TeamAdd> adds = new ArrayList<>();
        for (UpdateTeamInstanceRequest request : requests) {
            if (request.getUserIds().isOmitted()) {
                continue;
            }
            Long gameId = teams.get(request.getId()).game().scope().gameId();
            Game game = lockedGames.get(gameId);
            List<Long> roster = lockedRosters.get(request.getId());
            if (game == null || roster == null) {
                throw teamNotFound(request.getId());
            }
            adds.add(new TeamAdd(
                    game,
                    request.getId(),
                    true,
                    Objects.requireNonNullElse(request.getUserIds().value(), Collections.emptySet()),
                    roster));
        }
        return adds;
    }

    @Override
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

    @Override
    @Transactional
    public TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUsers(teamInstanceId, team, userIds, principal);
        List<TeamAdd> adds = List.of(
                lockedTeamAdd(teamInstanceId, team, Objects.requireNonNullElse(userIds, Collections.emptySet())));
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUsersToTeamInstance(teamInstanceId, userIds, principal),
                principal);
    }

    private static Set<Long> recordedGameIds(List<TeamAdd> adds) {
        return adds.stream()
                .map(TeamAdd::game)
                .filter(Game::isRecorded)
                .map(Game::getId)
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

    private static TeamAdd createdTeam(Game game, CreateTeamInstanceRequest request) {
        return new TeamAdd(
                game, null, true, Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet()), List.of());
    }

    private Game lockedGame(Long gameId) {
        return lockedGame(gameId, () -> new ResourceNotFoundException("game", "id", gameId));
    }

    private TeamAdd lockedTeamAdd(Long teamInstanceId, TeamAccess team, Collection<Long> userIds) {
        Game game = lockedGame(team.game().scope().gameId(), () -> teamNotFound(teamInstanceId));
        teamInstanceRepository.findWithLockById(teamInstanceId);
        List<Long> roster = rostersByTeamId(List.of(teamInstanceId)).get(teamInstanceId);
        if (roster == null) {
            throw teamNotFound(teamInstanceId);
        }
        return new TeamAdd(game, teamInstanceId, false, userIds, roster);
    }

    private Game lockedGame(Long gameId, Supplier<ResourceNotFoundException> notFound) {
        gameWriteGate.lockParentsOf(List.of(gameId));
        return gameRepository.findWithLockById(gameId).orElseThrow(notFound);
    }

    private Map<Long, List<Long>> rostersByTeamId(Collection<Long> teamInstanceIds) {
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

    private void admitIndividuals(Game game, Set<Long> newcomers, PlaygroundPrincipal principal) {
        if (game.isRecorded()) {
            if (individualParticipantRepository.countByGame_Id(game.getId()) + newcomers.size() > SINGLES_SIDES) {
                throw new FullException();
            }
            refuseSelfRemoved(game.getId(), newcomers, principal);
        }
    }

    private void admitToTeams(List<TeamAdd> adds, PlaygroundPrincipal principal) {
        refuseMissingOrBlocked(
                adds.stream().flatMap(add -> add.mustBeAddable().stream()).toList(), principal);
        Map<Long, List<TeamAdd>> addsByGameId = adds.stream()
                .collect(Collectors.groupingBy(add -> add.game().getId(), TreeMap::new, Collectors.toList()));
        addsByGameId.values().forEach(this::refuseSecondTeamOrTooMany);
        addsByGameId.forEach((gameId, gameAdds) -> {
            if (gameAdds.getFirst().game().isRecorded()) {
                refuseSelfRemoved(gameId, newcomersOf(gameAdds), principal);
            }
        });
    }

    private static Set<Long> newcomersOf(List<TeamAdd> adds) {
        return adds.stream().flatMap(add -> add.newcomers().stream()).collect(Collectors.toSet());
    }

    private void refuseSecondTeamOrTooMany(List<TeamAdd> gameAdds) {
        Game game = gameAdds.getFirst().game();
        Long gameId = game.getId();
        Map<Long, List<Long>> untouchedRosters = rostersOf(teamInstanceRepository.findRosterRowsByGameId(gameId));
        gameAdds.forEach(add -> untouchedRosters.remove(add.teamInstanceId()));
        List<Collection<Long>> finalRosters = new ArrayList<>(untouchedRosters.values());
        gameAdds.forEach(add -> finalRosters.add(add.rosterAfter()));

        Map<Long, Integer> sidesPerAccount = new HashMap<>();
        finalRosters.forEach(roster -> roster.forEach(userId -> sidesPerAccount.merge(userId, 1, Integer::sum)));
        Set<Long> onIndividualRows = individualParticipantRepository.findUserIdsByGameId(gameId);
        if (newcomersOf(gameAdds).stream()
                .anyMatch(userId -> sidesPerAccount.get(userId) > 1 || onIndividualRows.contains(userId))) {
            throw new PlayerAlreadyInGameException();
        }

        Integer maxTeamSize = gameMetadataService.getGameMetadata(game).getMaxTeamSize();
        if (maxTeamSize != null) {
            Map<Long, Long> guestCounts = game.isRecorded() ? guestCountsOf(gameId) : new HashMap<>();
            for (TeamAdd add : gameAdds) {
                long size = add.rosterAfter().size() + guestCounts.getOrDefault(add.teamInstanceId(), 0L);
                if (size > maxTeamSize && !add.newcomers().isEmpty()) {
                    throw add.replacesRoster() ? new SizeExceededException() : new FullException();
                }
            }
        }
    }

    private Map<Long, Long> guestCountsOf(Long gameId) {
        Map<Long, Long> guestCounts = new HashMap<>();
        for (TeamGuestCount count : teamInstanceRepository.findGuestCountsByGameId(gameId)) {
            guestCounts.put(count.getTeamInstanceId(), count.getGuestCount());
        }
        return guestCounts;
    }

    private void refuseSelfRemoved(Long gameId, Set<Long> newcomers, PlaygroundPrincipal principal) {
        if (!recordedGamePlayers
                .selfRemoved(gameId, withoutCaller(newcomers, principal))
                .isEmpty()) {
            throw new PlayerLeftGameException();
        }
    }

    private void refuseMissingOrBlocked(Collection<Long> userIds, PlaygroundPrincipal principal) {
        Set<Long> others = withoutCaller(userIds, principal);
        if (others.isEmpty()) {
            return;
        }
        Set<Long> refused = new HashSet<>(others);
        refused.removeAll(playgroundUserRepository.findIdsByIdIn(others));
        refused.addAll(followService.blockedAmong(others, Set.of(principal.id())));
        if (!refused.isEmpty()) {
            throw new PlayerNotAddableException(refused);
        }
    }

    private static Set<Long> withoutCaller(Collection<Long> userIds, PlaygroundPrincipal principal) {
        Set<Long> others = new HashSet<>(userIds);
        others.remove(principal.id());
        return others;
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
        Map<Long, Long> gameIdByTeamId = new HashMap<>();
        for (TeamRosterRow row : rows) {
            gameIdByTeamId.put(row.getTeamInstanceId(), row.getGameId());
        }
        Map<Long, List<Long>> rosterByTeamId = rostersOf(rows);
        Map<Long, GameAccess> gamesById = new HashMap<>();
        for (GameAuthRow row : gameRepository.findAuthRowsByIdIn(new HashSet<>(gameIdByTeamId.values()))) {
            gameAccess(row).ifPresent(game -> gamesById.put(row.getId(), game));
        }
        Map<Long, TeamAccess> teams = new LinkedHashMap<>();
        for (UpdateTeamInstanceRequest request : requests) {
            GameAccess game = gamesById.get(gameIdByTeamId.get(request.getId()));
            if (game != null) {
                teams.put(request.getId(), new TeamAccess(game, rosterByTeamId.get(request.getId())));
            }
        }
        return teams;
    }

    private static ResourceNotFoundException teamNotFound(Long teamInstanceId) {
        return new ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId);
    }

    private GameAccess gameAccess(Long gameId) {
        return findGameAccess(gameId).orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private Optional<GameAccess> findGameAccess(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .flatMap(this::gameAccess);
    }

    private Optional<GameAccess> gameAccess(GameAuthRow row) {
        GameInvitees invitees = gameInviteeResolver.resolve(row.getId());
        GameOwnership ownership = gameOwnershipResolver.resolve(row.getId());
        return ownership.ownerId() == null
                ? Optional.empty()
                : Optional.of(new GameAccess(GameAuthScope.of(row), ownership, invitees));
    }

    private TeamAccess teamAccess(Long teamInstanceId) {
        List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        GameAccess game = rows.stream()
                .findFirst()
                .flatMap(row -> findGameAccess(row.getGameId()))
                .orElseThrow(() -> teamNotFound(teamInstanceId));
        List<Long> rosterUserIds = rows.stream()
                .map(TeamRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
        return new TeamAccess(game, rosterUserIds);
    }
}
