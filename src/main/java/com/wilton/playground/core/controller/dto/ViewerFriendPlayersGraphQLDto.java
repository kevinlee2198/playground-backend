package com.wilton.playground.core.controller.dto;

import java.util.List;

public record ViewerFriendPlayersGraphQLDto(List<PlayerGraphQLDto> nodes, int totalCount) {}
