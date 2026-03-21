package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.VolleyballStatisticsGraphQLDto;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import org.springframework.core.convert.converter.Converter;

public class VolleyballStatisticsToVolleyballStatisticsGraphQLDto
        implements Converter<VolleyballStatistics, VolleyballStatisticsGraphQLDto> {
    @Override
    public VolleyballStatisticsGraphQLDto convert(VolleyballStatistics source) {
        VolleyballStatisticsGraphQLDto destination = new VolleyballStatisticsGraphQLDto();
        destination.setId(source.getId());
        destination.setPlayerId(source.getPlayer().getId());
        destination.setGameId(source.getGame().getId());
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
