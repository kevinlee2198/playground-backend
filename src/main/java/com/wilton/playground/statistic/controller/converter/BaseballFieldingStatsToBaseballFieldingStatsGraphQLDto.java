package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import org.springframework.core.convert.converter.Converter;

public class BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto
        implements Converter<BaseballFieldingStats, BaseballFieldingStatsGraphQLDto> {
    @Override
    public BaseballFieldingStatsGraphQLDto convert(BaseballFieldingStats source) {
        BaseballFieldingStatsGraphQLDto dto = new BaseballFieldingStatsGraphQLDto();
        dto.setId(source.getId());
        dto.setPlayerId(source.getPlayer().getId());
        dto.setGameId(source.getGame().getId());
        dto.setPutouts(source.getPutouts());
        dto.setAssists(source.getAssists());
        dto.setErrors(source.getErrors());
        dto.setFieldingPercentage(source.getFieldingPercentage());
        return dto;
    }
}
