package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest
        implements Converter<SaveBaseballFieldingStatsDataGraphQLDto, BaseballFieldingStatsSaveRequest> {
    @Override
    public @Nullable BaseballFieldingStatsSaveRequest convert(SaveBaseballFieldingStatsDataGraphQLDto source) {
        return BaseballFieldingStatsSaveRequest.builder()
                .playerId(source.playerId())
                .putouts(source.putouts())
                .assists(source.assists())
                .errors(source.errors())
                .build();
    }
}
