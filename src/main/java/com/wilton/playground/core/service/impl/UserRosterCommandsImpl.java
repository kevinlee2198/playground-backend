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
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideRosterRow;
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
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class UserRosterCommandsImpl implements UserRosterCommands {

    private static final String TEAM_INSTANCE = "team-instance";

    private final GameParticipantService gameParticipantService;
    private final GameRepository gameRepository;
    private final GameWriteGate gameWriteGate;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;
    private final FollowService followService;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameMetadataService gameMetadataService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameActions gameActions;

    @Autowired
    UserRosterCommandsImpl(
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            FollowService followService,
            RecordedGameAthletes recordedGameAthletes,
            GameMetadataService gameMetadataService,
            PlaygroundUserRepository playgroundUserRepository,
            GameActions gameActions) {
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.followService = followService;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameMetadataService = gameMetadataService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameActions = gameActions;
    }

    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    private record TeamAccess(GameAccess game, List<Long> rosterUserIds) {}

    private record TeamAdd(Game game, Long teamInstanceId, Collection<Long> userIds, Collection<Long> roster) {

        private boolean isNewTeam() {
            return teamInstanceId == null;
        }

        private Set<Long> newcomers() {
            Set<Long> newcomers = new HashSet<>(userIds);
            newcomers.removeAll(roster);
            return newcomers;
        }
    }

    @Override
    @Transactional
    public GameSide addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        Long userId = request.getUserId();
        GameAccess game = gameAccess(gameId);
        assertMayAddIndividual(game, userId, principal);
        LockedGame locked = lockedGame(gameId);
        refuseMissingOrBlocked(List.of(userId), principal);
        if (!ruleOf(locked.game()).isSingles()) {
            throw new InvalidRequestException();
        }
        Optional<GameSide> there = gameSideRepository.findSideOfUser(gameId, userId);
        if (there.isPresent()) {
            return there.get();
        }
        admitIndividual(locked.game(), userId, principal);
        return joining(
                locked.game(),
                () -> gameParticipantService.createIndividualParticipant(locked, userId, principal),
                principal);
    }

    @Override
    @Transactional
    public GameSide createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.getGameId();
        GameAccess game = gameAccess(gameId);
        assertMayCreateTeam(game, principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameSide> created = gameSideRepository.findByGame_IdAndRequestId(gameId, request.getRequestId());
        if (created.isPresent()) {
            return created.get();
        }
        admitToTeam(createdTeam(locked.game(), request), principal);
        return joining(
                locked.game(), () -> gameParticipantService.createTeamInstance(locked, request, principal), principal);
    }

    @Override
    @Transactional
    public GameSide addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal) {
        TeamAccess team = teamAccess(teamInstanceId);
        assertMayAddUser(teamInstanceId, team, userId, principal);
        Long gameId = team.game().scope().gameId();
        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> teamNotFound(teamInstanceId));
        Game game = locked.game();
        TeamAdd add = lockedTeamAdd(game, teamInstanceId, userId);
        if (add.newcomers().contains(principal.id()) && playsIn(game, principal.id())) {
            gameActions.require(Set.of(GameQuestion.ofGame(gameId, Action.ADD_PARTICIPANTS)), locked, principal);
        }
        admitToTeam(add, principal);
        return joining(
                game, () -> gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal), principal);
    }

    @Override
    @Transactional
    public GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        assertMayAddAthlete(gameAccess(gameId), request.userId(), principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameSide> added = gameSideRepository.findSideOfAthleteAddedWith(gameId, request.requestId());
        if (added.isPresent()) {
            return added.get();
        }
        boolean singles = ruleOf(locked.game()).isSingles();
        if (singles != (request.sideId() == null)) {
            throw new InvalidRequestException();
        }
        if (request.userId() != null) {
            refuseMissingOrBlocked(List.of(request.userId()), principal);
            Optional<GameSide> there = gameSideRepository
                    .findSideOfUser(gameId, request.userId())
                    .filter(side -> singles || side.getId().equals(request.sideId()));
            if (there.isPresent()) {
                return there.get();
            }
            if (locked.game().isRecorded()) {
                refuseSelfRemoved(gameId, Set.of(request.userId()), principal);
            }
        }
        return joining(locked.game(), () -> gameParticipantService.addAthlete(locked, request, principal), principal);
    }

    private <T> T joining(Game game, Supplier<T> write, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return write.get();
        }
        Long gameId = game.getId();
        Set<Long> before = gameAthleteRepository.findUserIdsByGameId(gameId);
        T written = write.get();
        gameSideRepository.flush();
        Set<Long> joined = new HashSet<>(gameAthleteRepository.findUserIdsByGameId(gameId));
        joined.removeAll(before);
        if (joined.contains(principal.id())) {
            recordedGameAthletes.rejoined(gameId, principal.id());
        }
        recordedGameAthletes.added(gameId, joined, principal.id());
        return written;
    }

    private static TeamAdd createdTeam(Game game, CreateTeamInstanceRequest request) {
        return new TeamAdd(
                game, null, Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet()), List.of());
    }

    private LockedGame lockedGame(Long gameId) {
        return gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private boolean playsIn(Game game, Long userId) {
        return gameSideRepository.findSideOfUser(game.getId(), userId).isPresent();
    }

    private ParticipationRule ruleOf(Game game) {
        return ParticipationRule.of(gameMetadataService.getGameMetadata(game));
    }

    private TeamAdd lockedTeamAdd(Game game, Long teamInstanceId, Long userId) {
        if (ruleOf(game).isSingles()) {
            throw teamNotFound(teamInstanceId);
        }
        gameSideRepository.findWithLockById(teamInstanceId);
        List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        if (rows.isEmpty()) {
            throw teamNotFound(teamInstanceId);
        }
        return new TeamAdd(game, teamInstanceId, List.of(userId), userIdsIn(rows));
    }

    private static List<Long> userIdsIn(List<SideRosterRow> rows) {
        return rows.stream()
                .map(SideRosterRow::getUserId)
                .filter(Objects::nonNull)
                .toList();
    }

    private void admitIndividual(Game game, Long newcomer, PlaygroundPrincipal principal) {
        if (!ParticipationRule.allowsSidesOf(gameSideRepository.countByGame_Id(game.getId()) + 1)) {
            throw new FullException();
        }
        if (game.isRecorded()) {
            refuseSelfRemoved(game.getId(), Set.of(newcomer), principal);
        }
    }

    private void admitToTeam(TeamAdd add, PlaygroundPrincipal principal) {
        refuseMissingOrBlocked(add.userIds(), principal);
        refuseSecondTeamOrTooMany(add);
        if (add.game().isRecorded()) {
            refuseSelfRemoved(add.game().getId(), add.newcomers(), principal);
        }
    }

    private void refuseSecondTeamOrTooMany(TeamAdd add) {
        Game game = add.game();
        Set<Long> newcomers = add.newcomers();
        List<SideRosterRow> players = gameSideRepository.findRosterRowsByGameId(game.getId());
        if (!Collections.disjoint(newcomers, userIdsIn(players))) {
            throw new DuplicateException();
        }

        ParticipationRule rule = ruleOf(game);
        if (rule.maxTeamSize() != null && !newcomers.isEmpty()) {
            long guests = game.isRecorded() ? guestCount(players, add.teamInstanceId()) : 0;
            if (!rule.allowsTeamOf(add.roster().size() + newcomers.size() + guests)) {
                throw add.isNewTeam() ? new SizeException() : new FullException();
            }
        }
    }

    private static long guestCount(List<SideRosterRow> players, Long teamInstanceId) {
        return players.stream()
                .filter(player -> player.getSideId().equals(teamInstanceId))
                .filter(player -> player.getPlayerId() != null && player.getUserId() == null)
                .count();
    }

    private void refuseSelfRemoved(Long gameId, Set<Long> newcomers, PlaygroundPrincipal principal) {
        if (!recordedGameAthletes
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
                PlaygroundResourceAction.ADD_USER,
                RosterResources.sidePerTarget(
                        null, game.scope(), game.ownership(), game.invitees(), List.of(), List.of(userId)),
                principal);
    }

    private void assertMayAddAthlete(GameAccess game, Long userId, PlaygroundPrincipal principal) {
        authorize(
                PlaygroundResourceAction.ADD_USER,
                List.of(new RosterCheck(
                        null,
                        RosterResources.side(game.scope(), game.ownership(), game.invitees(), List.of(), userId))),
                principal);
    }

    private void assertMayCreateTeam(GameAccess game, PlaygroundPrincipal principal) {
        authorize(
                PlaygroundResourceAction.CREATE,
                List.of(new RosterCheck(
                        null, RosterResources.side(game.scope(), game.ownership(), game.invitees(), null, null))),
                principal);
    }

    private void assertMayAddUser(Long teamInstanceId, TeamAccess team, Long userId, PlaygroundPrincipal principal) {
        GameAccess game = team.game();
        authorize(
                PlaygroundResourceAction.ADD_USER,
                RosterResources.sidePerTarget(
                        teamInstanceId,
                        game.scope(),
                        game.ownership(),
                        game.invitees(),
                        team.rosterUserIds(),
                        List.of(userId)),
                principal);
    }

    private void authorize(PlaygroundResourceAction action, List<RosterCheck> checks, PlaygroundPrincipal principal) {
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                RosterResources.GAME_SIDE,
                action,
                checks,
                "User cannot " + action + " on " + RosterResources.GAME_SIDE);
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
        List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(teamInstanceId));
        GameAccess game = rows.stream()
                .findFirst()
                .flatMap(row -> findGameAccess(row.getGameId()))
                .orElseThrow(() -> teamNotFound(teamInstanceId));
        return new TeamAccess(game, userIdsIn(rows));
    }
}
