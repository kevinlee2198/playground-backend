package com.wilton.playground.league.shared.controller.dto.error;

public record BatchCapExceededError(String message, int submittedCount, int maxCount) {}
