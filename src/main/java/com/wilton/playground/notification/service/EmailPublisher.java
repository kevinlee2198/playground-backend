package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.SendEmailRequest;
import java.util.List;

public interface EmailPublisher {
    void publish(SendEmailRequest request);

    void publish(List<SendEmailRequest> requests);
}
