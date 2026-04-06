package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveBasketballStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.BasketballStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveBasketballStatsInputGraphQLDtoToBasketballStatsSaveRequest
        implements Converter<SaveBasketballStatsInputGraphQLDto, BasketballStatsSaveRequest> {
    @Override
    public @Nullable BasketballStatsSaveRequest convert(SaveBasketballStatsInputGraphQLDto source) {
        return BasketballStatsSaveRequest.builder()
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
