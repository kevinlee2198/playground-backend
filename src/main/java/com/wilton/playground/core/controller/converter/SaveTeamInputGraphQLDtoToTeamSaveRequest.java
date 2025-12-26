package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SaveTeamRequestGraphQLDto;
import com.wilton.playground.core.service.dto.TeamSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveTeamInputGraphQLDtoToTeamSaveRequest implements Converter<SaveTeamRequestGraphQLDto, TeamSaveRequest> {
    @Override
    public @Nullable TeamSaveRequest convert(SaveTeamRequestGraphQLDto source) {
        TeamSaveRequest destination = new TeamSaveRequest();
        destination.setId(source.id());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
