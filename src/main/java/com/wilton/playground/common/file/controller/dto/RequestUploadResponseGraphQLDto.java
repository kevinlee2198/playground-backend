package com.wilton.playground.common.file.controller.dto;

public class RequestUploadResponseGraphQLDto {
    private String uploadUrl;
    private Long resourceId;

    public String getUploadUrl() {
        return uploadUrl;
    }

    public void setUploadUrl(String uploadUrl) {
        this.uploadUrl = uploadUrl;
    }

    public Long getResourceId() {
        return resourceId;
    }

    public void setResourceId(Long resourceId) {
        this.resourceId = resourceId;
    }
}
