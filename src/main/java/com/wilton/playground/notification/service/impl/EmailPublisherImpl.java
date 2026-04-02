package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.EmailPublisher;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import com.wilton.playground.notification.service.impl.dto.SendEmailApplicationEvent;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class EmailPublisherImpl implements EmailPublisher {
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public EmailPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public void publish(SendEmailRequest request) {
        publish(List.of(request));
    }

    @Override
    public void publish(List<SendEmailRequest> requests) {
        applicationEventPublisher.publishEvent(new SendEmailApplicationEvent(requests));
    }
}
