package com.wilton.playground.notification.controller.dto;

public class MediaChatMessageGraphQLDto extends UserChatMessageGraphQLDto {
    private String caption;

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }
}
