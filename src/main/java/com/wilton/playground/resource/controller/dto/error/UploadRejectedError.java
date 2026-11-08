package com.wilton.playground.resource.controller.dto.error;

import com.wilton.playground.resource.domain.UploadRejectionReason;

public record UploadRejectedError(String message, UploadRejectionReason reason) {}
