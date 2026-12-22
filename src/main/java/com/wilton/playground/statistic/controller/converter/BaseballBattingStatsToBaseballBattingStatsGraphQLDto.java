package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import org.springframework.core.convert.converter.Converter;

public class BaseballBattingStatsToBaseballBattingStatsGraphQLDto
        implements Converter<BaseballBattingStats, BaseballBattingStatsGraphQLDto> {
    @Override
    public BaseballBattingStatsGraphQLDto convert(BaseballBattingStats source) {
        BaseballBattingStatsGraphQLDto dto = new BaseballBattingStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setUserId(source.getUser().getId());
        dto.setGameId(source.getGame().getId());
        dto.setVersion(source.getVersion());
        dto.setAtBats(source.getAtBats());
        dto.setRuns(source.getRuns());
        dto.setHits(source.getHits());
        dto.setDoubles(source.getDoubles());
        dto.setTriples(source.getTriples());
        dto.setHomeRuns(source.getHomeRuns());
        dto.setRbi(source.getRbi());
        dto.setWalks(source.getWalks());
        dto.setStrikeouts(source.getStrikeouts());
        dto.setStolenBases(source.getStolenBases());
        dto.setCaughtStealing(source.getCaughtStealing());
        dto.setHitByPitch(source.getHitByPitch());
        dto.setSacrifices(source.getSacrifices());
        dto.setBattingAverage(source.getBattingAverage());
        return dto;
    }
}
