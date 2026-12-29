package com.wilton.playground.notification.service.dto;

import com.wilton.playground.resource.service.CleanUpload;

public final class SendMediaChatMessageRequest extends SendChatMessageRequest {
    private Long resourceId;
    private CleanUpload upload;
    private String caption;

    public Long getResourceId() {
        return resourceId;
    }

    public void setResourceId(Long resourceId) {
        this.resourceId = resourceId;
    }

    public CleanUpload getUpload() {
        return upload;
    }

    public void setUpload(CleanUpload upload) {
        this.upload = upload;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }
}
