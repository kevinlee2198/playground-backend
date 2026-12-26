package com.wilton.playground.notification.service.dto.event;

/**
 * The person's notifications changed.
 *
 * @param notificationId the one that arrived, or null when none did
 */
public record NotificationEvent(Long userId, Long notificationId) {}
