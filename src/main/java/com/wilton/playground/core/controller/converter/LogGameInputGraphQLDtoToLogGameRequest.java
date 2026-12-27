package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.core.controller.dto.GamePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameStartInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameSideInputGraphQLDto;
import com.wilton.playground.core.service.dto.GamePlayerRequest;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;

public class LogGameInputGraphQLDtoToLogGameRequest implements Converter<LogGameInputGraphQLDto, LogGameRequest> {
    @Override
    public LogGameRequest convert(LogGameInputGraphQLDto source) {
        GameMetadataRequest metadata = source.sport().metadata();
        GameStartInputGraphQLDto start = source.start();
        return new LogGameRequest(
                UUID.fromString(source.requestId()),
                metadata.sportType(),
                metadata,
                new GameStart(start.date(), start.at(), start.timeZone()),
                source.sides().stream()
                        .map(LogGameInputGraphQLDtoToLogGameRequest::side)
                        .toList(),
                source.description(),
                source.location() == null ? null : new LocationInputGraphQlDtoToLocation().convert(source.location()),
                source.visibility());
    }

    private static LogGameSideRequest side(LogGameSideInputGraphQLDto side) {
        return new LogGameSideRequest(
                side.name(),
                side.players().stream()
                        .map(LogGameInputGraphQLDtoToLogGameRequest::player)
                        .toList(),
                side.score() == null ? null : new SideScoreInputGraphQLDtoToSideScoreRequest().convert(side.score()));
    }

    private static GamePlayerRequest player(GamePlayerInputGraphQLDto player) {
        return new GamePlayerRequest(player.userId(), player.guestId(), player.newGuestName());
    }
}
