package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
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

    private final GameSideService gameSideService;
    private final GameWriteGate gameWriteGate;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final SidePermissions sidePermissions;
    private final FollowService followService;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameSides gameSides;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameAnswers gameAnswers;
    private final GameActions gameActions;

    @Autowired
    UserRosterCommandsImpl(
            GameSideService gameSideService,
            GameWriteGate gameWriteGate,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            SidePermissions sidePermissions,
            FollowService followService,
            RecordedGameAthletes recordedGameAthletes,
            GameSides gameSides,
            PlaygroundUserRepository playgroundUserRepository,
            GameAnswers gameAnswers,
            GameActions gameActions) {
        this.gameSideService = gameSideService;
        this.gameWriteGate = gameWriteGate;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.sidePermissions = sidePermissions;
        this.followService = followService;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameSides = gameSides;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameAnswers = gameAnswers;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional
    public GameSide addSide(AddSideRequest request, PlaygroundPrincipal principal) {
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
        refuseSelfRemoved(locked.game(), userIds, principal);
        return joining(locked.game(), () -> gameSideService.addSide(locked, request, principal), principal);
    }

    @Override
    @Transactional
    public GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        requireMayAsk(request, gameAccess(gameId), principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameAthlete> added = gameAthleteRepository.findByGame_IdAndRequestId(gameId, request.requestId());
        if (added.isPresent()) {
            return added.get().getSide();
        }
        requireSideIfNeeded(request.sideId(), locked.game());
        if (request.userId() != null) {
            refuseMissingOrBlocked(List.of(request.userId()), principal);
            GameAthlete current = gameAthleteRepository
                    .findByGame_IdAndPerson_UserId(gameId, request.userId())
                    .filter(GameAthlete::isPlays)
                    .orElse(null);
            if (current != null && !getsASideNow(current, locked.game(), principal)) {
                if (request.sideId() == null || current.isOn(request.sideId())) {
                    return isPutInBySomebodyElse(current, locked.game(), principal)
                            ? gameSideService.putIn(locked, current, principal)
                            : current.getSide();
                }
                if (current.getSide() != null) {
                    sidePermissions.requireOrganizer(
                            PlaygroundResourceAction.CREATE, sidePermissions.behindTheLock(locked), principal);
                    throw new DuplicateException();
                }
            }
            refuseSelfRemoved(locked.game(), Set.of(request.userId()), principal);
        }
        if (request.guestId() != null) {
            GameAthlete current = gameAthleteRepository
                    .findByGame_IdAndPerson_IdAndPerson_AddedByUserId(gameId, request.guestId(), principal.id())
                    .orElse(null);
            if (current != null) {
                if (request.sideId() == null || current.isOn(request.sideId())) {
                    return current.getSide();
                }
                throw new DuplicateException();
            }
        }
        return joining(locked.game(), () -> gameSideService.addAthlete(locked, request, principal), principal);
    }

    private void requireMayAsk(AddAthleteRequest request, GameAccess game, PlaygroundPrincipal principal) {
        Long userId = request.userId();
        if (userId == null) {
            if (!sidePermissions.isOrganizer(PlaygroundResourceAction.ADD_USER, game, principal)) {
                sidePermissions.requireBringingAGuest(game, principal);
            }
        } else if (userId.equals(principal.id()) || game.scope().leagueId() == null) {
            sidePermissions.requireAdding(userId, game, principal);
        } else {
            Long leagueTeamId = gameSideRepository.findLeagueTeamIdsByGameIdAndUserId(request.gameId(), userId).stream()
                    .findFirst()
                    .orElse(null);
            sidePermissions.requireOrganizerOrCaptain(PlaygroundResourceAction.ADD_USER, game, leagueTeamId, principal);
        }
    }

    private boolean isPutInBySomebodyElse(GameAthlete athlete, Game game, PlaygroundPrincipal principal) {
        return athlete.getAnswer() == null
                && !principal.id().equals(athlete.getPerson().getUserId())
                && gameAnswers.isComing(game);
    }

    private boolean getsASideNow(GameAthlete athlete, Game game, PlaygroundPrincipal principal) {
        GameQuestion adding = GameQuestion.ofGame(game.getId(), GameAction.ADD_PARTICIPANTS);
        return athlete.getSide() == null
                && gameSides.ruleOf(game).addsASideEach(game.getPlaces())
                && !gameAnswers.isComing(game)
                && gameSides.hasRoomForASide(game)
                && gameActions.can(Set.of(adding), principal).get(adding);
    }

    private void requireSideIfNeeded(Long sideId, Game game) {
        boolean fits = gameSides.ruleOf(game).isSingles()
                ? sideId == null
                : sideId != null || game.getLeagueId() == null && gameAnswers.isComing(game);
        if (!fits) {
            throw new InvalidRequestException();
        }
    }

    private GameSide joining(Game game, Supplier<GameSide> write, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return write.get();
        }
        Long gameId = game.getId();
        Set<Long> before = gameAthleteRepository.findUserIdsByGameId(gameId);
        GameSide side = write.get();
        gameSideRepository.flush();
        Set<Long> joined = new HashSet<>(gameAthleteRepository.findUserIdsByGameId(gameId));
        joined.removeAll(before);
        if (joined.contains(principal.id())) {
            recordedGameAthletes.rejoined(gameId, principal.id());
        }
        recordedGameAthletes.added(gameId, joined, principal.id());
        return side;
    }

    private GameAccess gameAccess(Long gameId) {
        return sidePermissions.beforeTheLock(gameId).orElseThrow(() -> gameNotFound(gameId));
    }

    private LockedGame lockedGame(Long gameId) {
        return gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
    }

    private void refuseSecondSideOrTooMany(Game game, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        if (!gameAthleteRepository.findUserIdsOnASide(game.getId(), userIds).isEmpty()) {
            throw new DuplicateException();
        }
        if (!gameSides.ruleOf(game).allowsTeamOf(userIds.size())) {
            throw new SizeException();
        }
    }

    private void refuseSelfRemoved(Game game, Set<Long> newcomers, PlaygroundPrincipal principal) {
        if (game.isRecorded()
                && !recordedGameAthletes
                        .selfRemoved(game.getId(), withoutCaller(newcomers, principal))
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
