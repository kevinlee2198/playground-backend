package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessageType;
import com.wilton.playground.notification.exception.DirectMessageNotAllowedException;
import com.wilton.playground.notification.exception.InvalidRoleTransitionException;
import com.wilton.playground.notification.exception.OwnerCannotLeaveException;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.DirectMessageChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.FriendshipService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.Collections;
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
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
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
    private final BlockedUserContext blockedUserContext;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    private static final Map<String, AttributeMapping<ChatRoom>> CHAT_ROOM_ATTR_MAP = Map.of(
            "request.resource.attr.chat_room_member_ids",
            new AttributeMapping.PredicateMapping<>((cb, root, operator, value) -> {
                Subquery<Long> subquery = cb.createQuery().subquery(Long.class);
                Root<ChatRoomMember> memberRoot = subquery.from(ChatRoomMember.class);
                subquery.select(cb.literal(1L));
                subquery.where(
                        cb.equal(memberRoot.get("chatRoom").get("id"), root.get("id")),
                        cb.equal(memberRoot.get("user").get("id"), value));
                return cb.exists(subquery);
            }));

    @Autowired
    public ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            DirectMessageChatRoomRepository directMessageChatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ChatMessageRepository chatMessageRepository,
            PlaygroundUserRepository playgroundUserRepository,
            FriendshipService friendshipService,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService,
            BlockedUserContext blockedUserContext) {
        this.chatRoomRepository = chatRoomRepository;
        this.directMessageChatRoomRepository = directMessageChatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.friendshipService = friendshipService;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.blockedUserContext = blockedUserContext;
    }

    private ResourceAttributeEnricher chatRoomEnricher(Long chatRoomId) {
        return () -> {
            var s = Scrollable.unbounded();
            var members = chatRoomMemberRepository
                    .findByChatRoomId(chatRoomId, s.position(), s.limit(), s.sort())
                    .getContent();
            return ResourceAttributeEnrichers.chatRoomMemberList(
                            members, m -> m.getUser().getId(), ChatRoomMember::getRole)
                    .enrich();
        };
    }

    private void checkChatRoomPermission(
            ChatRoom chatRoom, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_ROOM_RESOURCE_NAME,
                chatRoom,
                action,
                chatRoomEnricher(chatRoom.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public ChatRoom getChatRoomStrict(Long id, PlaygroundPrincipal principal) {
        ChatRoom chatRoom =
                chatRoomRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", id));
        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.READ, principal);
        return chatRoom;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal) {
        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, CHAT_ROOM_RESOURCE_NAME, "read");
        QueryPlanResult<ChatRoom> result = JpaQueryPlanAdapter.toSpecification(plan, CHAT_ROOM_ATTR_MAP);

        Specification<ChatRoom> spec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> denied -> null;
                    case QueryPlanResult.AlwaysAllowed<?> allowed -> (root, query, cb) -> cb.conjunction();
                    case QueryPlanResult.Conditional<ChatRoom> c -> c.specification();
                };

        if (spec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.offset(), false);
        }

        return chatRoomRepository.findBy(
                spec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional
    public DirectMessageChatRoom createDirectMessage(
            CreateDirectMessageRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

        String otherUserId = request.getUserId();

        // Check that neither user has blocked the other
        validateCanCreateDirectMessage(otherUserId, principal);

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

    private void validateCanCreateDirectMessage(String otherUserId, PlaygroundPrincipal principal) {
        if (friendshipService.isEitherUserBlocked(principal.id(), otherUserId)) {
            throw new AccessDeniedException("Cannot create direct message: one of the users has blocked the other");
        }
    }

    @Override
    @Transactional
    public GroupChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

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
    @Transactional(readOnly = true)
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
            throw new DirectMessageNotAllowedException("Cannot add members to a direct message chat room");
        }

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.ADD, principal);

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
            throw new DirectMessageNotAllowedException("Cannot remove members from a direct message chat room");
        }

        // Step 1: Cerbos check - is the principal an Owner or Admin of the room?
        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.REMOVE, principal);

        ChatRoomMember targetMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoomId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));

        // Step 2: Admin-on-Admin / Admin-on-Owner guard
        // If the principal is not the Owner, they are an Admin.
        // Admins cannot remove other Admins or the Owner.
        ChatRoomMember principalMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoomId, principal.id())
                .orElseThrow(() -> new AccessDeniedException("User is not a member of chat-room " + chatRoomId));

        if (principalMember.getRole() == ChatRoomRole.ADMIN) {
            if (targetMember.getRole() == ChatRoomRole.ADMIN || targetMember.getRole() == ChatRoomRole.OWNER) {
                throw new AccessDeniedException("Admins can only remove Members, not other Admins or the Owner");
            }
        }

        // Step 3: Owner cannot be removed directly (they must transfer first or delete the room)
        if (targetMember.getRole() == ChatRoomRole.OWNER) {
            throw new IllegalArgumentException("The Owner cannot be removed. Transfer ownership or delete the room.");
        }

        chatRoomMemberRepository.deleteById(targetMember.getId());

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

        return Optional.of(targetMember);
    }

    @Override
    @Transactional
    public ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException("Cannot rename a direct message chat room");
        }

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.UPDATE, principal);

        chatRoom.setName(name);
        return chatRoomRepository.save(chatRoom);
    }

    @Override
    @Transactional
    public UpdateChatRoomMemberRoleResult updateChatRoomMemberRole(
            Long chatRoomId, String userId, ChatRoomRole newRole, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException(
                    "Role management is not applicable to direct message chat rooms");
        }

        ChatRoomMember target = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoomId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));

        ChatRoomRole currentRole = target.getRole();
        if (currentRole == newRole) {
            throw new InvalidRoleTransitionException("Member already has role " + newRole, currentRole, newRole);
        }

        // Determine the Cerbos action based on the role transition
        PlaygroundResourceAction action =
                switch (newRole) {
                    case ADMIN -> {
                        if (currentRole != ChatRoomRole.MEMBER) {
                            throw new InvalidRoleTransitionException(
                                    "Only Members can be promoted to Admin", currentRole, newRole);
                        }
                        yield PlaygroundResourceAction.PROMOTE;
                    }
                    case MEMBER -> {
                        if (currentRole != ChatRoomRole.ADMIN) {
                            throw new InvalidRoleTransitionException(
                                    "Only Admins can be demoted to Member", currentRole, newRole);
                        }
                        yield PlaygroundResourceAction.DEMOTE;
                    }
                    case OWNER -> {
                        if (userId.equals(principal.id())) {
                            throw new InvalidRoleTransitionException(
                                    "Cannot transfer ownership to yourself", currentRole, newRole);
                        }
                        yield PlaygroundResourceAction.TRANSFER;
                    }
                };

        checkChatRoomPermission(chatRoom, action, principal);

        ChatRoomMember previousOwner = null;

        if (newRole == ChatRoomRole.OWNER) {
            // Transfer: demote current owner to Member
            ChatRoomMember currentOwnerMember = chatRoomMemberRepository
                    .findByChatRoomIdAndUserId(chatRoomId, principal.id())
                    .orElseThrow(
                            () -> new AccessDeniedException("Principal is not a member of chat-room " + chatRoomId));
            if (currentOwnerMember.getRole() != ChatRoomRole.OWNER) {
                throw new AccessDeniedException("Only the current Owner can transfer ownership");
            }
            currentOwnerMember.setRole(ChatRoomRole.MEMBER);
            previousOwner = chatRoomMemberRepository.save(currentOwnerMember);
        }

        target.setRole(newRole);
        ChatRoomMember savedTarget = chatRoomMemberRepository.save(target);

        return new UpdateChatRoomMemberRoleResult(savedTarget, previousOwner);
    }

    @Override
    @Transactional
    public void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException("Cannot leave a direct message chat room");
        }

        ChatRoomMember member = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoomId, principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", principal.id()));

        if (member.getRole() == ChatRoomRole.OWNER) {
            throw new OwnerCannotLeaveException(
                    "The Owner cannot leave without first transferring ownership to another member");
        }

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.LEAVE, principal);

        chatRoomMemberRepository.deleteById(member.getId());

        SystemChatMessage systemMessage =
                createMemberSystemMessage(chatRoomId, principal.id(), SystemChatMessageType.MEMBER_LEFT);
        SystemChatMessage savedSystemMessage = chatMessageRepository.save(systemMessage);

        ChatRoomMemberRemovedEvent memberEvent = new ChatRoomMemberRemovedEvent();
        memberEvent.setChatRoomId(chatRoomId);
        memberEvent.setCreatedDate(Instant.now());
        memberEvent.setUserId(principal.id());
        broadcastChatMessageEvent(memberEvent);

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        broadcastChatMessageEvent(messageEvent);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DirectMessageChatRoom> getDirectMessageChatRoom(String otherUserId, PlaygroundPrincipal principal) {
        return findDirectMessageBetweenUsers(principal.id(), otherUserId);
    }

    private Optional<DirectMessageChatRoom> findDirectMessageBetweenUsers(String userId1, String userId2) {
        var s = Scrollable.unbounded();
        return directMessageChatRoomRepository.findByMembersUserId(userId1, s.position(), s.limit(), s.sort()).stream()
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
