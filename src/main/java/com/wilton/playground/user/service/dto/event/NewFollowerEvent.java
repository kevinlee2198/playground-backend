package com.wilton.playground.user.service.dto.event;

public record NewFollowerEvent(Long recipientId, Long followerId) {}
