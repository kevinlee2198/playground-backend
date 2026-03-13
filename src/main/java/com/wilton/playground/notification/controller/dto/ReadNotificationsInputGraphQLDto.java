package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

public record ReadNotificationsInputGraphQLDto(
        @Size(max = 50) Set<Long> ids) {}
