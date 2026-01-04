package com.wilton.playground.notification.service.dto;

import com.wilton.playground.common.notification.NotificationTemplate;
import java.util.Map;

public class CreateNotificationRequest {
    private NotificationTemplate template;
    private String recipientId;
    private Map<String, Object> tokenMap;

    public NotificationTemplate getTemplate() {
        return template;
    }

    public void setTemplate(NotificationTemplate template) {
        this.template = template;
    }

    public String getRecipientId() {
        return recipientId;
    }

    public void setRecipientId(String recipientId) {
        this.recipientId = recipientId;
    }

    public Map<String, Object> getTokenMap() {
        return tokenMap;
    }

    public void setTokenMap(Map<String, Object> tokenMap) {
        this.tokenMap = tokenMap;
    }
}
