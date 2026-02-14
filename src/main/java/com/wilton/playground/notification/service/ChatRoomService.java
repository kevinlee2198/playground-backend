package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface ChatRoomService {
    ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal);

    Window<ChatRoom> getChatRooms(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal);

    DirectMessageChatRoom createDirectMessage(CreateDirectMessageRequest request, PlaygroundPrincipal principal);

    GroupChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal);

    Window<ChatRoomMember> getChatRoomMembers(
            Set<Long> memberIds, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<ChatRoomMember> getChatRoomMembers(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal);

    ChatRoomMember addChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);

    Optional<ChatRoomMember> removeChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal);

    Optional<DirectMessageChatRoom> getDirectMessageChatRoom(String otherUserId, PlaygroundPrincipal principal);
}
