package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateMessageRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface ChatMessageService {
    ChatMessage getChatMessageStrict(Long id, PlaygroundPrincipal principal);

    Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    ChatMessage sendMessage(SendChatMessageRequest request, PlaygroundPrincipal principal);

    ChatMessage updateMessage(UpdateMessageRequest request, PlaygroundPrincipal principal);

    Optional<ChatMessage> deleteMessage(Long id, PlaygroundPrincipal principal);
}
