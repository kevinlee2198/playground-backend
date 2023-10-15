package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.game.domain.Game;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class GameToGameDtoResponseFull implements Converter<Game, GameDto.Response.Full> {
    @Override
    public GameDto.Response.Full convert(Game source) {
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
                        .collect(Collectors.toSet())
        );
    }
}
