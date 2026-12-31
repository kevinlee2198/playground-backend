package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.PointsScore;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.SetsScore;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.domain.score.TennisScore;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.score.PointsScoreRepository;
import com.wilton.playground.core.repository.score.SetsScoreRepository;
import com.wilton.playground.core.repository.score.TennisScoreRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.SideScoreRequest.Points;
import com.wilton.playground.core.service.dto.SideScoreRequest.Sets;
import com.wilton.playground.core.service.dto.SideScoreRequest.Tennis;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameScoreServiceImpl implements GameScoreService {

    private static final int MAX_SETS = 25;
    private static final int MAX_POINTS_IN_A_SET = 999;
    private static final int MAX_GAMES_IN_A_SET = 99;
    private static final int MAX_TIEBREAK_POINTS = 99;

    private record NewScore(Long sideId, int total, List<SetPoints> sets, List<TennisSet> tennisSets) {

        private static NewScore ofTotal(Long sideId, int total) {
            return new NewScore(sideId, total, List.of(), List.of());
        }
    }

    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final PointsScoreRepository pointsScoreRepository;
    private final SetsScoreRepository setsScoreRepository;
    private final TennisScoreRepository tennisScoreRepository;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameEventPublisher gameEventPublisher;
    private final GameResultWriter gameResultWriter;
    private final GameChanges gameChanges;

    @Autowired
    GameScoreServiceImpl(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            PointsScoreRepository pointsScoreRepository,
            SetsScoreRepository setsScoreRepository,
            TennisScoreRepository tennisScoreRepository,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameEventPublisher gameEventPublisher,
            GameResultWriter gameResultWriter,
            GameChanges gameChanges) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.pointsScoreRepository = pointsScoreRepository;
        this.setsScoreRepository = setsScoreRepository;
        this.tennisScoreRepository = tennisScoreRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameEventPublisher = gameEventPublisher;
        this.gameResultWriter = gameResultWriter;
        this.gameChanges = gameChanges;
    }

    @Override
    @Transactional
    public Game saveGameScore(SaveGameScoreRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        LockedGame locked = gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, GameAction.ENTER_RESULT)), locked, principal);
        Game game = locked.game();
        GameResult result = gameResultWriter.lockedOrNew(gameId);

        Set<Long> sideIds = request.sides().stream().map(SideScoreEntry::sideId).collect(Collectors.toSet());
        List<GameSide> lockedSides = gameSideRepository.findWithLockByGame_IdOrderByIdAsc(gameId);
        if (!lockedSides.stream()
                .map(GameSide::getId)
                .collect(Collectors.toSet())
                .containsAll(sideIds)) {
            throw new ResourceNotFoundException("game-side", "game-id", gameId);
        }

        ScoreKind kind = game.getSportType().scoreKind();
        List<NewScore> scores = checked(kind, request.sides());
        Map<Long, SideScore> stored = storedScores(kind, sideIds);
        Map<Long, Integer> totalsBefore = totalsOf(stored);
        write(kind, scores, stored);

        result.clearStated();
        if (game.getGameStatus() == GameStatus.SCHEDULED) {
            gameResultWriter.over(game, result);
        } else {
            gameResultWriter.save(result);
        }
        Map<Long, Integer> totalsAfter = scores.stream().collect(Collectors.toMap(NewScore::sideId, NewScore::total));
        if (game.getGameStatus() != GameStatus.IN_PROGRESS && !totalsBefore.equals(totalsAfter)) {
            List<Long> bySideNumber = lockedSides.stream()
                    .sorted(Comparator.comparing(GameSide::getSideNumber))
                    .map(GameSide::getId)
                    .toList();
            gameChanges.record(new GameChange(gameId, GameChangeAction.SCORE_SET, principal.id(), Instant.now())
                    .fromScore(bySideNumber.stream().map(totalsBefore::get).toList())
                    .toScore(bySideNumber.stream().map(totalsAfter::get).toList()));
        }
        gameEventPublisher.pushGameChanged(gameId);
        return game;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Integer> totalsOf(Game game, Collection<Long> sideIds) {
        return totalsOf(storedScores(game.getSportType().scoreKind(), sideIds));
    }

    @Override
    @Transactional
    public void deleteScores(Game lockedGame, Collection<Long> sideIds) {
        switch (lockedGame.getSportType().scoreKind()) {
            case POINTS -> pointsScoreRepository.deleteAll(pointsScoreRepository.findBySide_IdIn(sideIds));
            case SETS -> setsScoreRepository.deleteAll(setsScoreRepository.findBySide_IdIn(sideIds));
            case TENNIS -> tennisScoreRepository.deleteAll(tennisScoreRepository.findBySide_IdIn(sideIds));
        }
    }

    @Override
    @Transactional
    public void saveLogged(SportType sportType, List<SideScoreEntry> bothSides) {
        ScoreKind kind = sportType.scoreKind();
        List<NewScore> scores = checked(kind, bothSides);
        List<Long> sideIds = scores.stream().map(NewScore::sideId).toList();
        write(kind, scores, storedScores(kind, sideIds));
    }

    @Override
    @Transactional
    public void saveTotals(Game lockedGame, Map<Long, Integer> totalsBySideId) {
        ScoreKind kind = lockedGame.getSportType().scoreKind();
        requireAccepted(totalsBySideId.values().stream().allMatch(kind::allowsTotal));
        Map<Long, SideScore> stored = storedScores(kind, totalsBySideId.keySet());
        if (totalsOf(stored).equals(totalsBySideId)) {
            return;
        }
        List<NewScore> scores = totalsBySideId.entrySet().stream()
                .map(entry -> NewScore.ofTotal(entry.getKey(), entry.getValue()))
                .toList();
        write(kind, scores, stored);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, SideScore> scoresOf(ScoreKind kind, Collection<Long> sideIds) {
        return storedScores(kind, sideIds);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameScoreResult> resultsOf(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ScoreKind> kindByGameId = gameRepository.findAllById(gameIds).stream()
                .collect(Collectors.toMap(
                        Game::getId, game -> game.getSportType().scoreKind()));
        Map<Long, List<Long>> sideIdsByGameId = gameSideRepository.findByGame_IdIn(kindByGameId.keySet()).stream()
                .collect(Collectors.groupingBy(
                        side -> side.getGame().getId(), Collectors.mapping(GameSide::getId, Collectors.toList())));
        Map<ScoreKind, List<Long>> sideIdsByKind = new EnumMap<>(ScoreKind.class);
        sideIdsByGameId.forEach((gameId, sideIds) -> sideIdsByKind
                .computeIfAbsent(kindByGameId.get(gameId), _ -> new ArrayList<>())
                .addAll(sideIds));
        Map<Long, Integer> totals = new HashMap<>();
        sideIdsByKind.forEach((kind, sideIds) -> totals.putAll(totalsOf(storedScores(kind, sideIds))));

        Map<Long, GameScoreResult> results = new HashMap<>();
        for (Long gameId : kindByGameId.keySet()) {
            List<Long> sideIds = sideIdsByGameId.getOrDefault(gameId, List.of());
            results.put(gameId, GameScoreResult.between(sideIds, totals));
        }
        return results;
    }

    private static List<NewScore> checked(ScoreKind kind, List<SideScoreEntry> bothSides) {
        SideScoreEntry first = bothSides.getFirst();
        SideScoreEntry second = bothSides.getLast();
        if (bothSides.size() != 2 || first.sideId().equals(second.sideId())) {
            throw new InvalidRequestException();
        }
        return switch (kind) {
            case POINTS -> {
                if (!(first.score() instanceof Points(int ours)) || !(second.score() instanceof Points(int theirs))) {
                    throw new InvalidRequestException();
                }
                requireAccepted(kind.allowsTotal(ours) && kind.allowsTotal(theirs));
                yield List.of(NewScore.ofTotal(first.sideId(), ours), NewScore.ofTotal(second.sideId(), theirs));
            }
            case SETS -> {
                if (!(first.score() instanceof Sets(List<SetPoints> ours))
                        || !(second.score() instanceof Sets(List<SetPoints> theirs))) {
                    throw new InvalidRequestException();
                }
                requireSets(ours, theirs, SetPoints::points, MAX_POINTS_IN_A_SET);
                yield List.of(
                        new NewScore(first.sideId(), setsWon(ours, theirs, SetPoints::points), ours, List.of()),
                        new NewScore(second.sideId(), setsWon(theirs, ours, SetPoints::points), theirs, List.of()));
            }
            case TENNIS -> {
                if (!(first.score() instanceof Tennis(List<TennisSet> ours))
                        || !(second.score() instanceof Tennis(List<TennisSet> theirs))) {
                    throw new InvalidRequestException();
                }
                requireSets(ours, theirs, TennisSet::games, MAX_GAMES_IN_A_SET);
                requireTiebreaks(ours);
                requireTiebreaks(theirs);
                yield List.of(
                        new NewScore(first.sideId(), setsWon(ours, theirs, TennisSet::games), List.of(), ours),
                        new NewScore(second.sideId(), setsWon(theirs, ours, TennisSet::games), List.of(), theirs));
            }
        };
    }

    private static <T> void requireSets(List<T> ours, List<T> theirs, ToIntFunction<T> value, int max) {
        requireAccepted(!ours.isEmpty() && ours.size() <= MAX_SETS && ours.size() == theirs.size());
        for (int i = 0; i < ours.size(); i++) {
            requireAccepted(isBetweenZeroAnd(max, value.applyAsInt(ours.get(i)))
                    && isBetweenZeroAnd(max, value.applyAsInt(theirs.get(i))));
        }
    }

    private static void requireTiebreaks(List<TennisSet> sets) {
        for (TennisSet set : sets) {
            requireAccepted(
                    set.tiebreakPoints() == null || isBetweenZeroAnd(MAX_TIEBREAK_POINTS, set.tiebreakPoints()));
        }
    }

    private static boolean isBetweenZeroAnd(int max, int value) {
        return value >= 0 && value <= max;
    }

    private static void requireAccepted(boolean accepted) {
        if (!accepted) {
            throw new InputNotAcceptedException();
        }
    }

    private static <T> int setsWon(List<T> ours, List<T> theirs, ToIntFunction<T> value) {
        int won = 0;
        for (int i = 0; i < ours.size(); i++) {
            if (value.applyAsInt(ours.get(i)) > value.applyAsInt(theirs.get(i))) {
                won++;
            }
        }
        return won;
    }

    private void write(ScoreKind kind, List<NewScore> scores, Map<Long, SideScore> stored) {
        for (NewScore change : scores) {
            SideScore score = stored.containsKey(change.sideId())
                    ? stored.get(change.sideId())
                    : SideScore.of(kind, gameSideRepository.getReferenceById(change.sideId()));
            switch (score) {
                case PointsScore points -> {
                    points.setPoints(change.total());
                    pointsScoreRepository.save(points);
                }
                case SetsScore sets -> {
                    sets.change(change.total(), change.sets());
                    setsScoreRepository.save(sets);
                }
                case TennisScore tennis -> {
                    tennis.change(change.total(), change.tennisSets());
                    tennisScoreRepository.save(tennis);
                }
            }
        }
    }

    private Map<Long, SideScore> storedScores(ScoreKind kind, Collection<Long> sideIds) {
        if (sideIds.isEmpty()) {
            return Map.of();
        }
        List<? extends SideScore> scores =
                switch (kind) {
                    case POINTS -> pointsScoreRepository.findBySide_IdIn(sideIds);
                    case SETS -> setsScoreRepository.findBySide_IdIn(sideIds);
                    case TENNIS -> tennisScoreRepository.findBySide_IdIn(sideIds);
                };
        Map<Long, SideScore> scoreBySideId = new HashMap<>();
        for (SideScore score : scores) {
            scoreBySideId.put(score.sideId(), score);
        }
        return scoreBySideId;
    }

    private static Map<Long, Integer> totalsOf(Map<Long, SideScore> scores) {
        Map<Long, Integer> totals = new HashMap<>();
        scores.forEach((sideId, score) -> totals.put(sideId, score.total()));
        return totals;
    }
}
