package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.game.domain.Game;
import org.springframework.core.convert.converter.Converter;

public class GameToGameDtoResponseSummary implements Converter<Game, GameDto.Response.Summary> {
    @Override
    public GameDto.Response.Summary convert(Game source) {
        return new GameDto.Response.Summary(
                source.getId(),
                source.getStartDate(),
                source.getEndDate(),
                source.getSportType(),
                source.getGameState()
        );
    }
}
