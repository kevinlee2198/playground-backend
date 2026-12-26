package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.FullException;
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
import com.wilton.playground.core.service.impl.RosterResources.RosterCheck;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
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
        return joining(locked, () -> gameParticipantService.createIndividualParticipant(request, principal), principal);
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
        admitToTeam(createdTeam(locked, request), principal);
        return joining(locked, () -> gameParticipantService.createTeamInstance(request, principal), principal);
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
        admitToTeam(add, principal);
        return joining(
                game, () -> gameParticipantService.addUserToTeamInstance(teamInstanceId, userId, principal), principal);
    }

    private <T> T joining(Game game, Supplier<T> write, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return write.get();
        }
        Long gameId = game.getId();
        Set<Long> before = recordedGamePlayers.accountsOn(gameId);
        T written = write.get();
        teamInstanceRepository.flush();
        Set<Long> joined = new HashSet<>(recordedGamePlayers.accountsOn(gameId));
        joined.removeAll(before);
        if (joined.contains(principal.id())) {
            recordedGamePlayers.rejoined(gameId, principal.id());
        }
        recordedGamePlayers.added(gameId, joined, principal.id());
        return written;
    }

    private static TeamAdd createdTeam(Game game, CreateTeamInstanceRequest request) {
        return new TeamAdd(
                game, null, Objects.requireNonNullElse(request.getUserIds(), Collections.emptySet()), List.of());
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
        List<Long> roster = rostersOf(teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId)))
                .get(teamInstanceId);
        if (roster == null) {
            throw teamNotFound(teamInstanceId);
        }
        return new TeamAdd(game, teamInstanceId, List.of(userId), roster);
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
        Set<Long> playersElsewhere = new HashSet<>(individualParticipantRepository.findUserIdsByGameId(game.getId()));
        rostersOf(teamInstanceRepository.findRosterRowsByGameId(game.getId())).forEach((teamInstanceId, roster) -> {
            if (!teamInstanceId.equals(add.teamInstanceId())) {
                playersElsewhere.addAll(roster);
            }
        });
        if (!Collections.disjoint(newcomers, playersElsewhere)) {
            throw new DuplicateException();
        }

        ParticipationRule rule = ParticipationRule.of(gameMetadataService.getGameMetadata(game));
        if (rule.maxTeamSize() != null && !newcomers.isEmpty()) {
            long guests = game.isRecorded() ? guestCount(game.getId(), add.teamInstanceId()) : 0;
            if (!rule.allowsTeamOf(add.roster().size() + newcomers.size() + guests)) {
                throw add.isNewTeam() ? new SizeException() : new FullException();
            }
        }
    }

    private long guestCount(Long gameId, Long teamInstanceId) {
        return teamInstanceRepository.findGuestCountsByGameId(gameId).stream()
                .filter(count -> count.getTeamInstanceId().equals(teamInstanceId))
                .mapToLong(TeamGuestCount::getGuestCount)
                .sum();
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
                TEAM_INSTANCE,
                PlaygroundResourceAction.CREATE,
                List.of(new RosterCheck(
                        null,
                        RosterResources.teamInstance(game.scope(), game.ownership(), game.invitees(), null, null))),
                principal);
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
        RosterResources.assertAllPermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                kind,
                action,
                checks,
                "User cannot " + action + " on " + kind);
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
