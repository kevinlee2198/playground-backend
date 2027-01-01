package com.wilton.playground.core.controller;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.core.controller.dto.GameResultGraphQLDto.GameResultState;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.WaitingScoreGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.GameResultReads;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.ScoreStep;
import com.wilton.playground.core.service.dto.WaitingScore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameResultController {

    private final GameResults gameResults;
    private final GameResultReads gameResultReads;
    private final GameSideService gameSideService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameResultController(
            GameResults gameResults,
            GameResultReads gameResultReads,
            GameSideService gameSideService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameResults = gameResults;
        this.gameResultReads = gameResultReads;
        this.gameSideService = gameSideService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    record SideTotalInput(@NotNull Long sideId, @NotNull Integer total) {}

    record ReportGameResultInput(Long gameId, @NotNull List<@Valid SideTotalInput> totals) {}

    record ConfirmGameResultInput(Long gameId, @NotNull List<@Valid SideTotalInput> totals) {}

    record DisputeGameResultInput(
            Long gameId, @Size(max = 1000) String note) {}

    record WithdrawGameResultInput(Long gameId) {}

    record ReopenGameResultInput(
            Long gameId, @NotBlank @Size(max = 1000) String reason) {}

    record ForfeitGameInput(Long gameId, Long winnerSideId) {}

    record RecordGameWithoutScoreInput(Long gameId, Long winnerSideId) {}

    record ReportGameResultResponseGraphQLDto(GameGraphQLDto game) {}

    record ConfirmGameResultResponseGraphQLDto(GameGraphQLDto game) {}

    record DisputeGameResultResponseGraphQLDto(GameGraphQLDto game) {}

    record WithdrawGameResultResponseGraphQLDto(GameGraphQLDto game) {}

    record ReopenGameResultResponseGraphQLDto(GameGraphQLDto game) {}

    record ForfeitGameResponseGraphQLDto(GameGraphQLDto game) {}

    record RecordGameWithoutScoreResponseGraphQLDto(GameGraphQLDto game) {}

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object reportGameResult(
            @Argument @Valid ReportGameResultInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.report(input.gameId(), totalsBySide(input.totals()), principal);
        return new ReportGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object confirmGameResult(
            @Argument @Valid ConfirmGameResultInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.confirm(input.gameId(), totalsBySide(input.totals()), principal);
        return new ConfirmGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object disputeGameResult(
            @Argument @Valid DisputeGameResultInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.dispute(input.gameId(), input.note(), principal);
        return new DisputeGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object withdrawGameResult(
            @Argument WithdrawGameResultInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.withdraw(input.gameId(), principal);
        return new WithdrawGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object reopenGameResult(
            @Argument @Valid ReopenGameResultInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.reopen(input.gameId(), input.reason(), principal);
        return new ReopenGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object forfeitGame(
            @Argument ForfeitGameInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.forfeit(input.gameId(), input.winnerSideId(), principal);
        return new ForfeitGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object recordGameWithoutScore(
            @Argument RecordGameWithoutScoreInput input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameResults.recordWithoutScore(input.gameId(), input.winnerSideId(), principal);
        return new RecordGameWithoutScoreResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @BatchMapping(typeName = "Game", field = "result")
    public Map<GameGraphQLDto, GameResultGraphQLDto> result(List<GameGraphQLDto> games) {
        Map<Long, GameResult> results = gameResultReads.resultsOf(idsOfThoseOver(games));
        Map<GameGraphQLDto, GameResultGraphQLDto> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            GameResult result = results.getOrDefault(game.getId(), new GameResult(game.getId()));
            out.put(game, isOver(game) ? resultOf(game, result) : null);
        }
        return out;
    }

    private static GameResultGraphQLDto resultOf(GameGraphQLDto game, GameResult result) {
        return new GameResultGraphQLDto(game.getId(), stateOf(game, result), result.isStated());
    }

    private static GameResultState stateOf(GameGraphQLDto game, GameResult result) {
        if (result.isForfeit()) {
            return GameResultState.FORFEIT;
        }
        return game.getLeagueId() == null || result.isConfirmed()
                ? GameResultState.FINAL
                : GameResultState.NOT_CONFIRMED;
    }

    @BatchMapping(typeName = "GameResult", field = "waiting")
    public Map<GameResultGraphQLDto, WaitingScoreGraphQLDto> waiting(
            List<GameResultGraphQLDto> results, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> notConfirmed = results.stream()
                .filter(result -> result.state() == GameResultState.NOT_CONFIRMED)
                .map(GameResultGraphQLDto::gameId)
                .collect(Collectors.toSet());
        Map<Long, WaitingScore> scores = gameResultReads.waitingScores(notConfirmed, principal);
        Map<GameResultGraphQLDto, WaitingScoreGraphQLDto> waiting = new HashMap<>();
        for (GameResultGraphQLDto result : results) {
            WaitingScore score = scores.get(result.gameId());
            if (score != null) {
                waiting.put(
                        result,
                        new WaitingScoreGraphQLDto(
                                GameSideGraphQLDto.of(score.sentBy()), score.countsAt(), score.isDisputed()));
            }
        }
        return waiting;
    }

    @BatchMapping(typeName = "Game", field = "viewerScoreStep")
    public Map<GameGraphQLDto, ScoreStep> viewerScoreStep(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, ScoreStep> steps = gameResultReads.scoreSteps(
                games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet()), principal);
        Map<GameGraphQLDto, ScoreStep> out = new HashMap<>();
        games.forEach(game -> out.put(game, steps.get(game.getId())));
        return out;
    }

    @BatchMapping(typeName = "Game", field = "winnerSide")
    public Map<GameGraphQLDto, GameSideGraphQLDto> winnerSide(List<GameGraphQLDto> games) {
        Map<Long, Long> winnerIds = gameResultReads.winnerSideIdsOf(idsOfThoseOver(games));
        Map<Long, GameSide> winners = gameSideService.getSidesByIds(winnerIds.values());
        Map<GameGraphQLDto, GameSideGraphQLDto> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            Long winnerId = winnerIds.get(game.getId());
            GameSide winner = winnerId == null ? null : winners.get(winnerId);
            out.put(game, winner == null ? null : GameSideGraphQLDto.of(winner));
        }
        return out;
    }

    private static Set<Long> idsOfThoseOver(List<GameGraphQLDto> games) {
        return games.stream()
                .filter(GameResultController::isOver)
                .map(GameGraphQLDto::getId)
                .collect(Collectors.toSet());
    }

    private static boolean isOver(GameGraphQLDto game) {
        return game.getGameStatus() == GameStatus.COMPLETE;
    }

    private static Map<Long, Integer> totalsBySide(List<SideTotalInput> totals) {
        Map<Long, Integer> bySide = new HashMap<>();
        totals.forEach(total -> bySide.put(total.sideId(), total.total()));
        if (bySide.size() != totals.size()) {
            throw new InvalidRequestException();
        }
        return bySide;
    }
}
