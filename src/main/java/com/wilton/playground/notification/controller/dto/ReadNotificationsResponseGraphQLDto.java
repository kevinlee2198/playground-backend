package com.wilton.playground.notification.controller.dto;

import java.util.List;

public record ReadNotificationsResponseGraphQLDto(List<NotificationGraphQLDto> notifications) {}
