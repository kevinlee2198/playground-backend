package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.StatedResult;
import com.wilton.playground.core.domain.UnansweredScores;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.event.GameForfeitedEvent;
import com.wilton.playground.core.service.dto.event.GameResultConfirmedEvent;
import com.wilton.playground.core.service.dto.event.GameResultDisputedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReopenedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReportedEvent;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class GameResultsImpl implements GameResults {

    private static final Logger log = LoggerFactory.getLogger(GameResultsImpl.class);

    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameResultRepository gameResultRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameLeagueTeams gameLeagueTeams;
    private final GameScoreService gameScoreService;
    private final GameResultWriter gameResultWriter;
    private final GameChanges gameChanges;
    private final LineUps lineUps;
    private final GameEventPublisher gameEventPublisher;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    GameResultsImpl(
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameResultRepository gameResultRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameLeagueTeams gameLeagueTeams,
            GameScoreService gameScoreService,
            GameResultWriter gameResultWriter,
            GameChanges gameChanges,
            LineUps lineUps,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher eventPublisher) {
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameResultRepository = gameResultRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameLeagueTeams = gameLeagueTeams;
        this.gameScoreService = gameScoreService;
        this.gameResultWriter = gameResultWriter;
        this.gameChanges = gameChanges;
        this.lineUps = lineUps;
        this.gameEventPublisher = gameEventPublisher;
        this.eventPublisher = eventPublisher;
    }

    private record Act(
            LockedGame locked, GameResult result, List<GameSide> sides, Map<Long, Integer> totals, Long actorId) {

        Game game() {
            return locked.game();
        }

        Set<Long> sideIds() {
            return sides.stream().map(GameSide::getId).collect(Collectors.toSet());
        }

        boolean isConfirmedWith(Map<Long, Integer> otherTotals) {
            return result.isConfirmed() && !result.isStated() && totals.equals(otherTotals);
        }

        boolean isForfeitWonBy(Long winnerSideId) {
            return result.isForfeit() && Objects.equals(result.getStatedWinnerSideId(), winnerSideId);
        }

        boolean awaitsAScore() {
            return !result.isWaitingOrConfirmed()
                    && totals.isEmpty()
                    && Set.of(GameStatus.SCHEDULED, GameStatus.COMPLETE).contains(game().getGameStatus());
        }

        GameChange change(GameChangeAction action) {
            return new GameChange(game().getId(), action, actorId, Instant.now());
        }

        GameChange changeOfTheScore(GameChangeAction action) {
            return change(action).fromScore(sides, totals);
        }
    }

    @Override
    @Transactional
    public Game report(Long gameId, Map<Long, Integer> totalsBySideId, PlaygroundPrincipal principal) {
        gameActions.requireReporterBeforeTheLock(gameId, principal);
        Act act = begin(GameAction.REPORT_RESULT, gameId, principal);
        if (!act.sideIds().equals(totalsBySideId.keySet())) {
            throw new InvalidRequestException();
        }
        GameQuestion settling = GameQuestion.ofGame(gameId, GameAction.SETTLE_RESULT);
        GameQuestion confirming = GameQuestion.ofGame(gameId, GameAction.CONFIRM_RESULT);
        Map<GameQuestion, Boolean> can = gameActions.can(Set.of(settling, confirming), principal);
        if (can.get(settling)) {
            return setTheResult(act, totalsBySideId);
        }
        return send(act, totalsBySideId, sideOf(act, principal), can.get(confirming));
    }

    private Game setTheResult(Act act, Map<Long, Integer> totals) {
        if (act.isConfirmedWith(totals)) {
            return act.game();
        }
        gameScoreService.saveTotals(act.game(), totals);
        act.result().clearReport();
        return settle(act, act.changeOfTheScore(GameChangeAction.SCORE_SET).toScore(act.sides(), totals));
    }

    private Game send(Act act, Map<Long, Integer> totals, Long sideId, boolean mayConfirm) {
        Game game = act.game();
        GameResult result = act.result();
        boolean answersTheOtherTeam = result.isWaiting() && !sideId.equals(result.getReportedSideId());
        if (result.isWaiting() && act.totals().equals(totals)) {
            return answersTheOtherTeam && mayConfirm ? confirmWhatWaits(act) : game;
        }
        gameChanges.requireMaySendOrObject(game.getId(), act.actorId());
        gameScoreService.saveTotals(game, totals);
        Instant now = Instant.now();
        if (answersTheOtherTeam) {
            result.object(now);
        }
        result.report(act.actorId(), sideId, now);
        Game over = gameResultWriter.over(game, result);
        gameChanges.record(act.changeOfTheScore(GameChangeAction.RESULT_SENT).toScore(act.sides(), totals));
        eventPublisher.publishEvent(new GameResultReportedEvent(
                game.getId(), game.getLeagueId(), act.actorId(), sideId, result.wasObjectedTo()));
        return done(over, "sent");
    }

    @Override
    @Transactional
    public Game confirm(Long gameId, Map<Long, Integer> totalsSeen, PlaygroundPrincipal principal) {
        return unlessAlreadySo(
                GameAction.CONFIRM_RESULT,
                gameId,
                principal,
                act -> act.isConfirmedWith(totalsSeen),
                act -> confirm(act, totalsSeen));
    }

    private Game confirm(Act act, Map<Long, Integer> totalsSeen) {
        if (!act.totals().equals(totalsSeen)) {
            throw new WrongStateException();
        }
        return confirmWhatWaits(act);
    }

    @Override
    @Transactional
    public boolean confirmUnanswered(Long gameId, Instant now) {
        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElse(null);
        if (locked == null) {
            return false;
        }
        Act act = actOn(locked, null);
        Instant countsAt = UnansweredScores.countsAt(act.game(), act.result(), locked.isParentArchived());
        if (countsAt == null || countsAt.isAfter(now)) {
            return false;
        }
        confirmWhatWaits(act);
        return true;
    }

    private Game confirmWhatWaits(Act act) {
        return settle(act, act.change(GameChangeAction.RESULT_CONFIRMED).toScore(act.sides(), act.totals()));
    }

    private Game settle(Act act, GameChange change) {
        Game settled = gameResultWriter.settle(act.game(), act.result(), act.actorId());
        gameChanges.record(change);
        eventPublisher.publishEvent(
                new GameResultConfirmedEvent(settled.getId(), settled.getLeagueId(), act.actorId()));
        return done(settled, "confirmed");
    }

    @Override
    @Transactional
    public Game dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        Act act = begin(GameAction.DISPUTE_RESULT, gameId, principal);
        gameChanges.requireMaySendOrObject(gameId, act.actorId());
        GameResult result = act.result();
        String givenNote = StringUtils.hasText(note) ? note : null;
        eventPublisher.publishEvent(new GameResultDisputedEvent(
                gameId,
                act.game().getLeagueId(),
                act.actorId(),
                result.getReportedById(),
                result.getReportedSideId(),
                givenNote));
        result.object(Instant.now());
        return takeAway(
                act, act.changeOfTheScore(GameChangeAction.RESULT_OBJECTED).withNote(givenNote), "objected to");
    }

    @Override
    @Transactional
    public Game withdraw(Long gameId, PlaygroundPrincipal principal) {
        return unlessAlreadySo(
                GameAction.WITHDRAW_RESULT,
                gameId,
                principal,
                Act::awaitsAScore,
                act -> takeAway(act, act.changeOfTheScore(GameChangeAction.RESULT_TAKEN_BACK), "taken back"));
    }

    @Override
    @Transactional
    public Game reopen(Long gameId, String reason, PlaygroundPrincipal principal) {
        return unlessAlreadySo(
                GameAction.REOPEN_RESULT, gameId, principal, Act::awaitsAScore, act -> reopen(act, reason));
    }

    private Game reopen(Act act, String reason) {
        Instant settledAt = act.result().getConfirmedAt();
        act.result().clearConfirmation();
        act.result().clearStated();
        Game back = takeAway(
                act, act.changeOfTheScore(GameChangeAction.RESULT_REOPENED).withNote(reason), "reopened");
        eventPublisher.publishEvent(new GameResultReopenedEvent(
                back.getId(), back.getLeagueId(), act.actorId(), reason, ComingGames.isComing(back, Instant.now())));
        if (settledAt != null) {
            lineUps.openAgain(act.locked(), settledAt);
        }
        return back;
    }

    private Game takeAway(Act act, GameChange change, String what) {
        gameScoreService.deleteScores(act.game(), act.sideIds());
        act.result().clearReport();
        Game back = gameResultWriter.back(act.game(), act.result());
        gameChanges.record(change);
        return done(back, what);
    }

    @Override
    @Transactional
    public Game forfeit(Long gameId, Long winnerSideId, PlaygroundPrincipal principal) {
        return unlessAlreadySo(
                GameAction.FORFEIT,
                gameId,
                principal,
                act -> act.isForfeitWonBy(winnerSideId),
                act -> forfeit(act, winnerSideId));
    }

    private Game forfeit(Act act, Long winnerSideId) {
        requireSideOf(act, winnerSideId);
        gameScoreService.deleteScores(act.game(), act.sideIds());
        act.result().clearReport();
        act.result().state(StatedResult.FORFEIT, winnerSideId);
        Game settled = gameResultWriter.settle(act.game(), act.result(), act.actorId());
        gameChanges.record(act.changeOfTheScore(GameChangeAction.GAME_FORFEITED).stating(winnerSideId));
        eventPublisher.publishEvent(new GameForfeitedEvent(settled.getId(), settled.getLeagueId(), act.actorId()));
        return done(settled, "forfeited");
    }

    @Override
    @Transactional
    public Game recordWithoutScore(Long gameId, Long winnerSideId, PlaygroundPrincipal principal) {
        Act act = begin(GameAction.RECORD_WITHOUT_SCORE, gameId, principal);
        requireSideOf(act, winnerSideId);
        Game game = act.game();
        GameResult result = act.result();
        boolean isLive = game.getGameStatus() == GameStatus.IN_PROGRESS;
        boolean changes = !act.totals().isEmpty() || !Objects.equals(result.getStatedWinnerSideId(), winnerSideId);
        gameScoreService.deleteScores(game, act.sideIds());
        result.state(winnerSideId == null ? null : StatedResult.WON_NOT_COUNTED, winnerSideId);
        gameResultWriter.overIfScheduled(game, result);
        if (changes && !isLive) {
            gameChanges.record(
                    act.changeOfTheScore(GameChangeAction.WINNER_STATED).stating(winnerSideId));
        }
        return done(game, "recorded without a score");
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameResult> resultsOf(Collection<Long> gameIds) {
        return gameIds.isEmpty()
                ? Map.of()
                : gameResultRepository.findAllByIdIn(gameIds).stream()
                        .collect(Collectors.toMap(GameResult::getId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Long> winnerSideIdsOf(Collection<Long> gameIds) {
        Map<Long, GameResult> results = resultsOf(gameIds);
        Set<Long> scored = new HashSet<>(gameIds);
        Map<Long, Long> winners = new HashMap<>();
        results.values().stream().filter(GameResult::isStated).forEach(result -> {
            scored.remove(result.getId());
            if (result.getStatedWinnerSideId() != null) {
                winners.put(result.getId(), result.getStatedWinnerSideId());
            }
        });
        gameScoreService.resultsOf(scored).forEach((gameId, score) -> {
            if (score instanceof Winner(Long sideId)) {
                winners.put(gameId, sideId);
            }
        });
        return winners;
    }

    private Act begin(GameAction action, Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = lock(gameId);
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, action)), locked, principal);
        return actOn(locked, principal.id());
    }

    private Game unlessAlreadySo(
            GameAction action,
            Long gameId,
            PlaygroundPrincipal principal,
            Predicate<Act> isAlreadySo,
            Function<Act, Game> change) {
        LockedGame locked = lock(gameId);
        boolean isPossible =
                gameActions.requirePermissionAndAskIfPossible(GameQuestion.ofGame(gameId, action), locked, principal);
        Act act = actOn(locked, principal.id());
        if (isPossible) {
            return change.apply(act);
        }
        if (isAlreadySo.test(act)) {
            return act.game();
        }
        throw new WrongStateException();
    }

    private LockedGame lock(Long gameId) {
        return gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
    }

    private Act actOn(LockedGame locked, Long actorId) {
        Game game = locked.game();
        GameResult result = gameResultWriter.lockedOrNew(game.getId());
        List<GameSide> sides = gameSideRepository.findWithLockByGame_IdOrderByIdAsc(game.getId()).stream()
                .sorted(Comparator.comparing(GameSide::getSideNumber))
                .toList();
        Map<Long, Integer> totals = gameScoreService.totalsOf(
                game, sides.stream().map(GameSide::getId).toList());
        return new Act(locked, result, sides, totals, actorId);
    }

    private Long sideOf(Act act, PlaygroundPrincipal principal) {
        Set<Long> captained = gameLeagueTeams.captainOfLeagueTeamIds(principal);
        Set<Long> playedFor = gameLeagueTeams.playsForLeagueTeamIds(principal);
        Set<Long> standsIn = gameAthleteRepository
                .findPlaceRowsByGameIdIn(Set.of(act.game().getId()))
                .stream()
                .filter(athlete -> principal.id().equals(athlete.userId()) && athlete.playsOnASide())
                .map(AthletePlaceRow::sideId)
                .collect(Collectors.toSet());
        List<Predicate<GameSide>> inThisOrder = List.of(
                side -> side.getLeagueTeamId() != null && captained.contains(side.getLeagueTeamId()),
                side -> side.getLeagueTeamId() != null && playedFor.contains(side.getLeagueTeamId()),
                side -> standsIn.contains(side.getId()),
                side -> side.getId().equals(act.result().getReportedSideId()));
        return inThisOrder.stream()
                .flatMap(isTheirs -> act.sides().stream().filter(isTheirs))
                .map(GameSide::getId)
                .findFirst()
                .orElseThrow(WrongStateException::new);
    }

    private static void requireSideOf(Act act, Long winnerSideId) {
        if (winnerSideId != null && !act.sideIds().contains(winnerSideId)) {
            throw new ResourceNotFoundException("game-side", "id", winnerSideId);
        }
    }

    private Game done(Game game, String what) {
        gameEventPublisher.pushGameChanged(game.getId());
        log.info("The result of game {} was {}", game.getId(), what);
        return game;
    }
}
