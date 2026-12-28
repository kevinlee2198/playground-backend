package com.wilton.playground.notification.service.dto;

import com.wilton.playground.notification.domain.NotificationTemplate;
import java.util.Map;
import java.util.UUID;

/**
 * One notification to write. {@code causeId} names what the person is told about, such as the {@code eventId} of the
 * event being handled. A person gets a template at most once for each cause, so a listener that runs again must pass
 * the same id again.
 */
public record CreateNotificationRequest(
        UUID causeId, NotificationTemplate template, Long recipientId, Map<String, Object> tokenMap) {}
