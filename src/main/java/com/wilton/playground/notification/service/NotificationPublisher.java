package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;

/**
 * Writes notifications in the transaction of the caller, which must have one: they are there if and only if the
 * caller's own change is. Call it from a listener or a job, never while a person waits: publish an event there.
 */
public interface NotificationPublisher {
    void publish(CreateNotificationRequest request);

    void publish(List<CreateNotificationRequest> requests);
}
