package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;
import org.springframework.graphql.data.ArgumentValue;

/** At most 100 users in a roster replacement, the cap on every list of accounts a roster add takes. */
public record UpdateTeamInstanceInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<String> name,
        ArgumentValue<String> description,
        @Size(max = 100) ArgumentValue<Set<Long>> userIds,
        ArgumentValue<ParticipantMetadataInputGraphQLDto> metadata) {}
