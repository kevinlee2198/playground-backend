package com.wilton.playground.notification.controller.dto;

public record SendChatMessageInputGraphQLDto(
        SendTextChatMessageInputGraphQLDto textMessage, SendMediaChatMessageInputGraphQLDto mediaMessage) {}
