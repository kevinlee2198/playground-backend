package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateOrganizationInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateOrganizationInputGraphQLDtoToUpdateOrganizationRequest
        implements Converter<UpdateOrganizationInputGraphQLDto, UpdateOrganizationRequest> {

    @Override
    public @Nullable UpdateOrganizationRequest convert(UpdateOrganizationInputGraphQLDto source) {
        return new UpdateOrganizationRequest(
                source.organizationId(),
                source.name(),
                source.description(),
                source.logoResourceId(),
                source.expectedVersion());
    }
}
