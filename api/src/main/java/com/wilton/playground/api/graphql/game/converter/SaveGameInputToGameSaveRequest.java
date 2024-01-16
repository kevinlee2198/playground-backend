package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.apache.commons.collections4.SetUtils;
import org.springframework.core.convert.converter.Converter;

public class SaveGameInputToGameSaveRequest implements Converter<SaveGameInput, GameSaveRequest> {
    @Override
    public GameSaveRequest convert(SaveGameInput source) {
        GameSaveRequest destination = new GameSaveRequest();
        destination.setId(source.id());
        destination.setSportType(source.sportType());
        destination.setStartDate(source.startDate());

        SaveTeamInstanceInputToTeamInstanceSaveRequest converter = new SaveTeamInstanceInputToTeamInstanceSaveRequest();
        SetUtils.emptyIfNull(source.teamInstances())
                .forEach(teamInstanceDtp -> destination.addTeamInstanceSaveRequest(converter.convert(teamInstanceDtp)));
        return destination;
    }
}
