package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveFootballOffensiveStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballOffensiveStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveFootballOffensiveStatsInputGraphQLDtoToFootballOffensiveStatsSaveRequest
        implements Converter<SaveFootballOffensiveStatsInputGraphQLDto, FootballOffensiveStatsSaveRequest> {
    @Override
    public @Nullable FootballOffensiveStatsSaveRequest convert(SaveFootballOffensiveStatsInputGraphQLDto source) {
        return FootballOffensiveStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
                .completions(source.completions())
                .passAttempts(source.passAttempts())
                .passingYards(source.passingYards())
                .passingTouchdowns(source.passingTouchdowns())
                .interceptionsThrown(source.interceptionsThrown())
                .sacksTaken(source.sacksTaken())
                .sackYardsLost(source.sackYardsLost())
                .rushAttempts(source.rushAttempts())
                .rushingYards(source.rushingYards())
                .rushingTouchdowns(source.rushingTouchdowns())
                .fumbles(source.fumbles())
                .fumblesLost(source.fumblesLost())
                .receptions(source.receptions())
                .targets(source.targets())
                .receivingYards(source.receivingYards())
                .receivingTouchdowns(source.receivingTouchdowns())
                .build();
    }
}
