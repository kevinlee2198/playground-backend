package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessageType;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.DirectMessageChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FriendshipService;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ChatRoomServiceImpl implements ChatRoomService {
    private final ChatRoomRepository chatRoomRepository;
    private final DirectMessageChatRoomRepository directMessageChatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final FriendshipService friendshipService;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    @Autowired
    public ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            DirectMessageChatRoomRepository directMessageChatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ChatMessageRepository chatMessageRepository,
            PlaygroundUserRepository playgroundUserRepository,
            FriendshipService friendshipService,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService) {
        this.chatRoomRepository = chatRoomRepository;
        this.directMessageChatRoomRepository = directMessageChatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.friendshipService = friendshipService;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional(readOnly = true)
    public ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal) {
        return chatRoomRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomRepository.findByMembersId_UserId(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public DirectMessageChatRoom createDirectMessage(
            CreateDirectMessageRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        String otherUserId = request.getUserId();

        // Validate friendship
        Set<String> usersToAdd = filterUsersFromCreateChatRoomRequest(Set.of(otherUserId), principal);
        if (usersToAdd.isEmpty()) {
            throw new IllegalArgumentException("Cannot create direct message with this user");
        }

        // Idempotent: return existing DM if one exists
        Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
        if (existingDm.isPresent()) {
            return existingDm.get();
        }

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        DirectMessageChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, otherUserId);
        return savedChatRoom;
    }

    @Override
    @Transactional
    public GroupChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Set<String> usersToAdd = filterUsersFromCreateChatRoomRequest(request.getMembers(), principal);
        if (usersToAdd.isEmpty()) {
            throw new IllegalArgumentException("Cannot create empty chat room");
        }

        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setName(request.getName());
        GroupChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        usersToAdd.forEach(member -> createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, member));
        return savedChatRoom;
    }

    private Set<String> filterUsersFromCreateChatRoomRequest(Set<String> members, PlaygroundPrincipal principal) {
        // Validate that the user has at least one other person they can add
        Limit limit = Limit.of(50);
        Sort sort = Sort.by(Sort.Direction.ASC, "id");

        Map<String, Friendship> userIdToFriendship = new HashMap<>();

        ScrollPosition scrollPosition = ScrollPosition.offset();
        Window<Friendship> friendshipWindow;

        do {
            friendshipWindow =
                    friendshipService.getFriendships(members, new Scrollable(scrollPosition, limit, sort), principal);

            friendshipWindow.forEach(friendship -> {
                if (principal.id().equals(friendship.getRequester().getId())) {
                    userIdToFriendship.put(friendship.getAddressee().getId(), friendship);
                } else {
                    userIdToFriendship.put(friendship.getRequester().getId(), friendship);
                }
            });

            if (friendshipWindow.hasNext()) {
                scrollPosition = friendshipWindow.positionAt(friendshipWindow.size() - 1);
            }

        } while (friendshipWindow.hasNext());

        Set<String> usersToBeAdded = new HashSet<>();

        // todo - maybe move this to a cerbos call
        for (String userId : members) {
            Friendship friendship = userIdToFriendship.get(userId);
            if (principal.id().equals(userId)) {
            } else if (friendship == null) {
                usersToBeAdded.add(userId);
            } else if (friendship.getFriendshipStatus() != FriendshipStatus.BLOCKED) {
                usersToBeAdded.add(userId);
            }
        }

        return usersToBeAdded;
    }

    private ChatRoomMember createChatRoomMember(ChatRoom chatRoom, ChatRoomRole role, String userId) {
        ChatRoomMember chatRoomMember = new ChatRoomMember();
        chatRoomMember.setChatRoom(chatRoom);
        chatRoomMember.setUser(playgroundUserRepository.getReferenceById(userId));
        chatRoomMember.setRole(role);
        return chatRoomMemberRepository.save(chatRoomMember);
    }

    @Override
    public Window<ChatRoomMember> getChatRoomMembers(
            Set<Long> memberIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.findAllByIdIn(
                memberIds, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoomMember> getChatRoomMembers(
            Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.findByChatRoomId(
                chatRoomId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public ChatRoomMember addChatRoomMember(Long chatRoomId, String userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new IllegalArgumentException("Cannot add members to a direct message chat room");
        }

        Optional<ChatRoomMember> chatRoomMemberOpt =
                chatRoomMemberRepository.findByChatRoomIdAndUserId(chatRoomId, userId);
        if (chatRoomMemberOpt.isPresent()) {
            return chatRoomMemberOpt.get();
        }

        ChatRoomMember chatRoomMember = new ChatRoomMember();
        chatRoomMember.setRole(ChatRoomRole.MEMBER);
        chatRoomMember.setUser(playgroundUserRepository.getReferenceById(userId));
        chatRoomMember.setChatRoom(chatRoom);

        chatRoomMember = chatRoomMemberRepository.save(chatRoomMember);

        SystemChatMessage systemMessage =
                createMemberSystemMessage(chatRoomId, userId, SystemChatMessageType.MEMBER_JOINED);
        SystemChatMessage savedSystemMessage = chatMessageRepository.save(systemMessage);

        ChatRoomMemberAddedEvent memberEvent = new ChatRoomMemberAddedEvent();
        memberEvent.setChatRoomId(chatRoomId);
        memberEvent.setCreatedDate(chatRoomMember.getCreatedDate());
        broadcastChatMessageEvent(memberEvent);

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        broadcastChatMessageEvent(messageEvent);

        return chatRoomMember;
    }

    @Override
    @Transactional
    public Optional<ChatRoomMember> removeChatRoomMember(
            Long chatRoomId, String userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new IllegalArgumentException("Cannot remove members from a direct message chat room");
        }

        Optional<ChatRoomMember> chatRoomMemberOpt =
                chatRoomMemberRepository.findByChatRoomIdAndUserId(chatRoomId, userId);
        if (chatRoomMemberOpt.isPresent()) {
            // todo - check permissions
            chatRoomMemberRepository.deleteById(chatRoomMemberOpt.get().getId());

            SystemChatMessage systemMessage =
                    createMemberSystemMessage(chatRoomId, userId, SystemChatMessageType.MEMBER_LEFT);
            SystemChatMessage savedSystemMessage = chatMessageRepository.save(systemMessage);

            ChatRoomMemberRemovedEvent memberEvent = new ChatRoomMemberRemovedEvent();
            memberEvent.setChatRoomId(chatRoomId);
            memberEvent.setCreatedDate(Instant.now());
            memberEvent.setUserId(userId);
            broadcastChatMessageEvent(memberEvent);

            ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
            messageEvent.setChatRoomId(chatRoomId);
            messageEvent.setChatMessageId(savedSystemMessage.getId());
            messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
            broadcastChatMessageEvent(messageEvent);
        }

        return chatRoomMemberOpt;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DirectMessageChatRoom> getDirectMessageChatRoom(String otherUserId, PlaygroundPrincipal principal) {
        return findDirectMessageBetweenUsers(principal.id(), otherUserId);
    }

    private Optional<DirectMessageChatRoom> findDirectMessageBetweenUsers(String userId1, String userId2) {
        return directMessageChatRoomRepository.findByMembersUserId(userId1).stream()
                .filter(chatRoom -> chatRoom.getMembers().stream()
                        .anyMatch(member -> member.getUser().getId().equals(userId2)))
                .findFirst();
    }

    private SystemChatMessage createMemberSystemMessage(Long chatRoomId, String userId, SystemChatMessageType type) {
        SystemChatMessage systemMessage = new SystemChatMessage();
        systemMessage.setRoom(chatRoomRepository.getReferenceById(chatRoomId));
        systemMessage.setSystemMessageType(type);
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("memberId", userId);
        systemMessage.setMetadata(metadata);
        return systemMessage;
    }

    private void broadcastChatMessageEvent(ChatEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                chatEventPublisher.publish(event);
            }
        });
    }
}
