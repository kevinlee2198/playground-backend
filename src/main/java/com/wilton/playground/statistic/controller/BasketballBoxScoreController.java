package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.GameIdsAndPlayerIdsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoreInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballBoxScoresGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.awt.*;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BasketballBoxScoreController {
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final PlayerService playerService;
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    public BasketballBoxScoreController(
            BasketballBoxScoreService basketballBoxScoreService,
            PlayerService playerService,
            GameService gameService,
            ConversionService conversionService) {
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.playerService = playerService;
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public Window<BasketballBoxScoreGraphQLDto> basketballBoxScores(
            @Argument GameIdsAndPlayerIdsInputGraphQLDto input,
            @Argument List<BasketballBoxScoreSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        // 1. Build the Sort Object
        Sort sortObj = buildSort(sort);

        // 2. Handle Pagination (first/after)
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());
        Limit limit = Limit.of(subrange.count().orElse(10));

        Window<BasketballBoxScore> boxScores = basketballBoxScoreService.getBoxScores(
                input.gameIds(), input.playerIds(), new Scrollable(position, limit, sortObj), playgroundPrincipal);
        return boxScores.map(boxScore -> conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class));
    }

    /**
     * Helper to convert GraphQL input to Spring Data Sort
     */
    private Sort buildSort(List<BasketballBoxScoreSortInputGraphQLDto> sortInputs) {
        Sort primarySort = Sort.unsorted();

        if (CollectionUtils.isNotEmpty(sortInputs)) {
            for (BasketballBoxScoreSortInputGraphQLDto input : sortInputs) {
                Sort.Order order =
                        new Sort.Order(input.direction(), input.field().getEntityProperty());
                primarySort = primarySort.and(Sort.by(order));
            }
        }

        // ALWAYS add a tie-breaker (Player ID + Game ID)
        // If you don't do this, pagination will skip rows if multiple players have the same points.
        return primarySort.and(Sort.by("game.id", "player.id"));
    }

    @BatchMapping(typeName = "BasketballBoxScore")
    public Map<BasketballBoxScoreGraphQLDto, PlayerGraphQLDto> player(List<BasketballBoxScoreGraphQLDto> scoreDtos) {
        Set<Long> playerIds = scoreDtos.stream()
                .map(BasketballBoxScoreGraphQLDto::getPlayerId)
                .collect(Collectors.toSet());

        Map<Long, PlayerGraphQLDto> playerMap = playerService.getPlayers(playerIds).stream()
                .map(p -> conversionService.convert(p, PlayerGraphQLDto.class))
                .collect(Collectors.toMap(PlayerGraphQLDto::getId, Function.identity()));

        return scoreDtos.stream()
                .collect(Collectors.toMap(
                        Function.identity(), // Key must be the exact DTO instance from the list
                        dto -> playerMap.get(dto.getPlayerId())));
    }

    @BatchMapping(typeName = "BasketballBoxScore")
    public Map<BasketballBoxScoreGraphQLDto, GameGraphQLDto> game(List<BasketballBoxScoreGraphQLDto> scoreDtos) {
        Set<Long> gameIds =
                scoreDtos.stream().map(BasketballBoxScoreGraphQLDto::getGameId).collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameMap = gameService.getGames(gameIds).stream()
                .map(g -> conversionService.convert(g, GameGraphQLDto.class))
                .collect(Collectors.toMap(GameGraphQLDto::getId, Function.identity()));

        return scoreDtos.stream().collect(Collectors.toMap(Function.identity(), dto -> gameMap.get(dto.getGameId())));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public SaveBasketballBoxScoresGraphQLDto saveBasketballBoxScores(
            @Argument SaveBasketballBoxScoreInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Set<BasketballBoxScoreSaveRequest> saveRequests = input.basketballBoxScores().stream()
                .map(dto -> conversionService.convert(dto, BasketballBoxScoreSaveRequest.class))
                .collect(Collectors.toSet());
        List<BasketballBoxScore> boxScores = basketballBoxScoreService.saveBoxScores(saveRequests, playgroundPrincipal);
        SaveBasketballBoxScoresGraphQLDto returnObject = new SaveBasketballBoxScoresGraphQLDto();
        returnObject.setBasketballBoxScores(boxScores.stream()
                .map(boxScore -> conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class))
                .toList());
        return returnObject;
    }
}
