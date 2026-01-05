package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.CreateTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateTeamInstanceInputGraphQLDtoToCreateTeamInstancesRequest
        implements Converter<CreateTeamInstanceInputGraphQLDto, CreateTeamInstanceRequest> {
    @Override
    public @Nullable CreateTeamInstanceRequest convert(CreateTeamInstanceInputGraphQLDto source) {
        CreateTeamInstanceRequest destination = new CreateTeamInstanceRequest();
        destination.setGameId(source.gameId());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
