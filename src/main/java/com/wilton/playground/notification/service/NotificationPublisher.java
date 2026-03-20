package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;

public interface NotificationPublisher {
    void publish(CreateNotificationRequest request);

    void publish(List<CreateNotificationRequest> requests);
}
