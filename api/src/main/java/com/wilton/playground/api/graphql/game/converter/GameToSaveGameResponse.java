package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.domain.game.Game;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class GameToSaveGameResponse implements Converter<Game, SaveGameResponse> {
    @Override
    public SaveGameResponse convert(Game source) {
        TeamInstanceToSaveTeamInstanceResponse teamConverter = new TeamInstanceToSaveTeamInstanceResponse();
        return new SaveGameResponse(
                source.getId(),
                source.getStartDate(),
                source.getSportType(),
                source.getGameState(),
                source.getTeamInstances()
                        .stream()
                        .map(teamConverter::convert)
                        .collect(Collectors.toList())
        );
    }
}
