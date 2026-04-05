package com.wilton.playground.user.controller.dto.error;

public record FollowRequestAlreadyExistsError(String message, Long requestId) {}
