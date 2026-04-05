package com.wilton.playground.user.service.dto.event;

public record NewFollowerEvent(String recipientId, String followerId) {}
