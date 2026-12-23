package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SendGameInvitationsInputGraphQLDto(
        Long gameId, @NotEmpty @Size(max = 100) List<Long> userIds) {}
