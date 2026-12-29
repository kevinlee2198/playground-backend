package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateSideRequest;
import com.wilton.playground.core.service.impl.SidePermissions.GameAccess;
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
    private final GameWriteGate gameWriteGate;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final SidePermissions sidePermissions;
    private final FollowService followService;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameMetadataService gameMetadataService;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    UserRosterCommandsImpl(
            GameParticipantService gameParticipantService,
            GameWriteGate gameWriteGate,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            SidePermissions sidePermissions,
            FollowService followService,
            RecordedGameAthletes recordedGameAthletes,
            GameMetadataService gameMetadataService,
            PlaygroundUserRepository playgroundUserRepository) {
        this.gameParticipantService = gameParticipantService;
        this.gameWriteGate = gameWriteGate;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.sidePermissions = sidePermissions;
        this.followService = followService;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameMetadataService = gameMetadataService;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @Override
    @Transactional
    public GameSide createSide(CreateSideRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        sidePermissions.requireOrganizer(PlaygroundResourceAction.CREATE, gameAccess(gameId), principal);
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
        sidePermissions.requireAdding(request.userId(), gameAccess(gameId), principal);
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

    private GameAccess gameAccess(Long gameId) {
        return sidePermissions.beforeTheLock(gameId).orElseThrow(() -> gameNotFound(gameId));
    }

    private LockedGame lockedGame(Long gameId) {
        return gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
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

    private static ResourceNotFoundException gameNotFound(Long id) {
        return new ResourceNotFoundException("game", "id", id);
    }
}
