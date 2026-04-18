package com.wilton.playground.core.controller.dto;

import java.util.Set;

public record RemoveUsersFromTeamInstanceInputGraphQLDto(Long teamInstanceId, Set<Long> userIds) {}
