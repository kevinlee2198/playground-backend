package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.soccer.SoccerGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import org.springframework.stereotype.Component;

/** Answers the {@code GameMetadata} union for other modules, which may not name its members. */
@Component
public class GameMetadataResponseFactory {

    public Object create(GameMetadataRequest metadata) {
        return switch (metadata) {
            case BasketballGameMetadataRequest m -> new BasketballGameMetadataGraphQLDto(m.format(), m.periods());
            case FootballGameMetadataRequest m -> new FootballGameMetadataGraphQLDto(m.format(), m.periods());
            case BaseballGameMetadataRequest m -> new BaseballGameMetadataGraphQLDto(m.innings());
            case TennisGameMetadataRequest m ->
                new TennisGameMetadataGraphQLDto(m.format(), m.bestOf(), m.tiebreakFinalSet());
            case VolleyballGameMetadataRequest m ->
                new VolleyballGameMetadataGraphQLDto(
                        m.format(), m.bestOf(), m.pointsPerSet(), m.pointsPerFinalSet(), m.winByTwo());
            case PickleballGameMetadataRequest m ->
                new PickleballGameMetadataGraphQLDto(
                        m.format(), m.bestOf(), m.pointsPerGame(), m.winByTwo(), m.scoringType());
            case SoccerGameMetadataRequest m ->
                new SoccerGameMetadataGraphQLDto(m.format(), m.periods(), m.minutesPerPeriod());
        };
    }
}
