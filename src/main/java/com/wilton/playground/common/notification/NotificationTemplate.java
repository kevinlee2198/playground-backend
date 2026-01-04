package com.wilton.playground.common.notification;

public enum NotificationTemplate {
    GAME_START("game_start");

    private final String templateKey;

    NotificationTemplate(String templateKey) {
        this.templateKey = templateKey;
    }

    public String getTemplateKey() {
        return templateKey;
    }
}
