package com.wilton.playground.api.graphql.statistic.converter;

import com.wilton.playground.api.graphql.game.converter.PlayerToPlayerGraphQLDto;
import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreResponse;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import org.springframework.core.convert.converter.Converter;

public class BasketballBoxScoreToSaveBasketballBoxScoreResponse implements Converter<BasketballBoxScore, SaveBasketballBoxScoreResponse> {
    @Override
    public SaveBasketballBoxScoreResponse convert(BasketballBoxScore source) {
        return new SaveBasketballBoxScoreResponse(
                new PlayerToPlayerGraphQLDto().convert(source.getPlayer()),
                source.getGame().getId(),
                source.getDefensiveRebounds(),
                source.getOffensiveRebounds(),
                source.getTotalRebounds(),
                source.getAssists(),
                source.getSteals(),
                source.getBlocks(),
                source.getTurnovers(),
                source.getPersonalFouls(),
                source.getPoints(),
                source.getFieldGoals().getMade(),
                source.getFieldGoals().getAttempted(),
                source.getFieldGoals().getPercentage(),
                source.getThreePointers().getMade(),
                source.getThreePointers().getAttempted(),
                source.getThreePointers().getPercentage(),
                source.getTwoPointers().getMade(),
                source.getTwoPointers().getAttempted(),
                source.getTwoPointers().getPercentage(),
                source.getFreeThrows().getMade(),
                source.getFreeThrows().getAttempted(),
                source.getFreeThrows().getPercentage()
        );
    }
}
