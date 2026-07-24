package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.UpdateGroupInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateGroupInputGraphQLDtoToUpdateGroupRequest
        implements Converter<UpdateGroupInputGraphQLDto, UpdateGroupRequest> {

    @Override
    public @Nullable UpdateGroupRequest convert(UpdateGroupInputGraphQLDto source) {
        return new UpdateGroupRequest(
                source.groupId(),
                source.name(),
                source.description(),
                source.timezone(),
                source.logoResourceId(),
                source.expectedVersion());
    }
}
