package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest
        implements Converter<SaveBaseballFieldingStatsInputGraphQLDto, BaseballFieldingStatsSaveRequest> {
    @Override
    public @Nullable BaseballFieldingStatsSaveRequest convert(SaveBaseballFieldingStatsInputGraphQLDto source) {
        return BaseballFieldingStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
                .putouts(source.putouts())
                .assists(source.assists())
                .errors(source.errors())
                .build();
    }
}
