package com.wilton.playground.core.controller.dto.sport.baseball;

import org.springframework.graphql.data.ArgumentValue;

public record BaseballGameMetadataInputGraphQLDto(ArgumentValue<Integer> innings) {}
