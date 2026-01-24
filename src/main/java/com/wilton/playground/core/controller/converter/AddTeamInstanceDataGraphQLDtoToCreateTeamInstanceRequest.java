package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.AddTeamInstanceDataGraphQLDto;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class AddTeamInstanceDataGraphQLDtoToCreateTeamInstanceRequest
        implements Converter<AddTeamInstanceDataGraphQLDto, CreateTeamInstanceRequest> {
    @Override
    public @Nullable CreateTeamInstanceRequest convert(AddTeamInstanceDataGraphQLDto source) {
        CreateTeamInstanceRequest destination = new CreateTeamInstanceRequest();
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
