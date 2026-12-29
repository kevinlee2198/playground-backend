package com.wilton.playground.resource.service;

import com.wilton.playground.resource.domain.FileFormat;

/**
 * A pending upload whose file may be shown to others: it was verified, a photo was cleaned, and the result is stored
 * where download links point. Only {@link ResourceService#cleanUpload} makes one.
 */
public record CleanUpload(Long resourceId, FileFormat format, long size) {}
