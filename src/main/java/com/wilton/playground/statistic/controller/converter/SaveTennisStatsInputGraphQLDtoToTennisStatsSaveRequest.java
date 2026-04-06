package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveTennisStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.TennisStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveTennisStatsInputGraphQLDtoToTennisStatsSaveRequest
        implements Converter<SaveTennisStatsInputGraphQLDto, TennisStatsSaveRequest> {
    @Override
    public @Nullable TennisStatsSaveRequest convert(SaveTennisStatsInputGraphQLDto source) {
        return TennisStatsSaveRequest.builder()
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
