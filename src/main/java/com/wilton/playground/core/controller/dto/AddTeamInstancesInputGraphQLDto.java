package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** At most 20 team instances, so the accounts across the batch are bounded too (at most 100 per team). */
public record AddTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, @Size(max = 20) List<@Valid AddTeamInstanceDataGraphQLDto> teamInstances) {}
