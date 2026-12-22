package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.TennisStatsGraphQLDto;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import org.springframework.core.convert.converter.Converter;

public class TennisStatsToTennisStatsGraphQLDto implements Converter<TennisStats, TennisStatsGraphQLDto> {
    @Override
    public TennisStatsGraphQLDto convert(TennisStats source) {
        TennisStatsGraphQLDto destination = new TennisStatsGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setGameId(source.getGame().getId());
        destination.setVersion(source.getVersion());
        destination.setAces(source.getAces());
        destination.setDoubleFaults(source.getDoubleFaults());
        destination.setFirstServesIn(source.getFirstServesIn());
        destination.setFirstServeAttempts(source.getFirstServeAttempts());
        destination.setFirstServePointsWon(source.getFirstServePointsWon());
        destination.setFirstServePointsPlayed(source.getFirstServePointsPlayed());
        destination.setSecondServePointsWon(source.getSecondServePointsWon());
        destination.setSecondServePointsPlayed(source.getSecondServePointsPlayed());
        destination.setBreakPointsConverted(source.getBreakPointsConverted());
        destination.setBreakPointOpportunities(source.getBreakPointOpportunities());
        destination.setBreakPointsSaved(source.getBreakPointsSaved());
        destination.setBreakPointsFaced(source.getBreakPointsFaced());
        destination.setReturnPointsWon(source.getReturnPointsWon());
        destination.setReturnPointsPlayed(source.getReturnPointsPlayed());
        destination.setWinners(source.getWinners());
        destination.setUnforcedErrors(source.getUnforcedErrors());
        destination.setTotalPointsWon(source.getTotalPointsWon());
        return destination;
    }
}
