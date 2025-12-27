package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SaveTeamInstanceRequestGraphQLDto;
import com.wilton.playground.core.service.dto.TeamInstanceSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveTeamInputGraphQLDtoToTeamSaveRequest
        implements Converter<SaveTeamInstanceRequestGraphQLDto, TeamInstanceSaveRequest> {
    @Override
    public @Nullable TeamInstanceSaveRequest convert(SaveTeamInstanceRequestGraphQLDto source) {
        TeamInstanceSaveRequest destination = new TeamInstanceSaveRequest();
        destination.setId(source.id());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
