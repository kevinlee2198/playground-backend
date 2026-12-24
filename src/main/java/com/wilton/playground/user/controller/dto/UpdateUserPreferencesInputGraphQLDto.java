package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.ProfileVisibility;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserPreferencesInputGraphQLDto(
        ArgumentValue<ProfileVisibility> profileVisibility, ArgumentValue<Boolean> showGameHistory) {}
