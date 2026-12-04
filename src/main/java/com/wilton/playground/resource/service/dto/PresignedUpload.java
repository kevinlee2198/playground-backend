package com.wilton.playground.resource.service.dto;

import java.util.List;

public record PresignedUpload(String url, List<UploadHeader> headers) {}
