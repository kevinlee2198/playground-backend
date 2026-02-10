package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdateIndividualParticipantInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateIndividualParticipantInputGraphQLDtoToUpdateIndividualParticipantRequest
        implements Converter<UpdateIndividualParticipantInputGraphQLDto, UpdateIndividualParticipantRequest> {
    @Override
    public @Nullable UpdateIndividualParticipantRequest convert(UpdateIndividualParticipantInputGraphQLDto source) {
        UpdateIndividualParticipantRequest destination = new UpdateIndividualParticipantRequest();
        destination.setId(source.id());
        destination.setMetadata(source.metadata());
        return destination;
    }
}
