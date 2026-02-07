package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateChatRoomRequest;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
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
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final FriendshipService friendshipService;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    @Autowired
    public ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            FriendshipService friendshipService,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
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
    public ChatRoom createChatRoom(CreateChatRoomRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Set<String> usersToAdd = filterUsersFromCreateChatRoomRequest(request.getMembers(), principal);
        if (usersToAdd.isEmpty()) {
            throw new IllegalArgumentException("Cannot create empty chat room");
        }

        if (request.isDirectMessage()) {
            if (usersToAdd.size() != 1) {
                throw new IllegalArgumentException("Direct message chat rooms must have exactly 2 members");
            }
            String otherUserId = usersToAdd.iterator().next();
            Optional<ChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
            if (existingDm.isPresent()) {
                throw new IllegalStateException("A direct message chat room already exists between these users");
            }
        }

        // 1. Create the chat room
        ChatRoom chatRoom = new ChatRoom();
        chatRoom.setName(request.getName());
        chatRoom.setDirectMessage(request.isDirectMessage());
        ChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        // 2. Add the current user as the Admin
        ChatRoomMember creatorAdmin = createChatRoomMember(chatRoom, ChatRoomRole.OWNER, principal.id());

        // Add the users as chat room members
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

        if (chatRoom.isDirectMessage()) {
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

        ChatRoomMemberAddedEvent event = new ChatRoomMemberAddedEvent();
        event.setChatRoomId(chatRoomId);
        event.setCreatedDate(chatRoomMember.getCreatedDate());
        broadcastChatMessageEvent(event);

        return chatRoomMember;
    }

    @Override
    public Optional<ChatRoomMember> removeChatRoomMember(
            Long chatRoomId, String userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom.isDirectMessage()) {
            throw new IllegalArgumentException("Cannot remove members from a direct message chat room");
        }

        Optional<ChatRoomMember> chatRoomMemberOpt =
                chatRoomMemberRepository.findByChatRoomIdAndUserId(chatRoomId, userId);
        if (chatRoomMemberOpt.isPresent()) {
            // todo - check permissions
            chatRoomMemberRepository.deleteById(chatRoomMemberOpt.get().getId());
        }

        ChatRoomMemberRemovedEvent event = new ChatRoomMemberRemovedEvent();
        event.setChatRoomId(chatRoomId);
        event.setCreatedDate(Instant.now());
        event.setUserId(userId);
        broadcastChatMessageEvent(event);
        return chatRoomMemberOpt;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChatRoom> getDirectMessageChatRoom(String otherUserId, PlaygroundPrincipal principal) {
        return findDirectMessageBetweenUsers(principal.id(), otherUserId);
    }

    private Optional<ChatRoom> findDirectMessageBetweenUsers(String userId1, String userId2) {
        return chatRoomRepository.findByDirectMessageTrueAndMembers_UserId(userId1).stream()
                .filter(chatRoom -> chatRoom.getMembers().stream()
                        .anyMatch(member -> member.getUser().getId().equals(userId2)))
                .findFirst();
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
