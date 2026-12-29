package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateOrganizationInputGraphQLDtoToCreateOrganizationRequest
        implements Converter<CreateOrganizationInputGraphQLDto, CreateOrganizationRequest> {

    @Override
    public CreateOrganizationRequest convert(CreateOrganizationInputGraphQLDto source) {
        return new CreateOrganizationRequest(source.requestId(), source.name(), source.description());
    }
}
