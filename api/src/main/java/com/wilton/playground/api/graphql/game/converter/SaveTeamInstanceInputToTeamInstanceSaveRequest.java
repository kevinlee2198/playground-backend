package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveTeamInstanceInput;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class SaveTeamInstanceInputToTeamInstanceSaveRequest implements Converter<SaveTeamInstanceInput, TeamInstanceSaveRequest> {
    @Override
    public TeamInstanceSaveRequest convert(SaveTeamInstanceInput source) {
        TeamInstanceSaveRequest saveRequest = new TeamInstanceSaveRequest();
        saveRequest.setId(source.id());
        saveRequest.setName(source.name());
        saveRequest.setDescription(source.description());
        saveRequest.setPlayerIds(source.playerIds());
        saveRequest.setAttributes(source.attributes());
        return saveRequest;
    }
}
