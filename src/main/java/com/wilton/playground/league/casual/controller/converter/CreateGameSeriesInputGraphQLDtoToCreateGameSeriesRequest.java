package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.shared.controller.converter.GameDefaultsInputGraphQLDtoToGameDefaults;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest
        implements Converter<CreateGameSeriesInputGraphQLDto, CreateGameSeriesRequest> {

    @Override
    public @Nullable CreateGameSeriesRequest convert(CreateGameSeriesInputGraphQLDto source) {
        return new CreateGameSeriesRequest(
                source.groupId(),
                source.name(),
                WeeklyRecurrenceInputs.toWeeklyRecurrence(source.recurrence()),
                source.dtstart(),
                source.durationMinutes(),
                source.locationName(),
                GameSeriesCoordinates.toPoint(source.locationCoordinates()),
                source.sportType(),
                GameDefaultsInputGraphQLDtoToGameDefaults.toGameDefaults(source.gameDefaults()),
                source.maxParticipants());
    }
}
