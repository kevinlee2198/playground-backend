package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.shared.ChatRoomRole;
import java.time.Instant;

public record ChatRoomMemberGraphQLDto(Long id, Long chatRoomId, Long userId, ChatRoomRole role, Instant joinedDate)
        implements HasUserGraphQLDto {
    @Override
    public Long getUserId() {
        return userId;
    }
}
