package com.wilton.playground.notification.controller.dto;

public record UpdateChatRoomMemberRoleResponseGraphQLDto(
        ChatRoomMemberGraphQLDto member, ChatRoomMemberGraphQLDto previousOwner) {}
