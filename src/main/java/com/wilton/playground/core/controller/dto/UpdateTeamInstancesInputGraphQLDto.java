package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record UpdateTeamInstancesInputGraphQLDto(
        @NotEmpty @Size(max = 20) List<@Valid UpdateTeamInstanceInputGraphQLDto> teamInstances) {}
