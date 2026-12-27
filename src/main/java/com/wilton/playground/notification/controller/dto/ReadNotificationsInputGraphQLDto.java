package com.wilton.playground.notification.controller.dto;

import java.time.Instant;

public record ReadNotificationsInputGraphQLDto(Instant upTo) {}
