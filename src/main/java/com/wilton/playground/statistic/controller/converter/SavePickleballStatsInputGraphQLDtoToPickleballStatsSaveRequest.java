package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SavePickleballStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.PickleballStatsSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SavePickleballStatsInputGraphQLDtoToPickleballStatsSaveRequest
        implements Converter<SavePickleballStatsInputGraphQLDto, PickleballStatsSaveRequest> {
    @Override
    public @Nullable PickleballStatsSaveRequest convert(SavePickleballStatsInputGraphQLDto source) {
        return PickleballStatsSaveRequest.builder()
                .playerId(source.playerId())
                .gameId(source.gameId())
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
