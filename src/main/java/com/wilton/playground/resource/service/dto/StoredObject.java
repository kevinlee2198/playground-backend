package com.wilton.playground.resource.service.dto;

/** What S3 reports about a stored object: its byte size and the ETag that identifies those exact bytes. */
public record StoredObject(long size, String eTag) {}
