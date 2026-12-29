package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.controller.dto.ConfirmGameResultInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ConfirmGameResultResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DisputeGameResultInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DisputeGameResultResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ReportGameResultInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ReportGameResultResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.TeamTotalInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.VoidGameResultInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.VoidGameResultResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.GameNotReportableError;
import com.wilton.playground.league.competition.controller.dto.error.GameResultAlreadyConfirmedError;
import com.wilton.playground.league.competition.controller.dto.error.GameResultNotConfirmedError;
import com.wilton.playground.league.competition.controller.dto.error.GameResultNotReportedError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.ScoreNotEnteredError;
import com.wilton.playground.league.competition.controller.dto.error.SelfConfirmBlockedError;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.shared.controller.dto.error.RateLimitError;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameResultController {

    private final GameResultService gameResultService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameResultController(
            GameResultService gameResultService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameResultService = gameResultService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object reportGameResult(
            @Argument @Valid ReportGameResultInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameResult result = gameResultService.report(input.gameId(), totalsByTeam(input.totals()), principal);
        return new ReportGameResultResponseGraphQLDto(toResultDto(result));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object confirmGameResult(
            @Argument ConfirmGameResultInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ConfirmedGameResult confirmed = gameResultService.confirm(input.gameId(), principal);
            return new ConfirmGameResultResponseGraphQLDto(
                    toResultDto(confirmed.result()), gameGraphQLDtoFactory.create(confirmed.game()));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (GameNotReportableException e) {
            return new GameNotReportableError(e.getMessage(), e.getGameId(), e.getGameStatus());
        } catch (ScoreNotEnteredException e) {
            return new ScoreNotEnteredError(e.getMessage(), input.gameId());
        } catch (GameResultNotReportedException e) {
            return new GameResultNotReportedError(e.getMessage(), input.gameId());
        } catch (GameResultAlreadyConfirmedException e) {
            return new GameResultAlreadyConfirmedError(e.getMessage(), input.gameId());
        } catch (SelfConfirmBlockedException e) {
            return new SelfConfirmBlockedError(e.getMessage(), e.getGameId(), e.getUserId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object disputeGameResult(
            @Argument @Valid DisputeGameResultInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameResultService.dispute(input.gameId(), input.note(), principal);
            return new DisputeGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (RateLimitException e) {
            return RateLimitError.from(e);
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (GameResultNotReportedException e) {
            return new GameResultNotReportedError(e.getMessage(), input.gameId());
        } catch (GameResultAlreadyConfirmedException e) {
            return new GameResultAlreadyConfirmedError(e.getMessage(), input.gameId());
        } catch (GameNotReportableException e) {
            return new GameNotReportableError(e.getMessage(), e.getGameId(), e.getGameStatus());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object voidGameResult(
            @Argument @Valid VoidGameResultInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameResultService.voidResult(input.gameId(), input.reason(), principal);
            return new VoidGameResultResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (GameResultNotReportedException e) {
            return new GameResultNotReportedError(e.getMessage(), input.gameId());
        } catch (GameResultNotConfirmedException e) {
            return new GameResultNotConfirmedError(e.getMessage(), input.gameId());
        } catch (GameNotReportableException e) {
            return new GameNotReportableError(e.getMessage(), e.getGameId(), e.getGameStatus());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    private static Map<Long, Integer> totalsByTeam(List<TeamTotalInputGraphQLDto> totals) {
        if (totals == null) {
            return null;
        }
        Map<Long, Integer> byTeam = new HashMap<>();
        totals.forEach(total -> byTeam.put(total.teamInstanceId(), total.total()));
        return byTeam;
    }

    private GameResultGraphQLDto toResultDto(GameResult result) {
        return conversionService.convert(result, GameResultGraphQLDto.class);
    }
}
