package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;

final class CommonStatFields {

    private CommonStatFields() {}

    static void copy(AbstractStatistic source, AbstractStatisticGraphQLDto destination) {
        destination.setId(source.getId());
        destination.setUserId(source.getUserId());
        destination.setGameId(source.getGameId());
        destination.setVersion(source.getVersion());
    }
}
