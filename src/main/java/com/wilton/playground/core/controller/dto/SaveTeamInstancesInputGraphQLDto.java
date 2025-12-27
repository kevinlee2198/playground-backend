package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, @NotEmpty List<SaveTeamInstanceRequestGraphQLDto> teamInstances) {}
