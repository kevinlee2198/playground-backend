package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateOrganizationInputGraphQLDtoToCreateOrganizationRequest
        implements Converter<CreateOrganizationInputGraphQLDto, CreateOrganizationRequest> {

    @Override
    public @Nullable CreateOrganizationRequest convert(CreateOrganizationInputGraphQLDto source) {
        return new CreateOrganizationRequest(source.name(), source.description(), source.logoResourceId());
    }
}
