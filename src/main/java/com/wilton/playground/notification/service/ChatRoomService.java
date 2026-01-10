package com.wilton.playground.notification.service;

import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.service.dto.CreateChatRoomRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;

public interface ChatRoomService {
    ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal);

    ChatRoom createChatRoom(CreateChatRoomRequest request, PlaygroundPrincipal principal);

    ChatRoomMember addChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);

    Optional<ChatRoomMember> removeChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);
}
