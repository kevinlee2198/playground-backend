package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import org.springframework.core.convert.converter.Converter;

public class FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto
        implements Converter<FootballDefensiveStats, FootballDefensiveStatsGraphQLDto> {
    @Override
    public FootballDefensiveStatsGraphQLDto convert(FootballDefensiveStats source) {
        FootballDefensiveStatsGraphQLDto dto = new FootballDefensiveStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setUserId(source.getUser().getId());
        dto.setGameId(source.getGame().getId());
        dto.setVersion(source.getVersion());
        dto.setSoloTackles(source.getSoloTackles());
        dto.setAssistedTackles(source.getAssistedTackles());
        dto.setSacks(source.getSacks());
        dto.setTacklesForLoss(source.getTacklesForLoss());
        dto.setPassesDefended(source.getPassesDefended());
        dto.setInterceptions(source.getInterceptions());
        dto.setInterceptionReturnYards(source.getInterceptionReturnYards());
        dto.setInterceptionReturnTouchdowns(source.getInterceptionReturnTouchdowns());
        dto.setForcedFumbles(source.getForcedFumbles());
        dto.setFumbleRecoveries(source.getFumbleRecoveries());
        dto.setFumbleReturnYards(source.getFumbleReturnYards());
        dto.setFumbleReturnTouchdowns(source.getFumbleReturnTouchdowns());
        dto.setSafeties(source.getSafeties());
        return dto;
    }
}
