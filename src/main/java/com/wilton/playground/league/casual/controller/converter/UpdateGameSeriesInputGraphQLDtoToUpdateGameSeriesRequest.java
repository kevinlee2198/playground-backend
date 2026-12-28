package com.wilton.playground.league.casual.controller.converter;

import static com.wilton.playground.common.util.ArgumentValueUtil.convertIfPresent;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest
        implements Converter<UpdateGameSeriesInputGraphQLDto, UpdateGameSeriesRequest> {

    @Override
    public UpdateGameSeriesRequest convert(UpdateGameSeriesInputGraphQLDto source) {
        return new UpdateGameSeriesRequest(
                source.seriesId(),
                source.expectedVersion(),
                source.name(),
                convertIfPresent(source.recurrence(), WeeklyRecurrenceInputs::toWeeklyRecurrence),
                source.dtstart(),
                source.durationMinutes(),
                convertIfPresent(source.place(), PlaceInputs::toPlace),
                convertIfPresent(source.court(), PlaceInputs::toCourt),
                source.gameDefaults() == null ? null : source.gameDefaults().metadata(),
                source.maxParticipants());
    }
}
