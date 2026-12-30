package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.CommunityChatRoom;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessageType;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.DirectMessageChatRoomRepository;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatActions.LockedMembers;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMemberAction;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomReadEvent;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.UserActions;
import com.wilton.playground.user.service.UserPairLock;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ChatRoomServiceImpl implements ChatRoomService {
    private static final Logger log = LoggerFactory.getLogger(ChatRoomServiceImpl.class);

    private final ChatRoomRepository chatRoomRepository;
    private final DirectMessageChatRoomRepository directMessageChatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final UserActions userActions;
    private final UserPairLock userPairLock;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;
    private final ChatActions chatActions;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    private static final Map<String, AttributeMapping<ChatRoom>> CHAT_ROOM_ATTR_MAP = Map.of(
            "request.resource.attr.chat_room_member_ids",
            new AttributeMapping.PredicateMapping<>((cb, root, _, value) -> {
                Subquery<Long> subquery = cb.createQuery().subquery(Long.class);
                Root<ChatRoomMember> memberRoot = subquery.from(ChatRoomMember.class);
                subquery.select(cb.literal(1L));
                subquery.where(
                        cb.equal(memberRoot.get("chatRoom").get("id"), root.get("id")),
                        cb.equal(memberRoot.get("user").get("id"), value));
                return cb.exists(subquery);
            }));

    @Autowired
    ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            DirectMessageChatRoomRepository directMessageChatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ChatMessageRepository chatMessageRepository,
            PlaygroundUserRepository playgroundUserRepository,
            UserActions userActions,
            UserPairLock userPairLock,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService,
            ChatActions chatActions) {
        this.chatRoomRepository = chatRoomRepository;
        this.directMessageChatRoomRepository = directMessageChatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.userActions = userActions;
        this.userPairLock = userPairLock;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.chatActions = chatActions;
    }

    private ResourceAttributeEnricher chatRoomEnricher(Long chatRoomId) {
        return () -> {
            var s = Scrollable.unbounded();
            var members = chatRoomMemberRepository
                    .findByChatRoom_Id(chatRoomId, s.position(), s.limit(), s.sort())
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
        if (!SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                CHAT_ROOM_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.READ,
                chatRoomEnricher(id))) {
            SecurityUtil.logDenied(
                    log, principal, CHAT_ROOM_RESOURCE_NAME, id, PlaygroundResourceAction.READ, "NOT_FOUND");
            throw new ResourceNotFoundException(CHAT_ROOM_RESOURCE_NAME, "id", id);
        }
        return chatRoom;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ChatRoom> findRoomsWhereMember(Set<Long> chatRoomIds, Long userId) {
        if (userId == null || chatRoomIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ChatRoom> result = new HashMap<>();
        for (ChatRoomMember member : chatRoomMemberRepository.findByChatRoom_IdInAndUser_Id(chatRoomIds, userId)) {
            result.put(member.getChatRoom().getId(), member.getChatRoom());
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findUnreadRoomIds(Set<Long> chatRoomIds, Long userId) {
        return chatRoomMemberRepository.findUnreadRoomIds(chatRoomIds, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public int countUnreadRooms(PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.countUnreadRooms(principal.id());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Scrollable scrollable, PlaygroundPrincipal principal) {
        PermissionPrincipal permPrincipal = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, CHAT_ROOM_RESOURCE_NAME, "read");
        QueryPlanResult<ChatRoom> result = JpaQueryPlanAdapter.toSpecification(plan, CHAT_ROOM_ATTR_MAP);

        Specification<ChatRoom> spec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> _ -> null;
                    case QueryPlanResult.AlwaysAllowed<?> _ -> (_, _, cb) -> cb.conjunction();
                    case QueryPlanResult.Conditional<ChatRoom> c -> c.specification();
                };

        if (spec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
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

        Long otherUserId = request.getUserId();

        if (otherUserId.equals(principal.id())) {
            throw new InvalidRequestException();
        }

        userPairLock.lock(principal.id(), otherUserId);
        Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
        if (existingDm.isPresent()) {
            return existingDm.get();
        }
        requireMayChatWith(Set.of(otherUserId), principal);

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        DirectMessageChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, otherUserId);
        log.debug("DM room created with user {}", otherUserId);
        return savedChatRoom;
    }

    @Override
    @Transactional
    public ChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

        Optional<ChatRoom> replayed = findCreatedGroupChat(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        Set<Long> usersToAdd = new HashSet<>(request.getMembers());
        usersToAdd.remove(principal.id());
        if (usersToAdd.isEmpty()) {
            throw new InvalidRequestException();
        }
        requireMayChatWith(usersToAdd, principal);

        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setName(request.getName());
        chatRoom.setRequestId(request.getRequestId());
        GroupChatRoom savedChatRoom = chatRoomRepository.saveAndFlush(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        usersToAdd.forEach(userId -> createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, userId));
        log.debug("Group chat room created");
        return savedChatRoom;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChatRoom> findCreatedGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.getRequestId(), "requestId");
        return chatRoomRepository
                .findByCreatedByAndRequestId(principal.id(), request.getRequestId())
                .map(chatRoom -> getChatRoomStrict(chatRoom.getId(), principal));
    }

    @Override
    @Transactional
    public void createCommunityChatRoom(Long communityId, String name, Long creatorUserId) {
        CommunityChatRoom chatRoom = new CommunityChatRoom();
        chatRoom.setCommunityId(communityId);
        chatRoom.setName(name);
        createChatRoomMember(chatRoomRepository.save(chatRoom), ChatRoomRole.ADMIN, creatorUserId);
        log.debug("Chat room created for community {}", communityId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Long> findCommunityRoomId(Long communityId) {
        return chatRoomRepository.findIdByCommunityId(communityId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ChatRoom> findCommunityRoomsWhereMember(Set<Long> communityIds, Long userId) {
        if (userId == null || communityIds.isEmpty()) {
            return Map.of();
        }
        return chatRoomRepository.findOfCommunitiesWhereMember(communityIds, userId).stream()
                .collect(Collectors.toMap(CommunityChatRoom::getCommunityId, Function.identity()));
    }

    @Override
    @Transactional
    public ChatRoomMember syncMember(Long chatRoomId, Long userId, ChatRoomRole role) {
        ChatRoom chatRoom = lockCommunityChatRoom(chatRoomId);

        Optional<ChatRoomMember> existing = chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(chatRoomId, userId);
        if (existing.isPresent()) {
            ChatRoomMember member = existing.get();
            if (member.getRole() == role) {
                return member;
            }
            member.setRole(role);
            log.debug("Synced member {} role to {} in chat room {}", userId, role, chatRoomId);
            return chatRoomMemberRepository.save(member);
        }

        ChatRoomMember chatRoomMember = createChatRoomMember(chatRoom, role, userId);
        publishMemberAdded(chatRoomId, chatRoomMember);
        log.debug("Synced member {} added to chat room {} as {}", userId, chatRoomId, role);
        return chatRoomMember;
    }

    @Override
    @Transactional
    public void removeSyncedMember(Long chatRoomId, Long userId) {
        lockCommunityChatRoom(chatRoomId);

        Optional<ChatRoomMember> existing = chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(chatRoomId, userId);
        if (existing.isEmpty()) {
            return;
        }

        chatRoomMemberRepository.deleteById(existing.get().getId());
        publishMemberRemoved(chatRoomId, userId);
        log.debug("Synced member {} removed from chat room {}", userId, chatRoomId);
    }

    @Override
    @Transactional
    public void markReadOnly(Long chatRoomId) {
        lockCommunityChatRoom(chatRoomId);
        chatRoomRepository.markReadOnly(chatRoomId, Instant.now());
        log.debug("Chat room {} marked read-only", chatRoomId);
    }

    private ChatRoom lockCommunityChatRoom(Long chatRoomId) {
        chatRoomRepository.lock(chatRoomId);
        ChatRoom chatRoom = chatRoomRepository
                .findById(chatRoomId)
                .orElseThrow(() -> new ResourceNotFoundException(CHAT_ROOM_RESOURCE_NAME, "id", chatRoomId));
        if (!(chatRoom instanceof CommunityChatRoom)) {
            throw new IllegalArgumentException(
                    "Chat room " + chatRoomId + " is not a league or casual-group room; membership sync not allowed");
        }
        return chatRoom;
    }

    private void publishMemberAdded(Long chatRoomId, ChatRoomMember member) {
        chatEventPublisher.publishAfterCommit(new ChatRoomMemberAddedEvent(chatRoomId, member));
        publishMemberSystemMessage(chatRoomId, member.getUser().getId(), SystemChatMessageType.MEMBER_JOINED);
    }

    private void publishMemberRemoved(Long chatRoomId, Long userId) {
        chatEventPublisher.publishAfterCommit(new ChatRoomMemberRemovedEvent(chatRoomId, userId));
        publishMemberSystemMessage(chatRoomId, userId, SystemChatMessageType.MEMBER_LEFT);
    }

    private void publishMemberSystemMessage(Long chatRoomId, Long userId, SystemChatMessageType type) {
        SystemChatMessage savedSystemMessage =
                chatMessageRepository.save(createMemberSystemMessage(chatRoomId, userId, type));
        chatMessageRepository.setDates(
                savedSystemMessage.getId(), chatRoomRepository.nextMessageDate(chatRoomId, savedSystemMessage.getId()));
        chatEventPublisher.publishAfterCommit(new ChatMessageSentEvent(chatRoomId, savedSystemMessage.getId()));
    }

    private void requireMayChatWith(Set<Long> userIds, PlaygroundPrincipal principal) {
        if (!userActions.mayMessage(principal.id(), userIds).containsAll(userIds)) {
            throw new WrongStateException();
        }
    }

    private ChatRoomMember createChatRoomMember(ChatRoom chatRoom, ChatRoomRole role, Long userId) {
        ChatRoomMember chatRoomMember = new ChatRoomMember();
        chatRoomMember.setChatRoom(chatRoom);
        chatRoomMember.setUser(playgroundUserRepository.getReferenceById(userId));
        chatRoomMember.setRole(role);
        return chatRoomMemberRepository.save(chatRoomMember);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoomMember> getChatRoomMembers(
            Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(chatRoomId, principal.id())) {
            throw new AccessDeniedException(
                    "User cannot " + PlaygroundResourceAction.READ + " on " + CHAT_ROOM_RESOURCE_NAME);
        }
        return chatRoomMemberRepository.findByChatRoom_Id(
                chatRoomId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public List<ChatRoomMember> addChatRoomMembers(Long chatRoomId, Set<Long> userIds, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);
        chatActions.lockAndRequire(ChatQuestion.ofChat(chatRoomId, ChatAction.ADD_MEMBER), principal);

        List<ChatRoomMember> members =
                new ArrayList<>(chatRoomMemberRepository.findByChatRoom_IdAndUser_IdIn(chatRoomId, userIds));
        Set<Long> newcomers = new HashSet<>(userIds);
        members.forEach(member -> newcomers.remove(member.getUser().getId()));
        requireMayChatWith(newcomers, principal);

        for (Long userId : newcomers) {
            ChatRoomMember member = createChatRoomMember(chatRoom, ChatRoomRole.MEMBER, userId);
            publishMemberAdded(chatRoomId, member);
            members.add(member);
            log.debug("Member {} added to chat room {}", userId, chatRoomId);
        }
        return members;
    }

    @Override
    @Transactional
    public void removeChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal) {
        getChatRoomStrict(chatRoomId, principal);
        LockedMembers locked = chatActions.lockAndRequire(
                ChatQuestion.ofMember(chatRoomId, userId, ChatMemberAction.REMOVE), principal);

        chatRoomMemberRepository.deleteById(locked.member().getId());
        publishMemberRemoved(chatRoomId, userId);

        log.debug("Member {} removed from chat room {}", userId, chatRoomId);
    }

    @Override
    @Transactional
    public ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (!(chatRoom instanceof GroupChatRoom)) {
            throw new WrongStateException();
        }

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.UPDATE, principal);

        chatRoom.setName(name);
        return chatRoomRepository.save(chatRoom);
    }

    @Override
    @Transactional
    public UpdateChatRoomMemberRoleResult updateChatRoomMemberRole(
            Long chatRoomId, Long userId, ChatRoomRole newRole, PlaygroundPrincipal principal) {
        getChatRoomStrict(chatRoomId, principal);
        LockedMembers locked = chatActions.lockAndRequire(
                ChatQuestion.ofMember(chatRoomId, userId, ChatMemberAction.CHANGE_ROLE), principal);
        ChatRoomMember target = locked.member();

        if (target.getRole() == newRole) {
            return new UpdateChatRoomMemberRoleResult(target, null);
        }

        ChatRoomMember previousOwner = null;

        if (newRole == ChatRoomRole.OWNER) {
            locked.caller().setRole(ChatRoomRole.MEMBER);
            previousOwner = chatRoomMemberRepository.save(locked.caller());
        }

        target.setRole(newRole);
        ChatRoomMember savedTarget = chatRoomMemberRepository.save(target);

        return new UpdateChatRoomMemberRoleResult(savedTarget, previousOwner);
    }

    @Override
    @Transactional
    public void leaveChatRoom(Long chatRoomId, PlaygroundPrincipal principal) {
        getChatRoomStrict(chatRoomId, principal);
        LockedMembers locked = chatActions.lockAndRequire(ChatQuestion.ofChat(chatRoomId, ChatAction.LEAVE), principal);

        chatRoomMemberRepository.deleteById(locked.caller().getId());
        publishMemberRemoved(chatRoomId, principal.id());
    }

    @Override
    @Transactional
    public void readChatRoom(Long chatRoomId, Long messageId, PlaygroundPrincipal principal) {
        if (chatRoomMemberRepository.readUpTo(chatRoomId, messageId, principal.id()) > 0) {
            chatEventPublisher.publishAfterCommit(new ChatRoomReadEvent(chatRoomId, principal.id()));
        } else if (!chatMessageRepository.existsByIdAndRoom_IdAndRoom_Members_User_Id(
                messageId, chatRoomId, principal.id())) {
            throw new ResourceNotFoundException("chat-message", "id", messageId);
        }
    }

    private Optional<DirectMessageChatRoom> findDirectMessageBetweenUsers(Long userId1, Long userId2) {
        var s = Scrollable.unbounded();
        return directMessageChatRoomRepository
                .findByMembers_User_Id(userId1, s.position(), s.limit(), s.sort())
                .stream()
                .filter(chatRoom -> chatRoom.getMembers().stream()
                        .anyMatch(member -> member.getUser().getId().equals(userId2)))
                .findFirst();
    }

    private SystemChatMessage createMemberSystemMessage(Long chatRoomId, Long userId, SystemChatMessageType type) {
        SystemChatMessage systemMessage = new SystemChatMessage();
        systemMessage.setRoom(chatRoomRepository.getReferenceById(chatRoomId));
        systemMessage.setSystemMessageType(type);
        systemMessage.setMetadata(Map.of("memberId", userId));
        return systemMessage;
    }
}
