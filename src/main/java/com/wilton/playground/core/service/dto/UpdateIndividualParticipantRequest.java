package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateIndividualParticipantRequest {
    private Long id;
    private ArgumentValue<ParticipantMetadataInputGraphQLDto> metadata = ArgumentValue.omitted();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<ParticipantMetadataInputGraphQLDto> getMetadata() {
        return metadata;
    }

    public void setMetadata(ArgumentValue<ParticipantMetadataInputGraphQLDto> metadata) {
        this.metadata = metadata;
    }
}
