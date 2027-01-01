package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.ReplacedGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.ReplacedGameSeries;
import org.springframework.core.convert.converter.Converter;

public class CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest
        implements Converter<CreateGameSeriesInputGraphQLDto, CreateGameSeriesRequest> {

    @Override
    public CreateGameSeriesRequest convert(CreateGameSeriesInputGraphQLDto source) {
        ReplacedGameSeriesInputGraphQLDto replaces = source.replaces();
        return new CreateGameSeriesRequest(
                source.requestId(),
                source.groupId(),
                source.name(),
                source.everyWeeks(),
                source.days(),
                source.firstDay(),
                source.lastDay(),
                source.startTime(),
                source.durationMinutes(),
                source.places(),
                PlaceInputs.toPlace(source),
                source.gameDefaults().metadata(),
                replaces == null ? null : new ReplacedGameSeries(replaces.seriesId(), replaces.lastDay()));
    }
}
