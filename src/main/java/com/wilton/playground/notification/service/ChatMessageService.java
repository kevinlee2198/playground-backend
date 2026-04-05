package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface ChatMessageService {
    ChatMessage getChatMessageStrict(Long id, PlaygroundPrincipal principal);

    Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<ChatMessage> getChatMessages(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal);

    ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal);

    Optional<ChatMessage> deleteMessage(Long id, PlaygroundPrincipal principal);
}
