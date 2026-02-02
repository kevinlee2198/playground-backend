package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateIndividualParticipantInputGraphQLDto(
        @NotNull Long id, ArgumentValue<ParticipantMetadataInputGraphQLDto> metadata) {}
