package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.MediaChatMessage;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class MediaChatMessageToMediaChatMessageGraphQLDto
        implements Converter<MediaChatMessage, MediaChatMessageGraphQLDto> {
    @Override
    public @Nullable MediaChatMessageGraphQLDto convert(MediaChatMessage source) {
        MediaChatMessageGraphQLDto destination = new MediaChatMessageGraphQLDto();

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

        // Media-specific field
        destination.setCaption(source.getCaption());
        return destination;
    }
}
