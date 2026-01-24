package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record AddTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, List<AddTeamInstanceDataGraphQLDto> teamInstances) {}
