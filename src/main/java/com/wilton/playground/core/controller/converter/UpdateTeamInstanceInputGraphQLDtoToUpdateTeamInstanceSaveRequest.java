package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdateTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateTeamInstanceInputGraphQLDtoToUpdateTeamInstanceSaveRequest
        implements Converter<UpdateTeamInstanceInputGraphQLDto, UpdateTeamInstanceRequest> {
    @Override
    public UpdateTeamInstanceRequest convert(UpdateTeamInstanceInputGraphQLDto source) {
        UpdateTeamInstanceRequest destination = new UpdateTeamInstanceRequest();
        destination.setId(source.id());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setUserIds(source.userIds());
        destination.setMetadata(source.metadata());
        return destination;
    }
}
