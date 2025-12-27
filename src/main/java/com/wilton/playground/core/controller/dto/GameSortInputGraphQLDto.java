package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Sort;

public record GameSortInputGraphQLDto(@NotNull GameSortFieldInputGraphQLDto field, Sort.Direction direction) {}
