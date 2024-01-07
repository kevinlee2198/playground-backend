package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import com.wilton.playground.game.statistic.service.dto.TeamScore;

import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

public class GameToGameDtoResponseFull {
    public GameDto.Response.Full convert(Game source, GameScore gameScore) {
        TeamInstanceToTeamInstanceDtoResponseFull converter = new TeamInstanceToTeamInstanceDtoResponseFull();
        return new GameDto.Response.Full(
                source.getId(),
                source.getStartDate(),
                source.getEndDate(),
                source.getSportType(),
                source.getGameState(),
                source.getTeamInstances()
                        .stream()
                        .map(converter::convert)
                        .collect(Collectors.toSet()),
                convert(gameScore)
        );
    }

    private Set<GameDto.Response.TeamScore> convert(GameScore gameScore) {
        return gameScore == null ?
                Collections.emptySet() :
                gameScore.teamScores()
                        .stream()
                        .map(this::convert)
                        .collect(Collectors.toSet());
    }

    private GameDto.Response.TeamScore convert(TeamScore teamScore) {
        return new GameDto.Response.TeamScore(teamScore.teamInstanceId(), teamScore.score().score());
    }
}
