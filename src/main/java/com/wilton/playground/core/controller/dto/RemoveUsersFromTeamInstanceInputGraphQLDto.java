package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

public record RemoveUsersFromTeamInstanceInputGraphQLDto(
        Long teamInstanceId, @Size(max = 100) Set<Long> userIds) {}
