package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.PointsScore;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.SetsScore;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.domain.score.TennisScore;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.score.PointsScoreRepository;
import com.wilton.playground.core.repository.score.SetsScoreRepository;
import com.wilton.playground.core.repository.score.TennisScoreRepository;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.SaveGameScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.SideScoreRequest.Points;
import com.wilton.playground.core.service.dto.SideScoreRequest.Sets;
import com.wilton.playground.core.service.dto.SideScoreRequest.Tennis;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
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
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final PointsScoreRepository pointsScoreRepository;
    private final SetsScoreRepository setsScoreRepository;
    private final TennisScoreRepository tennisScoreRepository;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameMetadataService gameMetadataService;
    private final GameEventPublisher gameEventPublisher;
    private final List<GameScoreEditHook> gameScoreEditHooks;

    @Autowired
    GameScoreServiceImpl(
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            PointsScoreRepository pointsScoreRepository,
            SetsScoreRepository setsScoreRepository,
            TennisScoreRepository tennisScoreRepository,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameMetadataService gameMetadataService,
            GameEventPublisher gameEventPublisher,
            List<GameScoreEditHook> gameScoreEditHooks) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.pointsScoreRepository = pointsScoreRepository;
        this.setsScoreRepository = setsScoreRepository;
        this.tennisScoreRepository = tennisScoreRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameMetadataService = gameMetadataService;
        this.gameEventPublisher = gameEventPublisher;
        this.gameScoreEditHooks = gameScoreEditHooks;
    }

    @Override
    @Transactional
    public Game saveGameScore(SaveGameScoreRequest request, PlaygroundPrincipal principal) {
        Long gameId = request.gameId();
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        parentLock.requireCovers(game);
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, Action.UPDATE)), game, parentLock, principal);

        ParticipationType type = gameMetadataService.getGameMetadata(game).getParticipationType();
        List<Long> sideIds =
                request.sides().stream().map(SideScoreEntry::sideId).toList();
        if (!lockedSideIds(gameId, type).containsAll(sideIds)) {
            throw new ResourceNotFoundException("game-participant", "game-id", gameId);
        }

        ScoreKind kind = game.getSportType().scoreKind();
        List<NewScore> scores = checked(kind, request.sides());
        Map<Long, SideScore> stored = storedScores(kind, type, sideIds);
        Map<Long, Integer> totalsBefore = totalsOf(stored);
        write(kind, type, scores, stored);

        if (game.getGameStatus() == GameStatus.FINALIZED && game.getLeagueId() != null) {
            Map<Long, Integer> totalsAfter =
                    scores.stream().collect(Collectors.toMap(NewScore::sideId, NewScore::total));
            if (!totalsBefore.equals(totalsAfter)) {
                for (GameScoreEditHook hook : gameScoreEditHooks) {
                    hook.afterTeamScoreEdit(gameId, principal.id(), totalsBefore, totalsAfter);
                }
            }
        }
        gameEventPublisher.publishAfterCommit(new GameScoreUpdatedEvent(gameId, Instant.now()));
        return game;
    }

    @Override
    @Transactional
    public void saveLogged(SportType sportType, ParticipationType type, List<SideScoreEntry> bothSides) {
        ScoreKind kind = sportType.scoreKind();
        List<NewScore> scores = checked(kind, bothSides);
        List<Long> sideIds = scores.stream().map(NewScore::sideId).toList();
        write(kind, type, scores, storedScores(kind, type, sideIds));
    }

    @Override
    @Transactional
    public void saveTotals(Game lockedGame, Map<Long, Integer> totalsByTeamInstanceId) {
        ScoreKind kind = lockedGame.getSportType().scoreKind();
        requireAccepted(totalsByTeamInstanceId.values().stream().allMatch(kind::allowsTotal));
        Map<Long, SideScore> stored = storedScores(kind, ParticipationType.TEAM, totalsByTeamInstanceId.keySet());
        if (totalsOf(stored).equals(totalsByTeamInstanceId)) {
            return;
        }
        List<NewScore> scores = totalsByTeamInstanceId.entrySet().stream()
                .map(entry -> NewScore.ofTotal(entry.getKey(), entry.getValue()))
                .toList();
        write(kind, ParticipationType.TEAM, scores, stored);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, SideScore> scoresOf(ScoreKind kind, ParticipationType type, Collection<Long> sideIds) {
        return storedScores(kind, type, sideIds);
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
        Map<Long, List<Long>> teamIdsByGameId = teamInstanceRepository.findByGame_IdIn(kindByGameId.keySet()).stream()
                .collect(Collectors.groupingBy(
                        team -> team.getGame().getId(), Collectors.mapping(TeamInstance::getId, Collectors.toList())));

        Map<Long, GameScoreResult> results = new HashMap<>();
        kindByGameId.keySet().forEach(gameId -> results.put(gameId, new NotEntered()));
        results.putAll(resultsOf(ParticipationType.TEAM, teamIdsByGameId, kindByGameId));

        Set<Long> gameIdsWithoutTeams = new HashSet<>(kindByGameId.keySet());
        gameIdsWithoutTeams.removeAll(teamIdsByGameId.keySet());
        if (!gameIdsWithoutTeams.isEmpty()) {
            Map<Long, List<Long>> playerIdsByGameId =
                    individualParticipantRepository.findByGame_IdIn(gameIdsWithoutTeams).stream()
                            .collect(Collectors.groupingBy(
                                    player -> player.getGame().getId(),
                                    Collectors.mapping(IndividualParticipant::getId, Collectors.toList())));
            results.putAll(resultsOf(ParticipationType.INDIVIDUAL, playerIdsByGameId, kindByGameId));
        }
        return results;
    }

    private Set<Long> lockedSideIds(Long gameId, ParticipationType type) {
        return switch (type) {
            case TEAM ->
                teamInstanceRepository.findWithLockByGame_IdOrderByIdAsc(gameId).stream()
                        .map(TeamInstance::getId)
                        .collect(Collectors.toSet());
            case INDIVIDUAL ->
                individualParticipantRepository.findWithLockByGame_IdOrderByIdAsc(gameId).stream()
                        .map(IndividualParticipant::getId)
                        .collect(Collectors.toSet());
        };
    }

    private Map<Long, GameScoreResult> resultsOf(
            ParticipationType type, Map<Long, List<Long>> sideIdsByGameId, Map<Long, ScoreKind> kindByGameId) {
        Map<ScoreKind, List<Long>> sideIdsByKind = new EnumMap<>(ScoreKind.class);
        sideIdsByGameId.forEach((gameId, sideIds) -> sideIdsByKind
                .computeIfAbsent(kindByGameId.get(gameId), _ -> new ArrayList<>())
                .addAll(sideIds));
        Map<Long, Integer> totals = new HashMap<>();
        sideIdsByKind.forEach((kind, sideIds) -> totals.putAll(totalsOf(storedScores(kind, type, sideIds))));

        Map<Long, GameScoreResult> results = new HashMap<>();
        sideIdsByGameId.forEach((gameId, sideIds) -> results.put(gameId, GameScoreResult.between(sideIds, totals)));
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

    private void write(ScoreKind kind, ParticipationType type, List<NewScore> scores, Map<Long, SideScore> stored) {
        for (NewScore change : scores) {
            SideScore score = stored.containsKey(change.sideId())
                    ? stored.get(change.sideId())
                    : newRow(kind, type, change.sideId());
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

    private SideScore newRow(ScoreKind kind, ParticipationType type, Long sideId) {
        return switch (type) {
            case TEAM -> SideScore.of(kind, teamInstanceRepository.getReferenceById(sideId));
            case INDIVIDUAL -> SideScore.of(kind, individualParticipantRepository.getReferenceById(sideId));
        };
    }

    private Map<Long, SideScore> storedScores(ScoreKind kind, ParticipationType type, Collection<Long> sideIds) {
        if (sideIds.isEmpty()) {
            return Map.of();
        }
        List<? extends SideScore> scores =
                switch (type) {
                    case TEAM ->
                        switch (kind) {
                            case POINTS -> pointsScoreRepository.findByTeamInstance_IdIn(sideIds);
                            case SETS -> setsScoreRepository.findByTeamInstance_IdIn(sideIds);
                            case TENNIS -> tennisScoreRepository.findByTeamInstance_IdIn(sideIds);
                        };
                    case INDIVIDUAL ->
                        switch (kind) {
                            case POINTS -> pointsScoreRepository.findByIndividualParticipant_IdIn(sideIds);
                            case SETS -> setsScoreRepository.findByIndividualParticipant_IdIn(sideIds);
                            case TENNIS -> tennisScoreRepository.findByIndividualParticipant_IdIn(sideIds);
                        };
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
