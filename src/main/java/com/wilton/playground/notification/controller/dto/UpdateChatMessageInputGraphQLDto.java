package com.wilton.playground.notification.controller.dto;

import jakarta.validation.Valid;

public record UpdateChatMessageInputGraphQLDto(@Valid UpdateTextChatMessageInputGraphQLDto textMessage) {}
