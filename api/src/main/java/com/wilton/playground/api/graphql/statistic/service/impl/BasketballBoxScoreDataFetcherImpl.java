package com.wilton.playground.api.graphql.statistic.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.statistic.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.api.graphql.statistic.dto.GameIdsAndPlayerIdsInput;
import com.wilton.playground.api.graphql.statistic.service.BasketballBoxScoreDataFetcher;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.statistic.service.BasketballBoxScoreService;
import graphql.relay.Connection;
import graphql.relay.SimpleListConnection;
import graphql.schema.DataFetchingEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.List;

@DgsComponent
public class BasketballBoxScoreDataFetcherImpl implements BasketballBoxScoreDataFetcher {
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final ConversionService conversionService;

    @Autowired
    public BasketballBoxScoreDataFetcherImpl(BasketballBoxScoreService basketballBoxScoreService, ConversionService conversionService) {
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.conversionService = conversionService;
    }


    @Override
    @DgsQuery
    public Connection<BasketballBoxScoreGraphQLDto> basketballBoxScores(@InputArgument GameIdsAndPlayerIdsInput input, DataFetchingEnvironment dfe) {
        List<BasketballBoxScore> basketballBoxScores = basketballBoxScoreService.getBoxScores(input.gameIds(), input.playerIds());
        return new SimpleListConnection<>(basketballBoxScores.stream()
                .map(basketballBoxScore -> conversionService.convert(basketballBoxScore, BasketballBoxScoreGraphQLDto.class))
                .toList())
                .get(dfe);
    }
}
