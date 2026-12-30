package com.wilton.playground.report.listener;

import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.report.service.dto.event.ReportDecidedEvent;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class ReportDecidedListener {

    private final NotificationPublisher notificationPublisher;

    @Autowired
    ReportDecidedListener(NotificationPublisher notificationPublisher) {
        this.notificationPublisher = notificationPublisher;
    }

    @ApplicationModuleListener
    public void on(ReportDecidedEvent event) {
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                event.eventId(),
                NotificationTemplate.REPORT_DECIDED,
                event.reporterIds(),
                Map.of("actionTaken", event.tookAction())));
    }
}
