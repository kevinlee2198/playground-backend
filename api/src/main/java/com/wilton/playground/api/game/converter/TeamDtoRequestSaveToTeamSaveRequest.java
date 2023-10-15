package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.apache.commons.collections4.SetUtils;
import org.springframework.core.convert.converter.Converter;

public class TeamDtoRequestSaveToTeamSaveRequest implements Converter<TeamDto.Request.Save, TeamSaveRequest> {
    @Override
    public TeamSaveRequest convert(TeamDto.Request.Save source) {
        final TeamSaveRequest destination = new TeamSaveRequest();
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(SetUtils.emptyIfNull(source.playerIds()));
        return destination;
    }
}
