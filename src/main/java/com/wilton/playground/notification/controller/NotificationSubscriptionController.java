package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.NotificationEventGraphQLDto;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.RenderedNotification;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class NotificationSubscriptionController {
    private final NotificationEventPublisher eventPublisher;
    private final NotificationService notificationService;
    private final ConversionService conversionService;

    @Autowired
    public NotificationSubscriptionController(
            NotificationEventPublisher eventPublisher,
            NotificationService notificationService,
            ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
        this.notificationService = notificationService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<NotificationEventGraphQLDto> notificationEvents(
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(principal.id())
                .ofType(NotificationEvent.class)
                .map(event -> conversionService.convert(event, NotificationEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "NotificationEvent")
    public Map<NotificationEventGraphQLDto, NotificationGraphQLDto> notification(
            List<NotificationEventGraphQLDto> notificationEvents, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> notificationIds = notificationEvents.stream()
                .map(NotificationEventGraphQLDto::getNotificationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<NotificationEventGraphQLDto, NotificationGraphQLDto> response = new HashMap<>();
        Map<Long, NotificationEventGraphQLDto> notificationEventByNotificationId = notificationEvents.stream()
                .filter(event -> event.getNotificationId() != null)
                .collect(Collectors.toMap(NotificationEventGraphQLDto::getNotificationId, Function.identity()));

        boolean hasNext;
        do {
            Window<RenderedNotification> window = notificationService.getNotifications(
                    notificationIds, new Scrollable(position, limit, sort), principal);

            for (RenderedNotification renderedNotification : window) {
                NotificationGraphQLDto notificationGraphQLDto =
                        conversionService.convert(renderedNotification, NotificationGraphQLDto.class);
                NotificationEventGraphQLDto eventGraphQLDto =
                        notificationEventByNotificationId.get(renderedNotification.getId());
                response.put(eventGraphQLDto, notificationGraphQLDto);
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }
}
