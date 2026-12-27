package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.SendTextChatMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import org.springframework.core.convert.converter.Converter;

public class SendTextChatMessageInputGraphQLDtoToSendTextChatMessageRequest
        implements Converter<SendTextChatMessageInputGraphQLDto, SendTextChatMessageRequest> {
    @Override
    public SendTextChatMessageRequest convert(SendTextChatMessageInputGraphQLDto source) {
        SendTextChatMessageRequest destination = new SendTextChatMessageRequest();
        destination.setRequestId(source.requestId());
        destination.setChatRoomId(source.chatRoomId());
        destination.setReplyToId(source.replyToId());
        destination.setMessage(source.content());
        return destination;
    }
}
