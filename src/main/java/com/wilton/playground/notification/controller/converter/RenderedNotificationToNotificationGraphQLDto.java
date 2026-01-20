package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.service.dto.RenderedNotification;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class RenderedNotificationToNotificationGraphQLDto
        implements Converter<RenderedNotification, NotificationGraphQLDto> {
    @Override
    public @Nullable NotificationGraphQLDto convert(RenderedNotification source) {
        NotificationGraphQLDto destination = new NotificationGraphQLDto();
        destination.setId(source.getId());
        destination.setBody(source.getBody());
        destination.setRead(source.isRead());
        destination.setCreatedDate(source.getCreatedDate());
        return destination;
    }
}
