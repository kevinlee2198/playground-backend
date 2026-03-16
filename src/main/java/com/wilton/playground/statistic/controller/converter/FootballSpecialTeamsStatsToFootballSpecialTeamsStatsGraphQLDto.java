package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import org.springframework.core.convert.converter.Converter;

public class FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto
        implements Converter<FootballSpecialTeamsStats, FootballSpecialTeamsStatsGraphQLDto> {
    @Override
    public FootballSpecialTeamsStatsGraphQLDto convert(FootballSpecialTeamsStats source) {
        FootballSpecialTeamsStatsGraphQLDto dto = new FootballSpecialTeamsStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setPlayerId(source.getPlayer().getId());
        dto.setGameId(source.getGame().getId());
        dto.setFieldGoalsMade(source.getFieldGoalsMade());
        dto.setFieldGoalsAttempted(source.getFieldGoalsAttempted());
        dto.setLongestFieldGoal(source.getLongestFieldGoal());
        dto.setExtraPointsMade(source.getExtraPointsMade());
        dto.setExtraPointsAttempted(source.getExtraPointsAttempted());
        dto.setPunts(source.getPunts());
        dto.setPuntYards(source.getPuntYards());
        dto.setLongestPunt(source.getLongestPunt());
        dto.setPuntReturns(source.getPuntReturns());
        dto.setPuntReturnYards(source.getPuntReturnYards());
        dto.setPuntReturnTouchdowns(source.getPuntReturnTouchdowns());
        dto.setKickReturns(source.getKickReturns());
        dto.setKickReturnYards(source.getKickReturnYards());
        dto.setKickReturnTouchdowns(source.getKickReturnTouchdowns());
        return dto;
    }
}
