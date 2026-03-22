package com.wilton.playground.core.controller.dto;

import java.util.List;

public record ViewerFollowingPlayersGraphQLDto(List<PlayerGraphQLDto> nodes, int totalCount) {}
