package com.wilton.playground.resource.service.dto;

import com.wilton.playground.resource.domain.UploadPurpose;

public record RequestUploadRequest(UploadPurpose purpose, Long targetId, String mimeType, long size) {}
