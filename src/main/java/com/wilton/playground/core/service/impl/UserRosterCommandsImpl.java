package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamGuestCount;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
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
    private final GameActions gameActions;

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
            GameActions gameActions) {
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
        this.gameActions = gameActions;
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
        Long gameId = request.getGameId();
        Long userId = request.getUserId();
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividual(game, userId, principal);
        Game locked = lockedGame(gameId);
        refuseMissingOrBlocked(List.of(userId), principal);
        Optional<IndividualParticipant> there = individualParticipantRepository.findByGame_IdAndUserId(gameId, userId);
        if (there.isPresent()) {
            return there.get();
        }
        admitIndividual(locked, userId, principal);
        return joining(
                locked.isRecorded() ? Set.of(gameId) : Set.of(),
                () -> gameParticipantService.createIndividualParticipant(request, principal),
                principal);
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
            throw new InvalidRequestException();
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
        assertMayAddUser(teamInstanceId, team, userId, principal);
        Long gameId = team.game().scope().gameId();
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> teamNotFound(teamInstanceId));
        TeamAdd add = lockedTeamAdd(game, teamInstanceId, userId);
        if (add.newcomers().contains(principal.id()) && playsIn(game, principal.id())) {
            parentLock.requireCovers(game);
            gameActions.require(
                    Set.of(GameQuestion.ofGame(gameId, Action.ADD_PARTICIPANTS)), game, parentLock, principal);
        }
        List<TeamAdd> adds = List.of(add);
        admitToTeams(adds, principal);
        return joining(
                recordedGameIds(adds),
                () -> gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal),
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
        gameWriteGate.lockParentsOf(List.of(gameId));
        return gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private boolean playsIn(Game game, Long userId) {
        return !teamInstanceRepository
                .findUserIdsInGame(game.getId(), Set.of(userId))
                .isEmpty();
    }

    private TeamAdd lockedTeamAdd(Game game, Long teamInstanceId, Long userId) {
        teamInstanceRepository.findWithLockById(teamInstanceId);
        List<Long> roster = rostersByTeamId(List.of(teamInstanceId)).get(teamInstanceId);
        if (roster == null) {
            throw teamNotFound(teamInstanceId);
        }
        return new TeamAdd(game, teamInstanceId, false, List.of(userId), roster);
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

    private void admitIndividual(Game game, Long newcomer, PlaygroundPrincipal principal) {
        if (game.isRecorded()) {
            if (individualParticipantRepository.countByGame_Id(game.getId()) >= SINGLES_SIDES) {
                throw new FullException();
            }
            refuseSelfRemoved(game.getId(), Set.of(newcomer), principal);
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
            throw new DuplicateException();
        }

        ParticipationRule rule = ParticipationRule.of(gameMetadataService.getGameMetadata(game));
        if (rule.maxTeamSize() != null) {
            Map<Long, Long> guestCounts = game.isRecorded() ? guestCountsOf(gameId) : new HashMap<>();
            for (TeamAdd add : gameAdds) {
                long size = add.rosterAfter().size() + guestCounts.getOrDefault(add.teamInstanceId(), 0L);
                if (!rule.allowsTeamOf(size) && !add.newcomers().isEmpty()) {
                    throw add.replacesRoster() ? new SizeException() : new FullException();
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
            throw new WrongStateException();
        }
    }

    private void refuseMissingOrBlocked(Collection<Long> userIds, PlaygroundPrincipal principal) {
        Set<Long> others = withoutCaller(userIds, principal);
        if (others.isEmpty()) {
            return;
        }
        if (!playgroundUserRepository.findIdsByIdIn(others).containsAll(others)
                || !followService.blockedAmong(others, Set.of(principal.id())).isEmpty()) {
            throw new ResourceNotFoundException("user", "id", others);
        }
    }

    private static Set<Long> withoutCaller(Collection<Long> userIds, PlaygroundPrincipal principal) {
        Set<Long> others = new HashSet<>(userIds);
        others.remove(principal.id());
        return others;
    }

    private void assertMayAddIndividual(GameAccess game, Long userId, PlaygroundPrincipal principal) {
        authorize(
                INDIVIDUAL_PARTICIPANT,
                PlaygroundResourceAction.CREATE,
                List.of(new RosterCheck(
                        null,
                        RosterResources.individualParticipant(
                                game.scope(), game.ownership(), game.invitees(), userId))),
                principal);
    }

    private void assertMayCreateTeam(GameAccess game, PlaygroundPrincipal principal) {
        authorize(
                TEAM_INSTANCE, PlaygroundResourceAction.CREATE, List.of(teamCheckWithoutRoster(null, game)), principal);
    }

    private void assertMayAddUser(Long teamInstanceId, TeamAccess team, Long userId, PlaygroundPrincipal principal) {
        GameAccess game = team.game();
        authorize(
                TEAM_INSTANCE,
                PlaygroundResourceAction.ADD_USER,
                RosterResources.teamInstancePerTarget(
                        teamInstanceId,
                        game.scope(),
                        game.ownership(),
                        game.invitees(),
                        team.rosterUserIds(),
                        List.of(userId)),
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
