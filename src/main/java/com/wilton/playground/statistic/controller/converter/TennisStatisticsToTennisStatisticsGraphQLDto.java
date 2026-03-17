package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.TennisStatisticsGraphQLDto;
import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import org.springframework.core.convert.converter.Converter;

public class TennisStatisticsToTennisStatisticsGraphQLDto
        implements Converter<TennisStatistics, TennisStatisticsGraphQLDto> {
    @Override
    public TennisStatisticsGraphQLDto convert(TennisStatistics source) {
        TennisStatisticsGraphQLDto destination = new TennisStatisticsGraphQLDto();
        destination.setId(source.getId());
        destination.setPlayerId(source.getPlayer().getId());
        destination.setGameId(source.getGame().getId());
        destination.setAces(source.getAces());
        destination.setDoubleFaults(source.getDoubleFaults());
        destination.setFirstServesIn(source.getFirstServesIn());
        destination.setFirstServeAttempts(source.getFirstServeAttempts());
        destination.setFirstServePointsWon(source.getFirstServePointsWon());
        destination.setFirstServePointsPlayed(source.getFirstServePointsPlayed());
        destination.setSecondServePointsWon(source.getSecondServePointsWon());
        destination.setSecondServePointsPlayed(source.getSecondServePointsPlayed());
        destination.setBreakPointsConverted(source.getBreakPointsConverted());
        destination.setBreakPointsFaced(source.getBreakPointsFaced());
        destination.setReturnPointsWon(source.getReturnPointsWon());
        destination.setReturnPointsPlayed(source.getReturnPointsPlayed());
        destination.setWinners(source.getWinners());
        destination.setUnforcedErrors(source.getUnforcedErrors());
        destination.setTotalPointsWon(source.getTotalPointsWon());
        return destination;
    }
}
