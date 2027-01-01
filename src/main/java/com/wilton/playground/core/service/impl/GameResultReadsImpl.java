package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.UnansweredScores;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameChangeRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameResultReads;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.ScoreStep;
import com.wilton.playground.core.service.dto.ShownGameChange;
import com.wilton.playground.core.service.dto.WaitingScore;
import com.wilton.playground.user.service.PersonDisplay;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameResultReadsImpl implements GameResultReads {

    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameChangeRepository gameChangeRepository;
    private final GameResultRepository gameResultRepository;
    private final GameScoreService gameScoreService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final PermissionService permissionService;
    private final GameAccessSql gameAccessSql;
    private final EntityManager entityManager;

    @Autowired
    GameResultReadsImpl(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameChangeRepository gameChangeRepository,
            GameResultRepository gameResultRepository,
            GameScoreService gameScoreService,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            PermissionService permissionService,
            GameAccessSql gameAccessSql,
            EntityManager entityManager) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameChangeRepository = gameChangeRepository;
        this.gameResultRepository = gameResultRepository;
        this.gameScoreService = gameScoreService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.permissionService = permissionService;
        this.gameAccessSql = gameAccessSql;
        this.entityManager = entityManager;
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

    @Override
    @Transactional(readOnly = true)
    public Map<Long, WaitingScore> waitingScores(Collection<Long> gameIds, PlaygroundPrincipal viewer) {
        Map<Long, GameResult> results = resultsOf(gameIds);
        List<Long> senderIds = results.values().stream()
                .filter(GameResult::isWaiting)
                .map(GameResult::getReportedSideId)
                .toList();
        if (senderIds.isEmpty()) {
            return Map.of();
        }
        List<GameSide> senders = gameSideRepository.findByIdIn(senderIds);
        Set<Long> seen = gamesWhoseWaitingScoreIsSeen(senders, viewer);
        Set<Long> archived = gameWriteGate.readOnlyGameIds(
                senders.stream().map(GameSide::getGame).toList());
        Map<Long, WaitingScore> waiting = new HashMap<>();
        for (GameSide sender : senders) {
            Game game = sender.getGame();
            Long gameId = game.getId();
            if (seen.contains(gameId)) {
                GameResult result = results.get(gameId);
                Instant countsAt = UnansweredScores.countsAt(game, result, archived.contains(gameId));
                waiting.put(gameId, new WaitingScore(sender, countsAt, result.wasObjectedTo()));
            }
        }
        return waiting;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ScoreStep> scoreSteps(Collection<Long> gameIds, PlaygroundPrincipal viewer) {
        if (viewer == null || gameIds.isEmpty()) {
            return Map.of();
        }
        SqlFragment step =
                ResultsThatWait.stepOfTheViewer(gameAccessSql.runBy(viewer).condition(), Instant.now());
        Query query = entityManager
                .createNativeQuery(
                        "SELECT g.id, " + step.sql() + " AS step FROM game g WHERE g.id IN (:gameIds)", Tuple.class)
                .setParameter("gameIds", gameIds)
                .setParameter("viewerUserId", viewer.id());
        step.parameters().forEach(query::setParameter);
        Map<Long, ScoreStep> steps = new HashMap<>();
        for (Object row : query.getResultList()) {
            Tuple game = (Tuple) row;
            String name = game.get("step", String.class);
            if (name != null) {
                steps.put(game.get("id", Long.class), ScoreStep.valueOf(name));
            }
        }
        return steps;
    }

    private Set<Long> gamesWhoseWaitingScoreIsSeen(List<GameSide> senders, PlaygroundPrincipal viewer) {
        Map<Long, List<Long>> teamIds = leagueTeamIdsByGameId(
                senders.stream().map(sender -> sender.getGame().getId()).toList());
        Map<Long, PermissionResource> resources = new HashMap<>();
        for (GameSide sender : senders) {
            Long gameId = sender.getGame().getId();
            ResourceAttributeEnricher game = ResourceAttributeEnrichers.withGameScope(
                    Map::of, null, sender.getGame().getLeagueId());
            resources.put(gameId, resultOf(gameId, game, teamIds.getOrDefault(gameId, List.of())));
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                gamePermissionPrincipals.buildWithLeagueTeams(viewer),
                resources.values().stream()
                        .map(result -> new PermissionActionsOnResource(result, PlaygroundResourceAction.SEE_WAITING))
                        .toList());
        return resources.keySet().stream()
                .filter(gameId -> answers.getOrDefault(resources.get(gameId), Map.of())
                        .getOrDefault(PlaygroundResourceAction.SEE_WAITING, false))
                .collect(Collectors.toSet());
    }

    private Map<Long, List<Long>> leagueTeamIdsByGameId(Collection<Long> gameIds) {
        return gameSideRepository.findIdRowsByGameIdIn(gameIds).stream()
                .filter(side -> side.leagueTeamId() != null)
                .collect(Collectors.groupingBy(
                        SideIdRow::gameId, Collectors.mapping(SideIdRow::leagueTeamId, Collectors.toList())));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ShownGameChange> changes(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal viewer, BlockedUserContext viewersBlocks) {
        GameAuthScope game = gameRepository.findAuthRowsByIdIn(Set.of(gameId)).stream()
                .findFirst()
                .map(row -> GameAuthScope.of(row, null))
                .orElse(null);
        if (game == null) {
            return null;
        }
        Map<PlaygroundResourceAction, Boolean> answers = permissionService.hasPermission(
                gamePermissionPrincipals.buildWithLeagueTeams(viewer),
                new PermissionActionsOnResource(
                        historyOf(game), PlaygroundResourceAction.SEE_CHANGES, PlaygroundResourceAction.READ_NOTES));
        if (!answers.getOrDefault(PlaygroundResourceAction.SEE_CHANGES, false)) {
            return null;
        }
        boolean readsNotes = answers.getOrDefault(PlaygroundResourceAction.READ_NOTES, false);
        return gameChangeRepository
                .findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort())
                .map(change -> shown(
                        change,
                        change.getNote() != null
                                && (readsNotes || viewer != null && viewer.id().equals(change.getByUserId()))
                                && (change.getAction() == GameChangeAction.RESULT_REOPENED
                                        || !PersonDisplay.hides(change.getByUserId(), viewersBlocks))));
    }

    private PermissionResource historyOf(GameAuthScope game) {
        Long gameId = game.gameId();
        List<Long> athleteUserIds = List.copyOf(gameAthleteRepository.findUserIdsByGameId(gameId));
        return resultOf(
                gameId,
                RosterResources.gameWithAthletes(game, gameOwnershipResolver.resolve(gameId), athleteUserIds),
                gameSideRepository.findLeagueTeamIdsByGameId(gameId));
    }

    private static PermissionResource resultOf(
            Long gameId, ResourceAttributeEnricher game, List<Long> sideLeagueTeamIds) {
        return PermissionResource.builder()
                .kind(GameRules.GAME_RESULT)
                .id("game-" + gameId)
                .attributes(ResourceAttributeEnrichers.withSideLeagueTeams(game, sideLeagueTeamIds)
                        .enrich())
                .build();
    }

    private static ShownGameChange shown(GameChange change, boolean withNote) {
        return new ShownGameChange(
                change.getId(),
                change.getAction(),
                change.getByUserId(),
                change.getChangedAt(),
                change.getSideId(),
                change.getScoreBefore(),
                change.getScoreAfter(),
                withNote ? change.getNote() : null);
    }
}
