package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.CreateGroupInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateGroupInputGraphQLDtoToCreateGroupRequest
        implements Converter<CreateGroupInputGraphQLDto, CreateGroupRequest> {

    @Override
    public CreateGroupRequest convert(CreateGroupInputGraphQLDto source) {
        return new CreateGroupRequest(
                source.requestId(),
                source.name(),
                source.sportType(),
                source.sportSubtype(),
                source.description(),
                source.visibility(),
                source.timezone());
    }
}
