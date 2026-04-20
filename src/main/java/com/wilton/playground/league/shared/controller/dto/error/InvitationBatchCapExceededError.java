package com.wilton.playground.league.shared.controller.dto.error;

public record InvitationBatchCapExceededError(String message, int submittedCount, int maxCount) {}
