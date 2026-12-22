package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.PickleballStatsGraphQLDto;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import org.springframework.core.convert.converter.Converter;

public class PickleballStatsToPickleballStatsGraphQLDto
        implements Converter<PickleballStats, PickleballStatsGraphQLDto> {
    @Override
    public PickleballStatsGraphQLDto convert(PickleballStats source) {
        PickleballStatsGraphQLDto destination = new PickleballStatsGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setGameId(source.getGame().getId());
        destination.setVersion(source.getVersion());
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
