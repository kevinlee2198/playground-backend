package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.InvalidSportTypeError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FootballSpecialTeamsStatsController extends AbstractStatisticController {
    private final FootballSpecialTeamsStatsService footballSpecialTeamsStatsService;

    @Autowired
    public FootballSpecialTeamsStatsController(
            FootballSpecialTeamsStatsService footballSpecialTeamsStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.footballSpecialTeamsStatsService = footballSpecialTeamsStatsService;
    }

    @QueryMapping
    public Window<FootballSpecialTeamsStatsGraphQLDto> footballSpecialTeamsStats(
            @Argument @Valid FootballSpecialTeamsStatsFilterInputGraphQLDto input,
            @Argument List<FootballSpecialTeamsStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<FootballSpecialTeamsStats> stats = footballSpecialTeamsStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, FootballSpecialTeamsStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "FootballSpecialTeamsStats", field = "user")
    public Map<FootballSpecialTeamsStatsGraphQLDto, Object> user(
            List<FootballSpecialTeamsStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "FootballSpecialTeamsStats", field = "game")
    public Map<FootballSpecialTeamsStatsGraphQLDto, GameGraphQLDto> game(
            List<FootballSpecialTeamsStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveFootballSpecialTeamsStats(
            @Argument SaveFootballSpecialTeamsStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            FootballSpecialTeamsStatsSaveRequest request =
                    conversionService.convert(input, FootballSpecialTeamsStatsSaveRequest.class);
            FootballSpecialTeamsStats stats =
                    footballSpecialTeamsStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveFootballSpecialTeamsStatsResponseGraphQLDto(
                    conversionService.convert(stats, FootballSpecialTeamsStatsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveFootballSpecialTeamsStatsBulk(
            @Argument SaveFootballSpecialTeamsStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<FootballSpecialTeamsStatsSaveRequest> saveRequests = input.specialTeamsStats().stream()
                    .map(dto -> conversionService.convert(dto, FootballSpecialTeamsStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<FootballSpecialTeamsStats> statsList =
                    footballSpecialTeamsStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveFootballSpecialTeamsStatsBulkResponseGraphQLDto(statsList.stream()
                    .map(s -> conversionService.convert(s, FootballSpecialTeamsStatsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }
}
