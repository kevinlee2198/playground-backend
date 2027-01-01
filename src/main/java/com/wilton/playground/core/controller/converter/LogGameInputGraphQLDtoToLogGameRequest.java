package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.core.controller.dto.GameStartInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameAthleteInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameSideInputGraphQLDto;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameAthleteRequest;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;

public class LogGameInputGraphQLDtoToLogGameRequest implements Converter<LogGameInputGraphQLDto, LogGameRequest> {
    @Override
    public LogGameRequest convert(LogGameInputGraphQLDto source) {
        GameStartInputGraphQLDto start = source.start();
        return new LogGameRequest(
                UUID.fromString(source.requestId()),
                source.sport().metadata(),
                new GameStart(start.date(), start.at(), start.timeZone()),
                source.sides().stream()
                        .map(LogGameInputGraphQLDtoToLogGameRequest::side)
                        .toList(),
                source.description(),
                PlaceInputs.toPlace(source),
                source.visibility(),
                source.groupId());
    }

    private static LogGameSideRequest side(LogGameSideInputGraphQLDto side) {
        return new LogGameSideRequest(
                side.name(),
                side.athletes().stream()
                        .map(LogGameInputGraphQLDtoToLogGameRequest::athlete)
                        .toList(),
                side.score() == null ? null : new SideScoreInputGraphQLDtoToSideScoreRequest().convert(side.score()));
    }

    private static LogGameAthleteRequest athlete(LogGameAthleteInputGraphQLDto athlete) {
        return new LogGameAthleteRequest(
                athlete.userId(), athlete.guestId(), athlete.newGuestName(), athlete.memberId());
    }
}
