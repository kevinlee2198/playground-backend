package com.wilton.playground.notification.controller.dto;

import java.util.List;

public class ReadNotificationsResponseGraphQLDto {
    private List<NotificationGraphQLDto> notifications;

    public List<NotificationGraphQLDto> getNotifications() {
        return notifications;
    }

    public void setNotifications(List<NotificationGraphQLDto> notifications) {
        this.notifications = notifications;
    }
}
