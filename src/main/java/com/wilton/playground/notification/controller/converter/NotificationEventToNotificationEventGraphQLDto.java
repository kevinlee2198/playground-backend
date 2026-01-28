package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.NotificationEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.springframework.core.convert.converter.Converter;

public class NotificationEventToNotificationEventGraphQLDto
        implements Converter<NotificationEvent, NotificationEventGraphQLDto> {
    @Override
    public NotificationEventGraphQLDto convert(NotificationEvent source) {
        NotificationEventGraphQLDto destination = new NotificationEventGraphQLDto();
        destination.setNotificationId(source.getNotificationId());
        return destination;
    }
}
