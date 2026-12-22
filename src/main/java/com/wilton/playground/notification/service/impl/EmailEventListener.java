package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.EmailService;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import com.wilton.playground.notification.service.impl.dto.SendEmailApplicationEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class EmailEventListener {
    private static final Logger log = LoggerFactory.getLogger(EmailEventListener.class);

    private final EmailService emailService;

    @Autowired
    EmailEventListener(EmailService emailService) {
        this.emailService = emailService;
    }

    @ApplicationModuleListener
    public void onSendEmail(SendEmailApplicationEvent event) {
        for (SendEmailRequest request : event.requests()) {
            try {
                emailService.send(request);
            } catch (Exception e) {
                log.error(
                        "Failed to send email with template {}: {}, root cause {}",
                        request.getTemplate().getTemplateName(),
                        e.getClass().getName(),
                        NestedExceptionUtils.getMostSpecificCause(e).getClass().getName());
            }
        }
    }
}
