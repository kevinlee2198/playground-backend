package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdateTeamInstanceRequestGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateTeamInstanceInputGraphQLDtoToUpdateInstanceSaveRequest
        implements Converter<UpdateTeamInstanceRequestGraphQLDto, UpdateTeamInstanceRequest> {
    @Override
    public @Nullable UpdateTeamInstanceRequest convert(UpdateTeamInstanceRequestGraphQLDto source) {
        UpdateTeamInstanceRequest destination = new UpdateTeamInstanceRequest();
        destination.setId(source.id());
        destination.setName(source.name());
        destination.setDescription(source.description());
        destination.setPlayerIds(source.playerIds());
        destination.setAttributes(source.attributes());
        return destination;
    }
}
