package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record UpdateTeamInstancesInputGraphQLDto(@NotEmpty List<UpdateTeamInstanceInputGraphQLDto> teamInstances) {}
