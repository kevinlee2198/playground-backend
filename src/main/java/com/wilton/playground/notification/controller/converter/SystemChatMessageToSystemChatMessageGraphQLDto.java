package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberLeftChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.SystemChatMessage;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SystemChatMessageToSystemChatMessageGraphQLDto
        implements Converter<SystemChatMessage, ChatMessageGraphQLDto> {
    @Override
    public @Nullable ChatMessageGraphQLDto convert(SystemChatMessage source) {
        return switch (source.getSystemMessageType()) {
            case MEMBER_JOINED -> convertToMemberJoined(source);
            case MEMBER_LEFT -> convertToMemberLeft(source);
        };
    }

    private MemberJoinedChatMessageGraphQLDto convertToMemberJoined(SystemChatMessage source) {
        MemberJoinedChatMessageGraphQLDto destination = new MemberJoinedChatMessageGraphQLDto();
        destination.setId(source.getId());
        destination.setChatRoomId(source.getRoom().getId());
        destination.setCreatedDate(source.getCreatedDate());
        if (source.getMetadata() != null) {
            Object memberId = source.getMetadata().get("memberId");
            if (memberId instanceof Number memberIdNum) {
                destination.setMemberId(memberIdNum.longValue());
            } else if (memberId instanceof String memberIdStr) {
                destination.setMemberId(Long.parseLong(memberIdStr));
            }
        }
        return destination;
    }

    private MemberLeftChatMessageGraphQLDto convertToMemberLeft(SystemChatMessage source) {
        MemberLeftChatMessageGraphQLDto destination = new MemberLeftChatMessageGraphQLDto();
        destination.setId(source.getId());
        destination.setChatRoomId(source.getRoom().getId());
        destination.setCreatedDate(source.getCreatedDate());
        if (source.getMetadata() != null) {
            Object memberId = source.getMetadata().get("memberId");
            if (memberId instanceof Number memberIdNum) {
                destination.setMemberId(memberIdNum.longValue());
            } else if (memberId instanceof String memberIdStr) {
                destination.setMemberId(Long.parseLong(memberIdStr));
            }
        }
        return destination;
    }
}
