package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.AddTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import org.springframework.core.convert.converter.Converter;

public class AddTeamInstanceInputGraphQLDtoToCreateTeamInstanceRequest
        implements Converter<AddTeamInstanceInputGraphQLDto, CreateTeamInstanceRequest> {
    @Override
    public CreateTeamInstanceRequest convert(AddTeamInstanceInputGraphQLDto source) {
        CreateTeamInstanceRequest destination = new CreateTeamInstanceRequest();
        destination.setRequestId(source.requestId());
        destination.setGameId(source.gameId());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setUserIds(source.userIds());
        return destination;
    }
}
