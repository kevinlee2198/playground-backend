package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.notification.ChatRoomRole;
import java.time.Instant;

public record ChatRoomMemberGraphQLDto(Long id, String userId, ChatRoomRole role, Instant joinedDate)
        implements HasUserGraphQLDto {
    @Override
    public String getUserId() {
        return userId;
    }
}
