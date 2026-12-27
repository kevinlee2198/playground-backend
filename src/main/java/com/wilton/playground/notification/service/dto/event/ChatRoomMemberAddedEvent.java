package com.wilton.playground.notification.service.dto.event;

import com.wilton.playground.notification.domain.ChatRoomMember;
import java.time.Instant;

public record ChatRoomMemberAddedEvent(Long chatRoomId, ChatRoomMember member, Instant createdDate)
        implements ChatEvent {}
