package com.wilton.playground.resource.service.dto;

import java.util.Set;

public record DeleteOutcome(Set<String> failedKeys, Set<String> errorCodes) {}
