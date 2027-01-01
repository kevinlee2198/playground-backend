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
import com.wilton.playground.core.service.GameParentMembers;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.core.service.impl.SidePermissions.GameAccess;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
    private final GameParentMembers gameParentMembers;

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
            GameActions gameActions,
            GameParentMembers gameParentMembers) {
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
        this.gameParentMembers = gameParentMembers;
    }

    @Override
    @Transactional
    public GameSide addSide(AddSideRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        sidePermissions.requireManagingSides(gameAccess(gameId, null), principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameSide> created = gameSideRepository.findByGame_IdAndRequestId(gameId, request.requestId());
        if (created.isPresent()) {
            return created.get();
        }
        Set<Long> userIds = request.userIds();
        if (!userIds.isEmpty()
                && !gameAthleteRepository.findUserIdsByGameId(gameId).containsAll(userIds)) {
            gameActions.require(Set.of(GameQuestion.ofGame(gameId, GameAction.ADD_PARTICIPANTS)), locked, principal);
        }
        refuseMissingOrBlocked(userIds, principal);
        refuseSecondSideOrTooMany(locked.game(), userIds);
        refuseSelfRemoved(locked.game(), userIds, principal);
        return joining(locked.game(), () -> gameSideService.addSide(locked, request, principal), principal);
    }

    @Override
    @Transactional
    public GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        requireMayAsk(request, gameAccess(gameId, request.token()), principal);
        LockedGame locked = lockedGame(gameId);
        Optional<GameAthlete> added = gameAthleteRepository.findByGame_IdAndRequestId(gameId, request.requestId());
        if (added.isPresent()) {
            return added.get().getSide();
        }
        requireSideIfNeeded(request.sideId(), locked.game());
        Person member = memberOf(request.memberId(), locked.game(), principal);
        Long userId = member == null ? request.userId() : member.getUserId();
        if (userId != null) {
            refuseMissingOrBlocked(List.of(userId), principal);
            GameAthlete place = gameAthleteRepository
                    .findByGame_IdAndPerson_UserId(gameId, userId)
                    .orElse(null);
            boolean isOnAnotherSide = isOnAnotherSide(place, request.sideId());
            if (isOnAnotherSide && (place.isPlays() || locked.game().getLeagueId() != null)) {
                sidePermissions.requireOrganizer(
                        PlaygroundResourceAction.CREATE, sidePermissions.behindTheLock(locked), principal);
            }
            if (place != null && place.isPlays() && !getsASideNow(place, locked.game(), principal)) {
                if (isOnAnotherSide) {
                    throw new DuplicateException();
                }
                if (request.sideId() == null || place.isOn(request.sideId())) {
                    return place.getAnswer() == null && gameAnswers.isComing(locked.game())
                            ? gameSideService.putIn(locked, place, principal)
                            : place.getSide();
                }
            }
            refuseSelfRemoved(locked.game(), Set.of(userId), principal);
        } else {
            GameAthlete place = placeWithoutAccount(request, member, principal).orElse(null);
            if (place != null) {
                if (request.sideId() == null || place.isOn(request.sideId())) {
                    return place.getSide();
                }
                throw new DuplicateException();
            }
        }
        return joining(locked.game(), () -> gameSideService.addAthlete(locked, request, member, principal), principal);
    }

    private static boolean isOnAnotherSide(GameAthlete place, Long sideId) {
        return place != null && place.getSide() != null && sideId != null && !place.isOn(sideId);
    }

    private Person memberOf(Long memberId, Game game, PlaygroundPrincipal principal) {
        if (memberId == null) {
            return null;
        }
        Long communityId = game.getLeagueId() == null ? game.getGroupId() : game.getLeagueId();
        Map<Long, Person> members = communityId == null
                ? Map.of()
                : gameParentMembers.findMembers(communityId, Set.of(memberId), principal);
        if (!members.containsKey(memberId)) {
            throw new ResourceNotFoundException("member", "id", memberId);
        }
        return members.get(memberId);
    }

    private Optional<GameAthlete> placeWithoutAccount(
            AddAthleteRequest request, Person member, PlaygroundPrincipal principal) {
        if (member != null) {
            return gameAthleteRepository.findByGame_IdAndPerson_Id(request.gameId(), member.getId());
        }
        return request.guestId() == null
                ? Optional.empty()
                : gameAthleteRepository.findByGame_IdAndPerson_IdAndPerson_AddedByUserId(
                        request.gameId(), request.guestId(), principal.id());
    }

    private void requireMayAsk(AddAthleteRequest request, GameAccess game, PlaygroundPrincipal principal) {
        if (game.scope().leagueId() != null) {
            sidePermissions.requireOrganizerOrCaptain(
                    PlaygroundResourceAction.ADD_USER, game, leagueTeamAskedAbout(request), principal);
        } else if (request.userId() != null) {
            sidePermissions.requireAdding(request.userId(), game, principal);
        } else if (request.memberId() != null) {
            sidePermissions.requireOrganizer(PlaygroundResourceAction.ADD_USER, game, principal);
        } else if (!sidePermissions.isOrganizer(PlaygroundResourceAction.ADD_USER, game, principal)) {
            sidePermissions.requireBringingAGuest(game, principal);
        }
    }

    private Long leagueTeamAskedAbout(AddAthleteRequest request) {
        Optional<Long> leagueTeamId = request.userId() == null
                ? gameSideRepository.findLeagueTeamIdByIdAndGameId(request.sideId(), request.gameId())
                : gameSideRepository.findLeagueTeamIdsByGameIdAndUserId(request.gameId(), request.userId()).stream()
                        .findFirst();
        return leagueTeamId.orElse(null);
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
        boolean mayBeOnNone =
                gameSides.ruleOf(game).isSingles() || game.getLeagueId() == null && gameAnswers.isComing(game);
        if (sideId == null && !mayBeOnNone) {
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

    private GameAccess gameAccess(Long gameId, String token) {
        return sidePermissions.beforeTheLock(gameId, token).orElseThrow(() -> gameNotFound(gameId));
    }

    private LockedGame lockedGame(Long gameId) {
        return gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
    }

    private void refuseSecondSideOrTooMany(Game game, Set<Long> userIds) {
        ParticipationRule rule = gameSides.ruleOf(game);
        if (userIds.isEmpty() || rule.isSingles()) {
            return;
        }
        if (!gameAthleteRepository.findUserIdsOnASide(game.getId(), userIds).isEmpty()) {
            throw new DuplicateException();
        }
        if (!rule.allowsTeamOf(userIds.size())) {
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
