package com.wilton.playground.resource.service.dto;

import java.util.Set;

/** The per-key failures of a batch delete: the keys S3 could not delete and the distinct error codes it gave. */
public record DeleteOutcome(Set<String> failedKeys, Set<String> errorCodes) {}
