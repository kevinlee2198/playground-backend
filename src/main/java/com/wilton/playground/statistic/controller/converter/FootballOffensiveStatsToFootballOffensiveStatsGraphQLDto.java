package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import org.springframework.core.convert.converter.Converter;

public class FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto
        implements Converter<FootballOffensiveStats, FootballOffensiveStatsGraphQLDto> {
    @Override
    public FootballOffensiveStatsGraphQLDto convert(FootballOffensiveStats source) {
        FootballOffensiveStatsGraphQLDto dto = new FootballOffensiveStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setUserId(source.getUser().getId());
        dto.setGameId(source.getGame().getId());
        dto.setVersion(source.getVersion());
        dto.setCompletions(source.getCompletions());
        dto.setPassAttempts(source.getPassAttempts());
        dto.setPassingYards(source.getPassingYards());
        dto.setPassingTouchdowns(source.getPassingTouchdowns());
        dto.setInterceptionsThrown(source.getInterceptionsThrown());
        dto.setSacksTaken(source.getSacksTaken());
        dto.setSackYardsLost(source.getSackYardsLost());
        dto.setRushAttempts(source.getRushAttempts());
        dto.setRushingYards(source.getRushingYards());
        dto.setRushingTouchdowns(source.getRushingTouchdowns());
        dto.setFumbles(source.getFumbles());
        dto.setFumblesLost(source.getFumblesLost());
        dto.setReceptions(source.getReceptions());
        dto.setTargets(source.getTargets());
        dto.setReceivingYards(source.getReceivingYards());
        dto.setReceivingTouchdowns(source.getReceivingTouchdowns());
        return dto;
    }
}
