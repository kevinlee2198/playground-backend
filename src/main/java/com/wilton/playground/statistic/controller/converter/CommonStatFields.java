package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;

final class CommonStatFields {

    private CommonStatFields() {}

    static void copy(AbstractStatistic source, AbstractStatisticGraphQLDto destination) {
        GameAthlete athlete = source.getAthlete();
        destination.setId(source.getId());
        destination.setUserId(athlete.getPerson().getUserId());
        destination.setGameId(athlete.getGame().getId());
        destination.setVersion(source.getVersion());
    }
}
