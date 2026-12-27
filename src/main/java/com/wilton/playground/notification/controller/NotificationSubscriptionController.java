package com.wilton.playground.notification.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
class NotificationSubscriptionController {
    private final NotificationEventPublisher eventPublisher;
    private final NotificationService notificationService;
    private final ConversionService conversionService;

    @Autowired
    NotificationSubscriptionController(
            NotificationEventPublisher eventPublisher,
            NotificationService notificationService,
            ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
        this.notificationService = notificationService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<NotificationEvent> notificationEvents(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher.subscribe(principal.id());
    }

    @SchemaMapping(typeName = "NotificationEvent", field = "unreadCount")
    public int unreadCount(@ContextValue PlaygroundPrincipal principal) {
        return notificationService.countUnread(principal);
    }

    @SchemaMapping(typeName = "NotificationEvent", field = "notification")
    public NotificationGraphQLDto notification(NotificationEvent event, @ContextValue PlaygroundPrincipal principal) {
        if (event.notificationId() == null) {
            return null;
        }
        return notificationService
                .getNotification(event.notificationId(), principal)
                .map(notification -> conversionService.convert(notification, NotificationGraphQLDto.class))
                .orElse(null);
    }
}
