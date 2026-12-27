package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record GameStartInputGraphQLDto(
        @NotNull LocalDate date,
        LocalDateTime at,
        @NotBlank @Size(max = 64) String timeZone) {}
