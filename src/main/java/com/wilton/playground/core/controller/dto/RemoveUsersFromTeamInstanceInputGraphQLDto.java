package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

/** At most 100 users: each is its own authorization check, made under the team instance's row lock. */
public record RemoveUsersFromTeamInstanceInputGraphQLDto(
        Long teamInstanceId, @Size(max = 100) Set<Long> userIds) {}
