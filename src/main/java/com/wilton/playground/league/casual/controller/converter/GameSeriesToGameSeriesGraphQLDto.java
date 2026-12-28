package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceToPlaceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.util.List;
import org.springframework.core.convert.converter.Converter;

public class GameSeriesToGameSeriesGraphQLDto implements Converter<GameSeries, GameSeriesGraphQLDto> {

    private final PlaceToPlaceGraphQLDto placeConverter = new PlaceToPlaceGraphQLDto();

    @Override
    public GameSeriesGraphQLDto convert(GameSeries source) {
        GameSeriesGraphQLDto destination = new GameSeriesGraphQLDto();
        destination.setId(source.getId());
        destination.setGroupId(source.getGroupId());
        destination.setName(source.getName());
        destination.setRrule(source.getRrule());
        destination.setDtstart(source.getDtstart());
        destination.setDurationMinutes(source.getDurationMinutes());
        if (source.getPlace() != null) {
            destination.setPlace(placeConverter.convert(source.getPlace()));
            destination.setCourt(source.getPlace().court());
        }
        destination.setSportType(source.getSportType());
        destination.setGameDefaults(source.getGameDefaults());
        destination.setSkipDates(List.of(source.getSkipDates()));
        destination.setMaxParticipants(source.getMaxParticipants());
        destination.setStatus(source.getStatus());
        return destination;
    }
}
