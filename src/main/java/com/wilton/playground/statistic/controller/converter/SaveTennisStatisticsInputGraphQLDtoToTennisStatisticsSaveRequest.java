package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveTennisStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.TennisStatisticsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveTennisStatisticsInputGraphQLDtoToTennisStatisticsSaveRequest
        implements Converter<SaveTennisStatisticsInputGraphQLDto, TennisStatisticsSaveRequest> {
    @Override
    public @Nullable TennisStatisticsSaveRequest convert(SaveTennisStatisticsInputGraphQLDto source) {
        return TennisStatisticsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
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
