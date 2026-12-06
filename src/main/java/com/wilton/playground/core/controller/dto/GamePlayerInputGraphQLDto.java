package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;

public record GamePlayerInputGraphQLDto(
        Long userId, @Size(max = 50) String newGuestName) {}
