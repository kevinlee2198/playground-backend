package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.TextChatMessage;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TextChatMessageToTextChatMessageGraphQLDto
        implements Converter<TextChatMessage, TextChatMessageGraphQLDto> {
    @Override
    public @Nullable TextChatMessageGraphQLDto convert(TextChatMessage source) {
        TextChatMessageGraphQLDto destination = new TextChatMessageGraphQLDto();

        // Common fields
        destination.setId(source.getId());
        destination.setChatRoomId(source.getRoom().getId());
        destination.setUserId(source.getSender().getId());
        if (source.getReplyTo() != null) {
            destination.setReplyToId(source.getReplyTo().getId());
        }
        destination.setSystemMessage(source.isSystemMessage());
        destination.setCreatedDate(source.getCreatedDate());

        if (source.getDeletedDate() != null) {
            destination.setDeletedDate(source.getDeletedDate());
        } else if (!source.getLastModifiedDate().equals(source.getCreatedDate())) {
            destination.setUpdatedDate(source.getLastModifiedDate());
        }

        // Text-specific field
        destination.setContent(source.getContent());
        return destination;
    }
}
