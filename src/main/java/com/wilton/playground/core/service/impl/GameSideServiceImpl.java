package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameResultRepository;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameSideServiceImpl implements GameSideService {

    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final SidePermissions sidePermissions;
    private final GameSides gameSides;
    private final GameAnswers gameAnswers;
    private final GameEventPublisher gameEventPublisher;
    private final PersonService personService;
    private final GameWriteGate gameWriteGate;
    private final RecordedGameAthletes recordedGameAthletes;
    private final GameActions gameActions;
    private final GameResultRepository gameResultRepository;

    @Autowired
    GameSideServiceImpl(
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            SidePermissions sidePermissions,
            GameSides gameSides,
            GameAnswers gameAnswers,
            GameEventPublisher gameEventPublisher,
            PersonService personService,
            GameWriteGate gameWriteGate,
            RecordedGameAthletes recordedGameAthletes,
            GameActions gameActions,
            GameResultRepository gameResultRepository) {
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.sidePermissions = sidePermissions;
        this.gameSides = gameSides;
        this.gameAnswers = gameAnswers;
        this.gameEventPublisher = gameEventPublisher;
        this.personService = personService;
        this.gameWriteGate = gameWriteGate;
        this.recordedGameAthletes = recordedGameAthletes;
        this.gameActions = gameActions;
        this.gameResultRepository = gameResultRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameAthlete> getAthletesOfGame(Long gameId) {
        return gameAthleteRepository.findByGame_IdAndPlaysTrueAndSideIsNotNullOrderByIdAsc(gameId);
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
        side.setRequestId(request.requestId());
        GameSide saved = gameSideRepository.save(side);
        if (!request.userIds().isEmpty()) {
            gameAnswers.putIn(locked, saved, personService.getOwnPersons(request.userIds()), null, principal.id());
        }

        gameEventPublisher.pushGameChanged(game.getId());
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide addAthlete(
            LockedGame locked, AddAthleteRequest request, Person member, PlaygroundPrincipal principal) {
        Game game = locked.game();
        Long sideId = request.sideId();
        Long userId = member == null ? request.userId() : member.getUserId();
        if (userId == null
                && member == null
                && game.getLeagueId() == null
                && !sidePermissions.isOrganizer(
                        PlaygroundResourceAction.ADD_USER, sidePermissions.behindTheLock(locked), principal)) {
            return bringGuest(locked, request, principal);
        }
        GameQuestion joining = sideId == null
                ? GameQuestion.ofGame(game.getId(), GameAction.JOIN)
                : GameQuestion.ofSide(game.getId(), sideId, GameSideAction.JOIN);
        Set<GameQuestion> anyOf = joiningOr(GameAction.ADD_PARTICIPANTS, userId, joining, principal);
        if (game.getLeagueId() != null && sideId != null) {
            anyOf.add(GameQuestion.ofSide(game.getId(), sideId, GameSideAction.ADD_PARTICIPANTS));
        }
        gameActions.requireWithLink(anyOf, locked, request.token(), principal);

        GameSide side = sideFor(sideId, game);
        gameAnswers.putIn(
                locked,
                side,
                List.of(personOf(userId, request, member, principal)),
                request.requestId(),
                principal.id());

        gameEventPublisher.pushGameChanged(game.getId());
        return side;
    }

    private Person personOf(Long userId, AddAthleteRequest request, Person member, PlaygroundPrincipal principal) {
        if (userId != null) {
            return personService.getOwnPersons(List.of(userId)).getFirst();
        }
        return member == null ? guestOf(request, principal) : member;
    }

    private GameSide bringGuest(LockedGame locked, AddAthleteRequest request, PlaygroundPrincipal principal) {
        Game game = locked.game();
        gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), GameAction.BRING_GUEST)), locked, principal);

        GameSide side = request.sideId() == null ? null : gameSides.lockSideWithRoom(request.sideId(), game);
        GameAthlete guest =
                gameAnswers.bring(locked, side, guestOf(request, principal), request.requestId(), principal.id());

        gameEventPublisher.pushGameChanged(game.getId());
        return guest.getSide();
    }

    private Person guestOf(AddAthleteRequest request, PlaygroundPrincipal principal) {
        Long guestId = request.guestId();
        if (guestId == null) {
            return personService.addGuest(request.guestName(), principal.id());
        }
        return personService.lockOwnGuests(List.of(guestId), principal.id()).stream()
                .filter(guest -> guest.getUserId() == null)
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("guest", "id", guestId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide putIn(LockedGame locked, GameAthlete athlete, PlaygroundPrincipal principal) {
        Long gameId = locked.game().getId();
        GameSide side = athlete.getSide();
        gameActions.require(
                Set.of(
                        GameQuestion.ofGame(gameId, GameAction.ADD_PARTICIPANTS),
                        GameQuestion.ofSide(gameId, side.getId(), GameSideAction.ADD_PARTICIPANTS)),
                locked,
                principal);

        gameAnswers.putIn(locked, side, List.of(athlete.getPerson()), null, principal.id());

        gameEventPublisher.pushGameChanged(gameId);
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
    public GameSide moveAthlete(Long athleteId, Long sideId, String token, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(sideId).orElseThrow(() -> sideNotFound(sideId));
        GameAccess unlocked = sidePermissions.beforeTheLock(gameId, token).orElseThrow(() -> gameNotFound(gameId));
        if (!sidePermissions.managesSides(unlocked, principal)) {
            sidePermissions.requireAdding(accountAt(athleteId, gameId), unlocked, principal);
        }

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
        if (athlete.isOn(sideId)) {
            return side;
        }
        GameQuestion joining = GameQuestion.ofSide(gameId, sideId, GameSideAction.JOIN);
        gameActions.requireWithLink(
                joiningOr(GameAction.MANAGE_SIDES, athlete.getPerson().getUserId(), joining, principal),
                locked,
                token,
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
        List<SideRosterRow> asked = gameAthleteRepository.findRosterRowsInGame(gameId, athleteIds);
        if (areOwnPlaces(asked, athleteIds, principal)) {
            sidePermissions.requireLeaving(unlocked, principal);
        } else {
            sidePermissions.requireOrganizerOrCaptain(
                    PlaygroundResourceAction.REMOVE_USER,
                    unlocked,
                    sharedByAll(SideRosterRow::getLeagueTeamId, asked, athleteIds),
                    principal);
        }

        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> gameNotFound(gameId));
        Game game = locked.game();
        List<SideRosterRow> places = gameAthleteRepository.findRosterRowsInGame(gameId, athleteIds);
        Long theirSideId = sharedByAll(SideRosterRow::getSideId, places, athleteIds);
        if (areOwnPlaces(places, athleteIds, principal)) {
            requireMayLeave(theirSideId, locked, principal);
        } else {
            requireMayTakeOff(theirSideId, locked, principal);
        }
        if (places.isEmpty()) {
            return;
        }
        if (gameAnswers.isComing(game)) {
            List<GameAthlete> athletes = gameAthleteRepository.findByGame_IdAndIdIn(gameId, athleteIds);
            GameAthlete own = athletes.stream()
                    .filter(athlete -> principal.id().equals(athlete.getPerson().getUserId())
                            && athlete.getAnswer() != GameAnswer.OUT)
                    .findFirst()
                    .orElse(null);
            boolean late = own != null && gameAnswers.playsOnTheLastDay(own);
            if (!gameAnswers.takeOff(locked, athletes, principal.id())) {
                return;
            }
            if (own != null) {
                gameAnswers.tellOfADropOut(own, late);
            }
        } else {
            Set<Long> before = accountsBefore(game);
            if (!gameAnswers.hasBegun(game)) {
                removeGuests(gameAthleteRepository.findIdsOfGuestsOf(athleteIds), game, principal);
            }
            remove(places, game, principal);
            recordLeaves(game, before, principal);
        }

        gameEventPublisher.pushGameChanged(gameId);
    }

    private static boolean areOwnPlaces(
            List<SideRosterRow> places, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        return !places.isEmpty()
                && places.size() == athleteIds.size()
                && places.stream()
                        .allMatch(place -> principal.id().equals(place.getUserId())
                                || principal.id().equals(place.getBroughtByUserId()));
    }

    private static Long sharedByAll(
            Function<SideRosterRow, Long> idOf, List<SideRosterRow> places, Set<Long> athleteIds) {
        Set<Long> ids = places.stream().map(idOf).collect(Collectors.toSet());
        return places.size() == athleteIds.size() && ids.size() == 1
                ? ids.iterator().next()
                : null;
    }

    private void requireMayTakeOff(Long theirSideId, LockedGame locked, PlaygroundPrincipal principal) {
        if (sidePermissions.isOrganizer(
                PlaygroundResourceAction.REMOVE_USER, sidePermissions.behindTheLock(locked), principal)) {
            locked.requireWritable(GameWriteKind.ROSTER);
            return;
        }
        if (theirSideId == null) {
            throw new AccessDeniedException("Only an organizer may take off athletes of more than one side");
        }
        gameActions.require(
                Set.of(GameQuestion.ofSide(locked.game().getId(), theirSideId, GameSideAction.ADD_PARTICIPANTS)),
                locked,
                principal);
    }

    private void removeGuests(Set<Long> guestIds, Game game, PlaygroundPrincipal principal) {
        if (!guestIds.isEmpty()) {
            remove(gameAthleteRepository.findRosterRowsInGame(game.getId(), guestIds), game, principal);
        }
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
        if (!sideIds.isEmpty()) {
            requireNoLeagueResult(game);
            keepAClosedGameClosedWithout(sideIds, game);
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
        requireNoLeagueResult(game);
        if (gameAnswers.isComing(game) && game.getLeagueId() == null) {
            gameAnswers.takeSideAway(locked, side, principal.id());
        } else {
            Set<Long> before = accountsBefore(game);
            if (!gameAnswers.hasBegun(game)) {
                removeGuests(gameAthleteRepository.findIdsOfGuestsOfSide(id), game, principal);
            }
            keepAClosedGameClosedWithout(Set.of(id), game);
            gameSideRepository.delete(side);
            recordLeaves(game, before, principal);
        }

        gameEventPublisher.pushGameChanged(gameId);
        return gameId;
    }

    private void requireNoLeagueResult(Game game) {
        if (game.getLeagueId() != null
                && gameResultRepository
                        .findById(game.getId())
                        .filter(GameResult::isWaitingOrConfirmed)
                        .isPresent()) {
            throw new WrongStateException();
        }
    }

    private void keepAClosedGameClosedWithout(Set<Long> sideIds, Game game) {
        gameResultRepository
                .findById(game.getId())
                .filter(result -> result.isConfirmed()
                        && result.getStatedWinnerSideId() != null
                        && sideIds.contains(result.getStatedWinnerSideId()))
                .ifPresent(result -> {
                    result.clearStated();
                    gameResultRepository.saveAndFlush(result);
                });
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
    public Map<Long, GameSide> getSidesByIds(Collection<Long> ids) {
        return ids.isEmpty()
                ? Map.of()
                : gameSideRepository.findByIdIn(ids).stream()
                        .collect(Collectors.toMap(GameSide::getId, Function.identity()));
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

    private static Set<GameQuestion> joiningOr(
            GameAction forAnybody, Long userId, GameQuestion joining, PlaygroundPrincipal principal) {
        Set<GameQuestion> anyOf = new HashSet<>();
        anyOf.add(GameQuestion.ofGame(joining.gameId(), forAnybody));
        if (principal.id().equals(userId)) {
            anyOf.add(joining);
        }
        return anyOf;
    }

    private void requireMayLeave(Long ownSideId, LockedGame locked, PlaygroundPrincipal principal) {
        Game game = locked.game();
        Set<GameQuestion> anyOf = new HashSet<>(Set.of(
                GameQuestion.ofGame(game.getId(), GameAction.LEAVE),
                GameQuestion.ofGame(game.getId(), GameAction.ADD_PARTICIPANTS),
                GameQuestion.declining(game.getId())));
        if (game.getLeagueId() != null && ownSideId != null) {
            anyOf.add(GameQuestion.ofSide(game.getId(), ownSideId, GameSideAction.ADD_PARTICIPANTS));
        }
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
