package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.VolleyballStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveVolleyballStatsDataGraphQLDtoToVolleyballStatsSaveRequest
        implements Converter<SaveVolleyballStatsDataGraphQLDto, VolleyballStatsSaveRequest> {
    @Override
    public @Nullable VolleyballStatsSaveRequest convert(SaveVolleyballStatsDataGraphQLDto source) {
        return VolleyballStatsSaveRequest.builder()
                .playerId(source.playerId())
                .kills(source.kills())
                .attackErrors(source.attackErrors())
                .attackAttempts(source.attackAttempts())
                .aces(source.aces())
                .serviceErrors(source.serviceErrors())
                .blocks(source.blocks())
                .blockErrors(source.blockErrors())
                .digs(source.digs())
                .receptionErrors(source.receptionErrors())
                .assists(source.assists())
                .build();
    }
}
