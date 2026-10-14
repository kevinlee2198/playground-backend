package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameSeriesToGameSeriesGraphQLDto implements Converter<GameSeries, GameSeriesGraphQLDto> {

    @Override
    public @Nullable GameSeriesGraphQLDto convert(GameSeries source) {
        GameSeriesGraphQLDto destination = new GameSeriesGraphQLDto();
        destination.setId(source.getId());
        destination.setGroupId(source.getGroupId());
        destination.setName(source.getName());
        destination.setRrule(source.getRrule());
        destination.setDtstart(source.getDtstart());
        destination.setDurationMinutes(source.getDurationMinutes());
        destination.setLocationName(source.getLocationName());
        destination.setLocationCoordinates(GameSeriesCoordinates.toCoordinates(source.getLocationGeo()));
        destination.setSportType(source.getSportType());
        destination.setGameDefaults(source.getGameDefaults());
        destination.setSkipDates(List.of(source.getSkipDates()));
        destination.setMaxParticipants(source.getMaxParticipants());
        destination.setStatus(source.getStatus());
        return destination;
    }
}
