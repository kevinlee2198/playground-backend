package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.SendChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendMediaChatMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import org.springframework.core.convert.converter.Converter;

public class SendChatMessageInputGraphQLDtoToSendChatMessageRequest
        implements Converter<SendChatMessageInputGraphQLDto, SendChatMessageRequest> {
    @Override
    public SendChatMessageRequest convert(SendChatMessageInputGraphQLDto source) {
        if (source.textMessage() != null) {
            return new SendTextChatMessageInputGraphQLDtoToSendTextChatMessageRequest().convert(source.textMessage());
        } else if (source.mediaMessage() != null) {
            return convertMediaMessage(source.mediaMessage());
        }
        return null;
    }

    private SendMediaChatMessageRequest convertMediaMessage(SendMediaChatMessageInputGraphQLDto source) {
        SendMediaChatMessageRequest request = new SendMediaChatMessageRequest();
        request.setRequestId(source.requestId());
        request.setChatRoomId(source.chatRoomId());
        request.setReplyToId(source.replyToId());
        request.setResourceId(source.resourceId());
        request.setCaption(source.caption());
        return request;
    }
}
