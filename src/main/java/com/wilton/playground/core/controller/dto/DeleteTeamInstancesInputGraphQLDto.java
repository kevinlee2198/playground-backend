package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.Set;

public record DeleteTeamInstancesInputGraphQLDto(@NotEmpty Set<Long> ids) {}
