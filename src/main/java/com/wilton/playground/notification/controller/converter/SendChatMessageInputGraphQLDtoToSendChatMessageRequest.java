package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.SendChatMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import org.springframework.core.convert.converter.Converter;

public class SendChatMessageInputGraphQLDtoToSendChatMessageRequest
        implements Converter<SendChatMessageInputGraphQLDto, SendChatMessageRequest> {
    @Override
    public SendChatMessageRequest convert(SendChatMessageInputGraphQLDto source) {
        SendChatMessageRequest destination = null;
        if (source.textMessage() != null) {
            destination =
                    new SendTextChatMessageInputGraphQLDtoToSendTextChatMessageRequest().convert(source.textMessage());
        }
        return destination;
    }
}
