package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.game.statistic.service.dto.TeamScore;
import org.springframework.core.convert.converter.Converter;

public class TeamScoreToGameDtoResponseTeamScore implements Converter<TeamScore, GameDto.Response.TeamScore> {
    @Override
    public GameDto.Response.TeamScore convert(TeamScore source) {
        return new GameDto.Response.TeamScore(source.teamInstanceId(), source.score().score());
    }
}
