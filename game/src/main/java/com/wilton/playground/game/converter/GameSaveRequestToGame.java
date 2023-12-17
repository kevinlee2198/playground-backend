package com.wilton.playground.game.converter;

import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class GameSaveRequestToGame implements Converter<GameSaveRequest, Game> {
    @Override
    public Game convert(GameSaveRequest source) {
        Game game = new Game();
        game.setId(source.getId());
        game.setStartDate(source.getStartDate());
        game.setEndDate(source.getEndDate());
        game.setSportType(source.getSportType());
        return game;
    }
}
