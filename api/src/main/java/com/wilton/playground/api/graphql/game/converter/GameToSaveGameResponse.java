package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.domain.game.Game;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class GameToSaveGameResponse implements Converter<Game, SaveGameResponse> {
    @Override
    public SaveGameResponse convert(Game source) {
        TeamInstanceToSaveTeamInstanceResponse teamConverter = new TeamInstanceToSaveTeamInstanceResponse();
        SaveGameResponse destination = new SaveGameResponse();
        destination.setId(source.getId());
        destination.setStartDate(source.getStartDate());
        destination.setSportType(source.getSportType());
        destination.setGameState(source.getGameState());
        destination.setTeamInstances(source.getTeamInstances()
                .stream()
                .map(teamConverter::convert)
                .collect(Collectors.toList()));
        return destination;
    }
}
