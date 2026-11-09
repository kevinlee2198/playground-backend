package com.wilton.playground.resource.service.dto;

/** A header the browser must send, verbatim, with the presigned PUT. */
public record UploadHeader(String name, String value) {}
