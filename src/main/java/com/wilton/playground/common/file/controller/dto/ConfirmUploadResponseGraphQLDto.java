package com.wilton.playground.common.file.controller.dto;

public class ConfirmUploadResponseGraphQLDto {
    private ResourceGraphQLDto resource;

    public ResourceGraphQLDto getResource() {
        return resource;
    }

    public void setResource(ResourceGraphQLDto resource) {
        this.resource = resource;
    }
}
