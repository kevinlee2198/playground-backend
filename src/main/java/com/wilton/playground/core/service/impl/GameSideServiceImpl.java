package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideRosterRow;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.core.service.impl.SidePermissions.GameAccess;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameSideServiceImpl implements GameSideService {

    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameAthleteAdder gameAthleteAdder;
    private final SidePermissions sidePermissions;
    private final GameSides gameSides;
    private final GameAnswers gameAnswers;
    private final GameEventPublisher gameEventPublisher;
    private final PersonService personService;
    private final GameWriteGate gameWriteGate;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameActions gameActions;

    @Autowired
    GameSideServiceImpl(
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameAthleteAdder gameAthleteAdder,
            SidePermissions sidePermissions,
            GameSides gameSides,
            GameAnswers gameAnswers,
            GameEventPublisher gameEventPublisher,
            PersonService personService,
            GameWriteGate gameWriteGate,
            RecordedGameAthletes recordedGameAthletes,
            GameActions gameActions) {
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameAthleteAdder = gameAthleteAdder;
        this.sidePermissions = sidePermissions;
        this.gameSides = gameSides;
        this.gameAnswers = gameAnswers;
        this.gameEventPublisher = gameEventPublisher;
        this.personService = personService;
        this.gameWriteGate = gameWriteGate;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal) {
        Set<Long> presentUserIds = gameAthleteRepository.findUserIdsOnASide(gameId, userIds);
        return userIds.stream().collect(Collectors.toMap(Function.identity(), presentUserIds::contains));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide addSide(LockedGame locked, AddSideRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), GameAction.ADD_TEAM)), locked, principal);

        GameSide side = gameSides.newSide(game);
        side.setName(request.name());
        side.setDescription(request.description());
        side.setLeagueTeamId(request.leagueTeamId());
        side.setColor(request.color());
        side.setRequestId(request.requestId());
        GameSide saved = gameSideRepository.save(side);
        if (request.leagueTeamId() != null) {
            gameAthleteAdder.addAccounts(saved, request.userIds());
        } else if (!request.userIds().isEmpty()) {
            gameAnswers.putIn(locked, saved, personService.getOwnPersons(request.userIds()), null, principal.id());
        }

        gameEventPublisher.pushGameChanged(game.getId());
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide addAthlete(LockedGame locked, AddAthleteRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        GameQuestion joining = request.sideId() == null
                ? GameQuestion.ofGame(game.getId(), GameAction.JOIN)
                : GameQuestion.ofSide(game.getId(), request.sideId(), GameSideAction.JOIN);
        requireMayAdd(request.userId(), joining, locked, principal);

        GameSide side = sideFor(request.sideId(), game);
        Person person = request.userId() == null
                ? personService.addGuest(request.guestName(), principal.id())
                : personService.getOwnPersons(List.of(request.userId())).getFirst();
        gameAnswers.putIn(locked, side, List.of(person), request.requestId(), principal.id());

        gameEventPublisher.pushGameChanged(game.getId());
        return side;
    }

    private GameSide sideFor(Long sideId, Game game) {
        if (sideId != null) {
            return gameSides.lockSideWithRoom(sideId, game);
        }
        return gameSides.ruleOf(game).addsASideEach(game.getPlaces()) ? gameSides.addSinglesSide(game) : null;
    }

    @Override
    @Transactional
    public GameSide moveAthlete(Long athleteId, Long sideId, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(sideId).orElseThrow(() -> sideNotFound(sideId));
        GameAccess unlocked = sidePermissions.beforeTheLock(gameId).orElseThrow(() -> gameNotFound(gameId));
        sidePermissions.requireAdding(accountAt(athleteId, gameId), unlocked, principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
        if (gameSides.ruleOf(locked.game()).isSingles()) {
            throw new InvalidRequestException();
        }
        GameSide side = gameSideRepository.findWithLockByGame_IdOrderByIdAsc(gameId).stream()
                .filter(each -> each.getId().equals(sideId))
                .findFirst()
                .orElseThrow(() -> sideNotFound(sideId));
        GameAthlete athlete = gameAthleteRepository
                .findByIdAndGame_Id(athleteId, gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game-athlete", "id", athleteId));
        if (!athlete.isPlays()) {
            throw new WrongStateException();
        }
        if (athlete.getSide() != null && athlete.getSide().getId().equals(sideId)) {
            return side;
        }
        requireMayAdd(
                athlete.getPerson().getUserId(),
                GameQuestion.ofSide(gameId, sideId, GameSideAction.JOIN),
                locked,
                principal);

        athlete.moveTo(side);

        gameEventPublisher.pushGameChanged(gameId);
        return side;
    }

    private Long accountAt(Long athleteId, Long gameId) {
        return gameAthleteRepository.findRosterRowsInGame(gameId, List.of(athleteId)).stream()
                .findFirst()
                .map(SideRosterRow::getUserId)
                .orElse(null);
    }

    @Override
    @Transactional
    public void removeAthletes(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        GameAccess unlocked = sidePermissions.beforeTheLock(gameId).orElseThrow(() -> gameNotFound(gameId));
        if (areOwnPlaces(gameAthleteRepository.findRosterRowsInGame(gameId, athleteIds), athleteIds, principal)) {
            sidePermissions.requireLeaving(unlocked, principal);
        } else {
            sidePermissions.requireOrganizer(PlaygroundResourceAction.REMOVE_USER, unlocked, principal);
        }

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
        Game game = locked.game();
        List<SideRosterRow> places = gameAthleteRepository.findRosterRowsInGame(gameId, athleteIds);
        if (areOwnPlaces(places, athleteIds, principal)) {
            requireMayLeave(locked, principal);
        } else {
            sidePermissions.requireOrganizer(
                    PlaygroundResourceAction.REMOVE_USER, sidePermissions.behindTheLock(locked), principal);
            locked.requireWritable(GameWriteKind.ROSTER);
        }
        if (places.isEmpty()) {
            return;
        }
        if (gameAnswers.isComing(game)) {
            List<GameAthlete> stillExpected = gameAthleteRepository.findByGame_IdAndIdIn(gameId, athleteIds).stream()
                    .filter(athlete -> athlete.getAnswer() != GameAnswer.OUT)
                    .toList();
            if (stillExpected.isEmpty()) {
                return;
            }
            gameAnswers.takeOff(locked, stillExpected);
        } else {
            Set<Long> before = accountsBefore(game);
            remove(places, game, principal);
            recordLeaves(game, before, principal);
        }

        gameEventPublisher.pushGameChanged(gameId);
    }

    private static boolean areOwnPlaces(
            List<SideRosterRow> places, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        return !places.isEmpty()
                && places.size() == athleteIds.size()
                && places.stream().allMatch(place -> principal.id().equals(place.getUserId()));
    }

    private void remove(List<SideRosterRow> places, Game game, PlaygroundPrincipal principal) {
        boolean singles = gameSides.ruleOf(game).isSingles();
        Set<Long> sideIds = new HashSet<>();
        Set<Long> athleteIds = new HashSet<>();
        for (SideRosterRow place : places) {
            boolean leavesRecordedGame = game.isRecorded() && principal.id().equals(place.getUserId());
            if (singles && !leavesRecordedGame && place.getSideId() != null) {
                sideIds.add(place.getSideId());
            } else {
                athleteIds.add(place.getAthleteId());
            }
        }
        gameSideRepository.deleteAllByIdInBatch(sideIds);
        gameAthleteRepository.deleteAllByIdInBatch(athleteIds);
    }

    @Override
    @Transactional
    public Long removeSide(Long id, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(id).orElseThrow(() -> sideNotFound(id));
        GameAccess unlocked = sidePermissions.beforeTheLock(gameId).orElseThrow(() -> sideNotFound(id));
        sidePermissions.requireOrganizer(PlaygroundResourceAction.DELETE, unlocked, principal);

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> sideNotFound(id));
        GameSide side = gameSideRepository.findWithLockById(id).orElseThrow(() -> sideNotFound(id));
        Game game = locked.game();
        sidePermissions.requireOrganizer(
                PlaygroundResourceAction.DELETE, sidePermissions.behindTheLock(locked), principal);
        locked.requireWritable(GameWriteKind.ROSTER);
        if (game.getGameStatus() == GameStatus.FORFEITED) {
            throw new WrongStateException();
        }
        if (gameAnswers.isComing(game) && game.getLeagueId() == null) {
            gameAnswers.takeSideAway(locked, side);
        } else {
            Set<Long> before = accountsBefore(game);
            gameSideRepository.delete(side);
            recordLeaves(game, before, principal);
        }

        gameEventPublisher.pushGameChanged(gameId);
        return gameId;
    }

    private static ResourceNotFoundException gameNotFound(Long id) {
        return new ResourceNotFoundException("game", "id", id);
    }

    private static ResourceNotFoundException sideNotFound(Long id) {
        return new ResourceNotFoundException("game-side", "id", id);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<GameSide>> getSidesByGameIds(Set<Long> gameIds) {
        return gameSideRepository.findByGame_IdInOrderBySideNumberAsc(gameIds).stream()
                .collect(Collectors.groupingBy(side -> side.getGame().getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameSide> getSidesByIds(Set<Long> ids) {
        return gameSideRepository.findByIdIn(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<GameAthlete>> getAthletesBySideId(Set<Long> sideIds) {
        return gameAthleteRepository.findBySide_IdInAndPlaysTrueOrderByIdAsc(sideIds).stream()
                .collect(Collectors.groupingBy(athlete -> athlete.getSide().getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal) {
        return recordedGameAthletes.selfRemovedVisibleTo(gameIds, SecurityUtil.signedInId(principal));
    }

    private void requireMayAdd(Long userId, GameQuestion joining, LockedGame locked, PlaygroundPrincipal principal) {
        GameQuestion adding = GameQuestion.ofGame(locked.game().getId(), GameAction.ADD_PARTICIPANTS);
        Set<GameQuestion> anyOf = principal.id().equals(userId) ? Set.of(joining, adding) : Set.of(adding);
        gameActions.require(anyOf, locked, principal);
    }

    private void requireMayLeave(LockedGame locked, PlaygroundPrincipal principal) {
        Long gameId = locked.game().getId();
        Set<GameQuestion> anyOf = Set.of(
                GameQuestion.ofGame(gameId, GameAction.LEAVE),
                GameQuestion.ofGame(gameId, GameAction.ADD_PARTICIPANTS),
                GameQuestion.declining(gameId));
        gameActions.require(anyOf, locked, principal);
    }

    private Set<Long> accountsBefore(Game game) {
        return game.isRecorded() ? gameAthleteRepository.findUserIdsByGameId(game.getId()) : Set.of();
    }

    private void recordLeaves(Game game, Set<Long> before, PlaygroundPrincipal principal) {
        if (!game.isRecorded()) {
            return;
        }
        gameSideRepository.flush();
        Set<Long> left = new HashSet<>(before);
        left.removeAll(gameAthleteRepository.findUserIdsByGameId(game.getId()));
        if (!left.isEmpty()) {
            recordedGameAthletes.left(game, left, principal.id());
        }
    }
}
