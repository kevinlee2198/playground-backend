package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequest
        implements Converter<SaveFootballSpecialTeamsStatsDataGraphQLDto, FootballSpecialTeamsStatsSaveRequest> {
    @Override
    public @Nullable FootballSpecialTeamsStatsSaveRequest convert(SaveFootballSpecialTeamsStatsDataGraphQLDto source) {
        return FootballSpecialTeamsStatsSaveRequest.builder()
                .playerId(source.playerId())
                .fieldGoalsMade(source.fieldGoalsMade())
                .fieldGoalsAttempted(source.fieldGoalsAttempted())
                .longestFieldGoal(source.longestFieldGoal())
                .extraPointsMade(source.extraPointsMade())
                .extraPointsAttempted(source.extraPointsAttempted())
                .punts(source.punts())
                .puntYards(source.puntYards())
                .longestPunt(source.longestPunt())
                .puntReturns(source.puntReturns())
                .puntReturnYards(source.puntReturnYards())
                .puntReturnTouchdowns(source.puntReturnTouchdowns())
                .kickReturns(source.kickReturns())
                .kickReturnYards(source.kickReturnYards())
                .kickReturnTouchdowns(source.kickReturnTouchdowns())
                .build();
    }
}
