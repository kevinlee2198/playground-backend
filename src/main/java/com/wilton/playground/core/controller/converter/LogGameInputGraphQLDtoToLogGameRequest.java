package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GamePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameStartInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameSideInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameSportInputGraphQLDto;
import com.wilton.playground.core.service.dto.GamePlayerRequest;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogGameSideRequest;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;

public class LogGameInputGraphQLDtoToLogGameRequest implements Converter<LogGameInputGraphQLDto, LogGameRequest> {
    @Override
    public LogGameRequest convert(LogGameInputGraphQLDto source) {
        LogGameSportInputGraphQLDto sport = source.sport();
        SportType sportType;
        GameMetadataRequest metadata;
        if (sport.baseball() != null) {
            sportType = SportType.BASEBALL;
            metadata = new BaseballGameMetadataRequest(sport.baseball().innings());
        } else if (sport.basketball() != null) {
            sportType = SportType.BASKETBALL;
            metadata = new BasketballGameMetadataRequest(
                    sport.basketball().format(), sport.basketball().periods());
        } else if (sport.football() != null) {
            sportType = SportType.FOOTBALL;
            metadata = new FootballGameMetadataRequest(
                    sport.football().format(), sport.football().periods());
        } else if (sport.tennis() != null) {
            sportType = SportType.TENNIS;
            metadata = new TennisGameMetadataRequest(
                    sport.tennis().format(),
                    sport.tennis().bestOf(),
                    sport.tennis().tiebreakFinalSet());
        } else if (sport.pickleball() != null) {
            sportType = SportType.PICKLEBALL;
            metadata = new PickleballGameMetadataRequest(
                    sport.pickleball().format(),
                    sport.pickleball().bestOf(),
                    sport.pickleball().pointsPerGame(),
                    sport.pickleball().winByTwo(),
                    sport.pickleball().scoringType());
        } else {
            sportType = SportType.VOLLEYBALL;
            metadata = new VolleyballGameMetadataRequest(
                    sport.volleyball().format(),
                    sport.volleyball().bestOf(),
                    sport.volleyball().pointsPerSet(),
                    sport.volleyball().pointsPerFinalSet(),
                    sport.volleyball().winByTwo());
        }

        GameStartInputGraphQLDto start = source.start();
        return new LogGameRequest(
                UUID.fromString(source.requestId()),
                sportType,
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
