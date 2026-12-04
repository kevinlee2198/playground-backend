package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record AddTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, @Size(max = 20) List<@Valid AddTeamInstanceDataGraphQLDto> teamInstances) {}
