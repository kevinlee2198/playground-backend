package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.PickleballStatisticsGraphQLDto;
import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import org.springframework.core.convert.converter.Converter;

public class PickleballStatisticsToPickleballStatisticsGraphQLDto
        implements Converter<PickleballStatistics, PickleballStatisticsGraphQLDto> {
    @Override
    public PickleballStatisticsGraphQLDto convert(PickleballStatistics source) {
        PickleballStatisticsGraphQLDto destination = new PickleballStatisticsGraphQLDto();
        destination.setId(source.getId());
        destination.setPlayerId(source.getPlayer().getId());
        destination.setGameId(source.getGame().getId());
        destination.setAces(source.getAces());
        destination.setFaults(source.getFaults());
        destination.setDoubleFaults(source.getDoubleFaults());
        destination.setPointsWon(source.getPointsWon());
        destination.setWinners(source.getWinners());
        destination.setUnforcedErrors(source.getUnforcedErrors());
        destination.setForcedErrors(source.getForcedErrors());
        destination.setDinks(source.getDinks());
        destination.setDrives(source.getDrives());
        destination.setDrops(source.getDrops());
        destination.setLobs(source.getLobs());
        destination.setVolleys(source.getVolleys());
        destination.setOverheads(source.getOverheads());
        return destination;
    }
}
