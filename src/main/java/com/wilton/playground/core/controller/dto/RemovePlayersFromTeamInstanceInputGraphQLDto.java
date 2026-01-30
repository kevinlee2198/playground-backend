package com.wilton.playground.core.controller.dto;

import java.util.Set;

public record RemovePlayersFromTeamInstanceInputGraphQLDto(Long teamInstanceId, Set<Long> playerIds) {}
