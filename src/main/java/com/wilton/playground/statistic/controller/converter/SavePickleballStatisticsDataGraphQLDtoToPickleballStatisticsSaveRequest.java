package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.PickleballStatisticsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SavePickleballStatisticsDataGraphQLDtoToPickleballStatisticsSaveRequest
        implements Converter<SavePickleballStatisticsDataGraphQLDto, PickleballStatisticsSaveRequest> {
    @Override
    public @Nullable PickleballStatisticsSaveRequest convert(SavePickleballStatisticsDataGraphQLDto source) {
        return PickleballStatisticsSaveRequest.builder()
                .playerId(source.playerId())
                .aces(source.aces())
                .faults(source.faults())
                .doubleFaults(source.doubleFaults())
                .pointsWon(source.pointsWon())
                .winners(source.winners())
                .unforcedErrors(source.unforcedErrors())
                .forcedErrors(source.forcedErrors())
                .dinks(source.dinks())
                .drives(source.drives())
                .drops(source.drops())
                .lobs(source.lobs())
                .volleys(source.volleys())
                .overheads(source.overheads())
                .build();
    }
}
