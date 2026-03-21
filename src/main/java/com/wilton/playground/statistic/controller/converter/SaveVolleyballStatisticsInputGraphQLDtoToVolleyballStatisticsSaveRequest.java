package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest
        implements Converter<SaveVolleyballStatisticsInputGraphQLDto, VolleyballStatisticsSaveRequest> {
    @Override
    public @Nullable VolleyballStatisticsSaveRequest convert(SaveVolleyballStatisticsInputGraphQLDto source) {
        return VolleyballStatisticsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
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
