package com.wilton.playground.common.controller.dto.error;

public record DuplicateMediaError(String message, Long existingGameMediaId) {}
