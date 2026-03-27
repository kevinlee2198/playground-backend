package com.wilton.playground.common.controller.dto.error;

public record FollowRequestAlreadyExistsError(String message, Long requestId) {}
