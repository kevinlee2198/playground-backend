package com.wilton.playground.resource.service.dto;

import java.util.List;

/** A presigned PUT URL plus the signed headers the browser must send with it, sorted by name. */
public record PresignedUpload(String url, List<UploadHeader> headers) {}
