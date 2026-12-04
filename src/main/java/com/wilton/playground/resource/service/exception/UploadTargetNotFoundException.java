package com.wilton.playground.resource.service.exception;

public class UploadTargetNotFoundException extends RuntimeException {

    private final Long targetId;

    public UploadTargetNotFoundException(Long targetId) {
        super("Upload target not found");
        this.targetId = targetId;
    }

    public Long getTargetId() {
        return targetId;
    }
}
