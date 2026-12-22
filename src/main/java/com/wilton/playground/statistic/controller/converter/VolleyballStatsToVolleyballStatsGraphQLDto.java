package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import org.springframework.core.convert.converter.Converter;

public class VolleyballStatsToVolleyballStatsGraphQLDto
        implements Converter<VolleyballStats, VolleyballStatsGraphQLDto> {
    @Override
    public VolleyballStatsGraphQLDto convert(VolleyballStats source) {
        VolleyballStatsGraphQLDto destination = new VolleyballStatsGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setGameId(source.getGame().getId());
        destination.setVersion(source.getVersion());
        destination.setKills(source.getKills());
        destination.setAttackErrors(source.getAttackErrors());
        destination.setAttackAttempts(source.getAttackAttempts());
        destination.setAces(source.getAces());
        destination.setServiceErrors(source.getServiceErrors());
        destination.setBlocks(source.getBlocks());
        destination.setBlockErrors(source.getBlockErrors());
        destination.setDigs(source.getDigs());
        destination.setReceptionErrors(source.getReceptionErrors());
        destination.setAssists(source.getAssists());
        destination.setPoints(source.getPoints());
        return destination;
    }
}
