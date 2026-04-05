package com.wilton.playground.notification.service.dto;

import com.wilton.playground.notification.domain.NotificationTemplate;
import java.util.Map;

public class CreateNotificationRequest {
    private NotificationTemplate template;
    private String recipientId;
    private Map<String, Object> tokenMap;

    private CreateNotificationRequest(Builder builder) {
        this.template = builder.template;
        this.recipientId = builder.recipientId;
        this.tokenMap = builder.tokenMap;
    }

    public NotificationTemplate getTemplate() {
        return template;
    }

    public String getRecipientId() {
        return recipientId;
    }

    public Map<String, Object> getTokenMap() {
        return tokenMap;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private NotificationTemplate template;
        private String recipientId;
        private Map<String, Object> tokenMap;

        public Builder template(NotificationTemplate template) {
            this.template = template;
            return this;
        }

        public Builder recipientId(String recipientId) {
            this.recipientId = recipientId;
            return this;
        }

        public Builder tokenMap(Map<String, Object> tokenMap) {
            this.tokenMap = tokenMap;
            return this;
        }

        public CreateNotificationRequest build() {
            return new CreateNotificationRequest(this);
        }
    }
}
