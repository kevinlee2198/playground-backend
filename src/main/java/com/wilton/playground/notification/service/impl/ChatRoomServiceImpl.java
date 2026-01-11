package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter.ROLE_PREFIX;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.ChatRoomMemberId;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateChatRoomRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FriendshipService;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatRoomServiceImpl implements ChatRoomService {
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final FriendshipService friendshipService;
    private final PermissionService permissionService;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    @Autowired
    public ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            FriendshipService friendshipService,
            PermissionService permissionService) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.friendshipService = friendshipService;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional(readOnly = true)
    public ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal) {
        return chatRoomRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomRepository.findByMembersId_UserId(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public ChatRoom createChatRoom(CreateChatRoomRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        // 1. Create the chat room
        ChatRoom chatRoom = new ChatRoom();
        chatRoom.setName(request.getName());
        ChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        // 2. Add the current user as the Admin
        ChatRoomMember creatorAdmin = createChatRoomMember(chatRoom, ChatRoomRole.OWNER, principal.id());

        // Check if we can add the requested users

        // Add the users as chat room members
        request.getMembers().forEach(member -> createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, member));
        return null;
    }

    private ChatRoomMember createChatRoomMember(ChatRoom chatRoom, ChatRoomRole role, String userId) {
        ChatRoomMemberId memberId = new ChatRoomMemberId();
        memberId.setChatRoomId(chatRoom.getId());
        memberId.setUserId(userId);
        ChatRoomMember chatRoomMember = new ChatRoomMember();
        chatRoomMember.setId(memberId);
        chatRoomMember.setRole(role);
        return chatRoomMemberRepository.save(chatRoomMember);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoomMember> getChatRoomMembers(
            Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.findByRoomId(
                chatRoomId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public ChatRoomMember addChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        ChatRoomMemberId chatRoomMemberId = new ChatRoomMemberId();
        chatRoomMemberId.setUserId(userId);
        chatRoomMemberId.setChatRoomId(chatRoomId);

        Optional<ChatRoomMember> chatRoomMemberOpt = chatRoomMemberRepository.findById(chatRoomMemberId);
        if (chatRoomMemberOpt.isPresent()) {
            return chatRoomMemberOpt.get();
        }

        ChatRoomMember chatRoomMember = new ChatRoomMember();
        chatRoomMember.setId(chatRoomMemberId);
        chatRoomMember.setRole(ChatRoomRole.MEMBER);
        chatRoomMember.setUser(playgroundUserRepository.getReferenceById(userId));
        chatRoomMember.setRoom(chatRoom);

        return chatRoomMemberRepository.save(chatRoomMember);
    }

    @Override
    public Optional<ChatRoomMember> removeChatRoomMember(
            Long chatRoomId, String userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        ChatRoomMemberId chatRoomMemberId = new ChatRoomMemberId();
        chatRoomMemberId.setUserId(userId);
        chatRoomMemberId.setChatRoomId(chatRoomId);

        Optional<ChatRoomMember> chatRoomMemberOpt = chatRoomMemberRepository.findById(chatRoomMemberId);
        if (chatRoomMemberOpt.isPresent()) {
            // todo - check permissions
            chatRoomMemberRepository.deleteById(chatRoomMemberOpt.get().getId());
        }
        return chatRoomMemberOpt;
    }

    private void canAddUsers(Set<String> userIds, ChatRoomMember member, PlaygroundPrincipal principal) {
        Sort sort = Sort.by(Sort.Order.by("id"));
        Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(50), sort);

        Window<Friendship> friendships;
        do {
            friendships = friendshipService.getFriendships(userIds, scrollable, principal);

            Set<String> roles = principal.authorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .map(authority -> authority.replaceFirst(ROLE_PREFIX, ""))
                    .map(String::toLowerCase)
                    .collect(Collectors.toSet());

            roles.add("chat-room-" + member.getRole().toString().toLowerCase());

            PermissionPrincipal permissionPrincipal = PermissionPrincipal.builder()
                    .id(principal.id())
                    .roles(roles)
                    .build();

            PermissionResource permissionResource = PermissionResource.builder().build();

            PermissionActionsOnResource actionsOnResource =
                    new PermissionActionsOnResource(permissionResource, PlaygroundResourceAction.ADD);

            permissionService.hasPermission(permissionPrincipal, actionsOnResource);
        } while (friendships.hasNext());
    }
}
