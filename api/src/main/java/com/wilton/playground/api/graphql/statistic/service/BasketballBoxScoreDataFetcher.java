package com.wilton.playground.api.graphql.statistic.service;

import com.wilton.playground.api.graphql.statistic.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.api.graphql.statistic.dto.GameIdsAndPlayerIdsInput;
import graphql.relay.Connection;
import graphql.schema.DataFetchingEnvironment;

public interface BasketballBoxScoreDataFetcher {
    /**
     * Get box scores for players in games
     * @param input games and players to get stats for
     * @param dfe data fetching env
     * @return
     */
    Connection<BasketballBoxScoreGraphQLDto> basketballBoxScores(GameIdsAndPlayerIdsInput input, DataFetchingEnvironment dfe);
}
