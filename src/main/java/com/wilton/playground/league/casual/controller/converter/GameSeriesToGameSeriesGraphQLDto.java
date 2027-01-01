package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.util.List;
import org.springframework.core.convert.converter.Converter;

public class GameSeriesToGameSeriesGraphQLDto implements Converter<GameSeries, GameSeriesGraphQLDto> {

    @Override
    public GameSeriesGraphQLDto convert(GameSeries source) {
        GameSeriesGraphQLDto destination = new GameSeriesGraphQLDto();
        destination.setId(source.getId());
        destination.setGroupId(source.getGroupId());
        destination.setName(source.getName());
        destination.setEveryWeeks(source.getEveryWeeks());
        destination.setDays(List.of(source.getDays()));
        destination.setFirstDay(source.getFirstDay());
        destination.setLastDay(source.getLastDay());
        destination.setStartTime(source.getStartTime());
        destination.setDurationMinutes(source.getDurationMinutes());
        destination.setPlaces(source.getPlaces());
        destination.setPlace(source.getPlace());
        destination.setPlaceTimeZone(source.getTimeZone());
        destination.setSportType(source.getSportType());
        destination.setGameDefaults(source.getGameDefaults());
        destination.setSkipDates(List.of(source.getSkipDates()));
        return destination;
    }
}
