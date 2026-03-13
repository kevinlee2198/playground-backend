package com.wilton.playground.notification.service.dto;

public final class SendMediaChatMessageRequest extends SendChatMessageRequest {
    private Long resourceId;
    private String caption;

    public Long getResourceId() {
        return resourceId;
    }

    public void setResourceId(Long resourceId) {
        this.resourceId = resourceId;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }
}
