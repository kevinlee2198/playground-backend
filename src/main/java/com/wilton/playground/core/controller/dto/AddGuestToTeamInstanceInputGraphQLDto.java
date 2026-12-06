package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;

public record AddGuestToTeamInstanceInputGraphQLDto(
        Long teamInstanceId, @Size(max = 100) String displayName) {}
