package com.wilton.playground.api.graphql.statistic.converter;

import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreInput;
import com.wilton.playground.game.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class SaveBasketballBoxScoreInputToBasketballBoxScoreSaveRequest implements Converter<SaveBasketballBoxScoreInput, BasketballBoxScoreSaveRequest> {
    @Override
    public BasketballBoxScoreSaveRequest convert(SaveBasketballBoxScoreInput source) {
        return BasketballBoxScoreSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
                .threePointersMade(source.threePointersMade())
                .threePointersAttempted(source.threePointersAttempted())
                .twoPointersMade(source.twoPointersMade())
                .twoPointersAttempted(source.twoPointersAttempted())
                .freeThrowsMade(source.freeThrowsMade())
                .freeThrowsAttempted(source.freeThrowsAttempted())
                .offensiveRebounds(source.offensiveRebounds())
                .defensiveRebounds(source.defensiveRebounds())
                .assists(source.assists())
                .steals(source.steals())
                .blocks(source.blocks())
                .turnovers(source.turnovers())
                .personalFouls(source.personalFouls())
                .build();
    }
}
