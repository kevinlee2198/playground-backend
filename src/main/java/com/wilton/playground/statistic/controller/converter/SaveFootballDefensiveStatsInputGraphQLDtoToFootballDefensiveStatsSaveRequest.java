package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballDefensiveStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveFootballDefensiveStatsInputGraphQLDtoToFootballDefensiveStatsSaveRequest
        implements Converter<SaveFootballDefensiveStatsInputGraphQLDto, FootballDefensiveStatsSaveRequest> {
    @Override
    public @Nullable FootballDefensiveStatsSaveRequest convert(SaveFootballDefensiveStatsInputGraphQLDto source) {
        return FootballDefensiveStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
                .soloTackles(source.soloTackles())
                .assistedTackles(source.assistedTackles())
                .sacks(source.sacks())
                .tacklesForLoss(source.tacklesForLoss())
                .passesDefended(source.passesDefended())
                .interceptions(source.interceptions())
                .interceptionReturnYards(source.interceptionReturnYards())
                .interceptionReturnTouchdowns(source.interceptionReturnTouchdowns())
                .forcedFumbles(source.forcedFumbles())
                .fumbleRecoveries(source.fumbleRecoveries())
                .fumbleReturnYards(source.fumbleReturnYards())
                .fumbleReturnTouchdowns(source.fumbleReturnTouchdowns())
                .safeties(source.safeties())
                .build();
    }
}
