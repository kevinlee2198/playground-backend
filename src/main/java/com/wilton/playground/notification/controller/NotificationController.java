package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsResponseGraphQLDto;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.RenderedNotification;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {
    private final NotificationService notificationService;
    private final ConversionService conversionService;

    @Autowired
    public NotificationController(NotificationService notificationService, ConversionService conversionService) {
        this.notificationService = notificationService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<NotificationGraphQLDto> notifications(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Sort sort = Sort.by("createdDate").descending();
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<RenderedNotification> renderedNotifications =
                notificationService.getNotifications(new Scrollable(position, limit, sort), principal);
        return renderedNotifications.map(
                notification -> conversionService.convert(notification, NotificationGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public ReadNotificationsResponseGraphQLDto readNotifications(
            @Argument ReadNotificationsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<RenderedNotification> notifications = notificationService.readNotifications(input.ids(), principal);
        ReadNotificationsResponseGraphQLDto response = new ReadNotificationsResponseGraphQLDto();
        response.setNotifications(notifications.stream()
                .map(notification -> conversionService.convert(notification, NotificationGraphQLDto.class))
                .toList());
        return response;
    }
}
