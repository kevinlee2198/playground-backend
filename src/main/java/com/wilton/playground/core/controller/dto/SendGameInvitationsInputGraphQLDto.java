package com.wilton.playground.core.controller.dto;

import java.util.List;

public record SendGameInvitationsInputGraphQLDto(Long gameId, List<String> userIds) {}
