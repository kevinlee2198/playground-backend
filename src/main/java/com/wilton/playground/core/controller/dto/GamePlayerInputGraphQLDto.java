package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;

public record GamePlayerInputGraphQLDto(
        Long userId, Long guestId, @Size(max = 50) String newGuestName) {}
