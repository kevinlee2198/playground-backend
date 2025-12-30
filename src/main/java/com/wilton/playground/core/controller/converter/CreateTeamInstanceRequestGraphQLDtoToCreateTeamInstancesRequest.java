package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.CreateTeamInstanceRequestGraphQLDto;
import com.wilton.playground.core.service.dto.CreateTeamInstancesRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateTeamInstanceRequestGraphQLDtoToCreateTeamInstancesRequest
        implements Converter<CreateTeamInstanceRequestGraphQLDto, CreateTeamInstancesRequest> {
    @Override
    public @Nullable CreateTeamInstancesRequest convert(CreateTeamInstanceRequestGraphQLDto source) {
        CreateTeamInstancesRequest destination = new CreateTeamInstancesRequest();
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
