package com.wilton.playground.core.controller.dto.error;

public record DuplicateMediaError(String message, Long existingGameMediaId) {}
