package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserInputGraphQLDto(
        ArgumentValue<@Size(max = 6000) String> biography,
        ArgumentValue<@Size(max = 50) @Pattern(regexp = "(?sU).*\\S.*") String> displayName) {}
