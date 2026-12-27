package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.WeeklyRecurrenceInputGraphQLDto;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest
        implements Converter<UpdateGameSeriesInputGraphQLDto, UpdateGameSeriesRequest> {

    @Override
    public UpdateGameSeriesRequest convert(UpdateGameSeriesInputGraphQLDto source) {
        return new UpdateGameSeriesRequest(
                source.seriesId(),
                source.expectedVersion(),
                source.name(),
                recurrence(source.recurrence()),
                source.dtstart(),
                source.durationMinutes(),
                source.locationName(),
                GameSeriesCoordinates.toPoint(source.locationCoordinates()),
                source.gameDefaults() == null ? null : source.gameDefaults().metadata(),
                source.maxParticipants());
    }

    private static ArgumentValue<WeeklyRecurrence> recurrence(ArgumentValue<WeeklyRecurrenceInputGraphQLDto> source) {
        if (source.isOmitted()) {
            return ArgumentValue.omitted();
        }
        return ArgumentValue.ofNullable(
                source.isPresent() ? WeeklyRecurrenceInputs.toWeeklyRecurrence(source.value()) : null);
    }
}
