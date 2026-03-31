package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.SendEmailRequest;

public interface EmailService {
    void send(SendEmailRequest request);
}
