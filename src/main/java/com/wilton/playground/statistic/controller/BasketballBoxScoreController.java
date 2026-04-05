package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidSportTypeError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.event.BoxScoreSavedEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoreInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoreResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoresInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoresResponseGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BasketballBoxScoreController extends AbstractStatisticController {
    private final BasketballBoxScoreService basketballBoxScoreService;

    @Autowired
    public BasketballBoxScoreController(
            BasketballBoxScoreService basketballBoxScoreService,
            PlayerService playerService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService) {
        super(playerService, gameService, gameGraphQLDtoFactory, conversionService);
        this.basketballBoxScoreService = basketballBoxScoreService;
    }

    @QueryMapping
    public Window<BasketballBoxScoreGraphQLDto> basketballBoxScores(
            @Argument BasketballBoxScoreFilterInputGraphQLDto input,
            @Argument List<BasketballBoxScoreSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        if ((input.gameIds() == null || input.gameIds().isEmpty())
                && (input.playerIds() == null || input.playerIds().isEmpty())) {
            throw new IllegalArgumentException("At least one of gameIds or playerIds must be provided");
        }

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<BasketballBoxScore> boxScores = basketballBoxScoreService.getBoxScores(
                input.gameIds(),
                input.playerIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext);
        return boxScores.map(boxScore -> conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class));
    }

    @BatchMapping(typeName = "BasketballBoxScore", field = "player")
    public Map<BasketballBoxScoreGraphQLDto, PlayerGraphQLDto> player(
            List<BasketballBoxScoreGraphQLDto> scoreDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapPlayer(scoreDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "BasketballBoxScore", field = "game")
    public Map<BasketballBoxScoreGraphQLDto, GameGraphQLDto> game(
            List<BasketballBoxScoreGraphQLDto> scoreDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(scoreDtos, principal, blockedUserContext);
    }

    @SchemaMapping(typeName = "BoxScoreSavedEvent", field = "basketballBoxScores")
    public List<BasketballBoxScoreGraphQLDto> basketballBoxScores(
            BoxScoreSavedEventGraphQLDto event,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        var scrollable = Scrollable.ofSize(event.boxScoreIds().size());
        return basketballBoxScoreService
                .getBoxScores(Set.of(event.gameId()), Set.of(), scrollable, principal, blockedUserContext)
                .getContent()
                .stream()
                .filter(bs -> event.boxScoreIds().contains(bs.getId()))
                .map(bs -> conversionService.convert(bs, BasketballBoxScoreGraphQLDto.class))
                .toList();
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBasketballBoxScore(
            @Argument SaveBasketballBoxScoreInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            BasketballBoxScoreSaveRequest request =
                    conversionService.convert(input, BasketballBoxScoreSaveRequest.class);
            BasketballBoxScore boxScore =
                    basketballBoxScoreService.saveBoxScore(request, principal, blockedUserContext);
            return new SaveBasketballBoxScoreResponseGraphQLDto(
                    conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBasketballBoxScores(
            @Argument SaveBasketballBoxScoresInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            Set<BasketballBoxScoreSaveRequest> saveRequests = input.basketballBoxScores().stream()
                    .map(dto -> conversionService.convert(dto, BasketballBoxScoreSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .collect(Collectors.toSet());
            List<BasketballBoxScore> boxScores =
                    basketballBoxScoreService.saveBoxScores(saveRequests, principal, blockedUserContext);
            return new SaveBasketballBoxScoresResponseGraphQLDto(boxScores.stream()
                    .map(boxScore -> conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }
}
