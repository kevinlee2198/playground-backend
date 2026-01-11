package com.wilton.playground.notification.controller.dto;

public record SendTextChatMessageInputGraphQLDto(Long chatRoomId, String content, Long replyToId) {}
