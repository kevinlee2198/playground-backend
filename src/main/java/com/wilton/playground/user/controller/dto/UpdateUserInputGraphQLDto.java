package com.wilton.playground.user.controller.dto;

import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserInputGraphQLDto(ArgumentValue<String> biography, ArgumentValue<String> displayName) {}
