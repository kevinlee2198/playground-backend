package com.wilton.playground.core.controller.dto;

import java.util.Set;

public record AddUsersToTeamInstanceInputGraphQLDto(Long teamInstanceId, Set<Long> userIds) {}
