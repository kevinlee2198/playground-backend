package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.domain.game.Game;
import org.springframework.core.convert.converter.Converter;

public class GameToGameGraphQLDto implements Converter<Game, GameGraphQLDto> {
    @Override
    public GameGraphQLDto convert(Game source) {
        GameGraphQLDto destination = new GameGraphQLDto();
        destination.setId(source.getId());
        destination.setStartDate(source.getStartDate());
        destination.setEndDate(source.getEndDate());
        destination.setSportType(source.getSportType());
        destination.setGameState(source.getGameState());
        return destination;
    }
}
