package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveTennisStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.TennisStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveTennisStatsDataGraphQLDtoToTennisStatsSaveRequest
        implements Converter<SaveTennisStatsDataGraphQLDto, TennisStatsSaveRequest> {
    @Override
    public @Nullable TennisStatsSaveRequest convert(SaveTennisStatsDataGraphQLDto source) {
        return TennisStatsSaveRequest.builder()
                .playerId(source.playerId())
                .aces(source.aces())
                .doubleFaults(source.doubleFaults())
                .firstServesIn(source.firstServesIn())
                .firstServeAttempts(source.firstServeAttempts())
                .firstServePointsWon(source.firstServePointsWon())
                .firstServePointsPlayed(source.firstServePointsPlayed())
                .secondServePointsWon(source.secondServePointsWon())
                .secondServePointsPlayed(source.secondServePointsPlayed())
                .breakPointsConverted(source.breakPointsConverted())
                .breakPointsFaced(source.breakPointsFaced())
                .returnPointsWon(source.returnPointsWon())
                .returnPointsPlayed(source.returnPointsPlayed())
                .winners(source.winners())
                .unforcedErrors(source.unforcedErrors())
                .totalPointsWon(source.totalPointsWon())
                .build();
    }
}
