package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface ChatMessageService {
    Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    Map<Long, ChatMessage> findMessagesWhereMember(Set<Long> ids, Long userId);

    /** No permission check: pass only rooms that the person may read. */
    Map<Long, ChatMessage> findLastMessages(Set<Long> chatRoomIds);

    ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal);

    Optional<ChatMessage> findSentMessage(SendChatMessageRequest request, PlaygroundPrincipal principal);

    ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal);

    void deleteMessage(Long id, PlaygroundPrincipal principal);
}
