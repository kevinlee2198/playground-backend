package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SoccerStatsGraphQLDto;
import com.wilton.playground.statistic.domain.soccer.SoccerStats;
import org.springframework.core.convert.converter.Converter;

public class SoccerStatsToSoccerStatsGraphQLDto implements Converter<SoccerStats, SoccerStatsGraphQLDto> {
    @Override
    public SoccerStatsGraphQLDto convert(SoccerStats source) {
        SoccerStatsGraphQLDto destination = new SoccerStatsGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setGameId(source.getGame().getId());
        destination.setVersion(source.getVersion());
        destination.setGoals(source.getGoals());
        destination.setAssists(source.getAssists());
        destination.setShots(source.getShots());
        destination.setShotsOnTarget(source.getShotsOnTarget());
        destination.setSaves(source.getSaves());
        destination.setYellowCards(source.getYellowCards());
        destination.setRedCards(source.getRedCards());
        return destination;
    }
}
