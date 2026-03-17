package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest
        implements Converter<SaveBaseballBattingStatsInputGraphQLDto, BaseballBattingStatsSaveRequest> {
    @Override
    public @Nullable BaseballBattingStatsSaveRequest convert(SaveBaseballBattingStatsInputGraphQLDto source) {
        return BaseballBattingStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
                .atBats(source.atBats())
                .runs(source.runs())
                .hits(source.hits())
                .doubles(source.doubles())
                .triples(source.triples())
                .homeRuns(source.homeRuns())
                .rbi(source.rbi())
                .walks(source.walks())
                .strikeouts(source.strikeouts())
                .stolenBases(source.stolenBases())
                .caughtStealing(source.caughtStealing())
                .hitByPitch(source.hitByPitch())
                .sacrifices(source.sacrifices())
                .build();
    }
}
