package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import org.springframework.core.convert.converter.Converter;

public class BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto
        implements Converter<BaseballPitchingStats, BaseballPitchingStatsGraphQLDto> {
    @Override
    public BaseballPitchingStatsGraphQLDto convert(BaseballPitchingStats source) {
        BaseballPitchingStatsGraphQLDto dto = new BaseballPitchingStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setUserId(source.getUser().getId());
        dto.setGameId(source.getGame().getId());
        dto.setVersion(source.getVersion());
        if (source.getInningsPitchedThirds() != null) {
            dto.setInningsPitched(BaseballPitchingStats.thirdsToInningsPitched(source.getInningsPitchedThirds()));
        }
        dto.setHitsAllowed(source.getHitsAllowed());
        dto.setRunsAllowed(source.getRunsAllowed());
        dto.setEarnedRuns(source.getEarnedRuns());
        dto.setWalks(source.getWalks());
        dto.setStrikeouts(source.getStrikeouts());
        dto.setHomeRunsAllowed(source.getHomeRunsAllowed());
        dto.setHitBatsmen(source.getHitBatsmen());
        dto.setWildPitches(source.getWildPitches());
        dto.setPitchCount(source.getPitchCount());
        dto.setWin(source.getWin());
        dto.setLoss(source.getLoss());
        dto.setCreditedSave(source.getCreditedSave());
        dto.setEra(source.getEra());
        return dto;
    }
}
