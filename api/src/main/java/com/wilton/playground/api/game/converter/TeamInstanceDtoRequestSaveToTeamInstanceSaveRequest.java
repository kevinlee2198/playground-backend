package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest implements Converter<TeamInstanceDto.Request.Save, TeamInstanceSaveRequest> {
    @Override
    public TeamInstanceSaveRequest convert(TeamInstanceDto.Request.Save source) {
        final TeamInstanceSaveRequest saveRequest = new TeamInstanceSaveRequest();
        saveRequest.setId(source.id());
        saveRequest.setName(source.name());
        saveRequest.setDescription(source.description());
        saveRequest.setTeamId(source.teamId());
        saveRequest.setPlayerIds(source.playerIds());
        saveRequest.setAttributes(source.attributes());
        return saveRequest;
    }
}
