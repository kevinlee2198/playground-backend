package com.wilton.playground.common.notification;

public enum NotificationTemplate {
    GAME_START("game_start"),
    PENDING_FRIEND_REQUEST("pending_friend_request"),
    ACCEPTED_FRIEND_REQUEST("accepted_friend_request");

    private final String templateKey;

    NotificationTemplate(String templateKey) {
        this.templateKey = templateKey;
    }

    public String getTemplateKey() {
        return templateKey;
    }
}
