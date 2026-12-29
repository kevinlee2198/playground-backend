package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateSideRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class UserRosterCommandsImpl implements UserRosterCommands {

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
            PlaygroundUserRepository playgroundUserRepository) {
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
    }

    private record GameAccess(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees) {}

    @Override
    @Transactional
    public GameSide createSide(CreateSideRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        assertMayCreateSide(gameAccess(gameId), principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameSide> created = gameSideRepository.findByGame_IdAndRequestId(gameId, request.requestId());
        if (created.isPresent()) {
            return created.get();
        }
        Set<Long> userIds = request.userIds();
        refuseMissingOrBlocked(userIds, principal);
        refuseSecondSideOrTooMany(locked.game(), userIds);
        if (locked.game().isRecorded()) {
            refuseSelfRemoved(gameId, userIds, principal);
        }
        return joining(locked.game(), () -> gameParticipantService.createSide(locked, request, principal), principal);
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

    private LockedGame lockedGame(Long gameId) {
        return gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private ParticipationRule ruleOf(Game game) {
        return ParticipationRule.of(gameMetadataService.getGameMetadata(game));
    }

    private void refuseSecondSideOrTooMany(Game game, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        if (!gameAthleteRepository.findUserIdsInGame(game.getId(), userIds).isEmpty()) {
            throw new DuplicateException();
        }
        if (!ruleOf(game).allowsTeamOf(userIds.size())) {
            throw new SizeException();
        }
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

    private void assertMayAddAthlete(GameAccess game, Long userId, PlaygroundPrincipal principal) {
        RosterResources.requirePermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                PlaygroundResourceAction.ADD_USER,
                RosterResources.side(game.scope(), game.ownership(), game.invitees(), List.of(), userId));
    }

    private void assertMayCreateSide(GameAccess game, PlaygroundPrincipal principal) {
        RosterResources.requirePermitted(
                permissionService,
                gamePermissionPrincipals.build(principal),
                PlaygroundResourceAction.CREATE,
                RosterResources.side(game.scope(), game.ownership(), game.invitees(), null, null));
    }

    private GameAccess gameAccess(Long gameId) {
        return gameRepository.findAuthRowsByIdIn(List.of(gameId)).stream()
                .findFirst()
                .flatMap(this::gameAccess)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private Optional<GameAccess> gameAccess(GameAuthRow row) {
        GameInvitees invitees = gameInviteeResolver.resolve(row.getId());
        GameOwnership ownership = gameOwnershipResolver.resolve(row.getId());
        return ownership.ownerId() == null
                ? Optional.empty()
                : Optional.of(new GameAccess(GameAuthScope.of(row), ownership, invitees));
    }
}
