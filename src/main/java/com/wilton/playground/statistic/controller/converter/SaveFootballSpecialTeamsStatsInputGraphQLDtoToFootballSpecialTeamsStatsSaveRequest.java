package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveFootballSpecialTeamsStatsInputGraphQLDtoToFootballSpecialTeamsStatsSaveRequest
        implements Converter<SaveFootballSpecialTeamsStatsInputGraphQLDto, FootballSpecialTeamsStatsSaveRequest> {
    @Override
    public @Nullable FootballSpecialTeamsStatsSaveRequest convert(SaveFootballSpecialTeamsStatsInputGraphQLDto source) {
        return FootballSpecialTeamsStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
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
