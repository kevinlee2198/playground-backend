package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessageType;
import com.wilton.playground.notification.exception.DirectMessageNotAllowedException;
import com.wilton.playground.notification.exception.InvalidRoleTransitionException;
import com.wilton.playground.notification.exception.ManagedChatRoomException;
import com.wilton.playground.notification.exception.OwnerCannotLeaveException;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.DirectMessageChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.ChatRoomCapabilities;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
public class ChatRoomServiceImpl implements ChatRoomService {
    private static final Logger log = LoggerFactory.getLogger(ChatRoomServiceImpl.class);

    private final ChatRoomRepository chatRoomRepository;
    private final DirectMessageChatRoomRepository directMessageChatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final FollowService followService;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;

    private static final String CHAT_ROOM_RESOURCE_NAME = "chat-room";

    /** League / casual-group (and DM) members can send but never manage: membership is owned elsewhere. */
    private static final ChatRoomCapabilities SEND_ONLY =
            new ChatRoomCapabilities(true, false, false, false, false, false);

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
    public ChatRoomServiceImpl(
            ChatRoomRepository chatRoomRepository,
            DirectMessageChatRoomRepository directMessageChatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ChatMessageRepository chatMessageRepository,
            PlaygroundUserRepository playgroundUserRepository,
            FollowService followService,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService) {
        this.chatRoomRepository = chatRoomRepository;
        this.directMessageChatRoomRepository = directMessageChatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.followService = followService;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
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
        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.READ, principal);
        return chatRoom;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ChatRoom> findRoomsWhereMember(Set<Long> chatRoomIds, Long userId) {
        if (userId == null || SecurityConstants.ANONYMOUS_USER_ID.equals(userId) || chatRoomIds.isEmpty()) {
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
    public Map<Long, ChatRoomCapabilities> capabilitiesFor(
            Collection<Long> chatRoomIds, PlaygroundPrincipal principal) {
        Set<Long> ids = new LinkedHashSet<>(chatRoomIds);
        Map<Long, ChatRoomCapabilities> result = new HashMap<>();
        for (Long id : ids) {
            result.put(id, ChatRoomCapabilities.NONE);
        }
        if (principal == null || ids.isEmpty()) {
            return result;
        }
        Long viewerId = principal.id();

        // Rooms load first so the concrete subtype is in the session before any member's lazy chatRoom
        // reference could shadow it with a proxy (the instanceof checks below depend on the subtype).
        Map<Long, ChatRoom> rooms = new HashMap<>();
        for (ChatRoom room : chatRoomRepository.findAllById(ids)) {
            rooms.put(room.getId(), room);
        }
        Map<Long, List<ChatRoomMember>> membersByRoom = new HashMap<>();
        for (ChatRoomMember member : chatRoomMemberRepository.findByChatRoom_IdIn(ids)) {
            membersByRoom
                    .computeIfAbsent(member.getChatRoom().getId(), _ -> new ArrayList<>())
                    .add(member);
        }

        Map<Long, Long> otherUserByDmRoom = new HashMap<>();
        Map<Long, ChatRoomRole> viewerRoleByManageableRoom = new HashMap<>();
        Map<Long, PermissionResource> resourceByManageableRoom = new HashMap<>();
        List<PermissionActionsOnResource> requests = new ArrayList<>();
        for (ChatRoom room : rooms.values()) {
            List<ChatRoomMember> members = membersByRoom.getOrDefault(room.getId(), List.of());
            ChatRoomRole viewerRole = null;
            Long otherUserId = null;
            for (ChatRoomMember member : members) {
                Long memberUserId = member.getUser().getId();
                if (memberUserId.equals(viewerId)) {
                    viewerRole = member.getRole();
                } else if (otherUserId == null) {
                    otherUserId = memberUserId;
                }
            }
            if (viewerRole == null) {
                continue;
            }
            if (room instanceof DirectMessageChatRoom) {
                if (otherUserId != null) {
                    otherUserByDmRoom.put(room.getId(), otherUserId);
                }
            } else if (isAggregateChatRoom(room)) {
                result.put(room.getId(), SEND_ONLY);
            } else {
                PermissionResource resource = PermissionResource.builder()
                        .kind(CHAT_ROOM_RESOURCE_NAME)
                        .id(room.getId().toString())
                        .attributes(ResourceAttributeEnrichers.chatRoomMemberList(
                                        members, m -> m.getUser().getId(), ChatRoomMember::getRole)
                                .enrich())
                        .build();
                viewerRoleByManageableRoom.put(room.getId(), viewerRole);
                resourceByManageableRoom.put(room.getId(), resource);
                requests.add(new PermissionActionsOnResource(
                        resource,
                        PlaygroundResourceAction.ADD,
                        PlaygroundResourceAction.REMOVE,
                        PlaygroundResourceAction.UPDATE,
                        PlaygroundResourceAction.LEAVE,
                        PlaygroundResourceAction.PROMOTE));
            }
        }

        if (!otherUserByDmRoom.isEmpty()) {
            Set<Long> otherUserIds = new HashSet<>(otherUserByDmRoom.values());
            Set<Long> viewerFollows = followService.filterFollowing(viewerId, otherUserIds);
            Set<Long> followsViewer = followService.filterFollowers(viewerId, otherUserIds);
            for (Map.Entry<Long, Long> dm : otherUserByDmRoom.entrySet()) {
                if (viewerFollows.contains(dm.getValue()) && followsViewer.contains(dm.getValue())) {
                    result.put(dm.getKey(), SEND_ONLY);
                }
            }
        }

        if (!requests.isEmpty()) {
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed = permissionService.hasPermission(
                    SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal), requests);
            for (Map.Entry<Long, PermissionResource> entry : resourceByManageableRoom.entrySet()) {
                Map<PlaygroundResourceAction, Boolean> byAction = allowed.getOrDefault(entry.getValue(), Map.of());
                boolean isOwner = viewerRoleByManageableRoom.get(entry.getKey()) == ChatRoomRole.OWNER;
                result.put(
                        entry.getKey(),
                        new ChatRoomCapabilities(
                                true,
                                Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.ADD)),
                                Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.REMOVE)),
                                Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.UPDATE)),
                                Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.LEAVE)) && !isOwner,
                                Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.PROMOTE))));
            }
        }
        for (ChatRoom room : rooms.values()) {
            ChatRoomCapabilities c = result.get(room.getId());
            if (room.getReadOnlyAt() != null && c.sendMessage()) {
                result.put(
                        room.getId(),
                        new ChatRoomCapabilities(
                                false, c.addMember(), c.removeMember(), c.rename(), c.leave(), c.updateMemberRole()));
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoom> getChatRooms(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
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

        // Check that neither user has blocked the other
        if (followService.isEitherUserBlocked(principal.id(), otherUserId)) {
            throw new AccessDeniedException("Cannot create direct message: one of the users has blocked the other");
        }

        // Idempotent: return existing DM if one exists (regardless of follow state — FR-3.3)
        Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
        if (existingDm.isPresent()) {
            return existingDm.get();
        }

        // Only for new DM creation: require mutual follows
        if (!followService.areMutualFollows(principal.id(), otherUserId)) {
            throw new MutualFollowRequiredException("Both users must follow each other to start a conversation");
        }

        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        DirectMessageChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, otherUserId);
        log.debug("DM room created with user {}", otherUserId);
        return savedChatRoom;
    }

    @Override
    @Transactional
    public GroupChatRoom createGroupChat(CreateGroupChatRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

        Set<Long> usersToAdd = filterUsersFromCreateChatRoomRequest(request.getMembers(), principal);
        if (usersToAdd.isEmpty()) {
            throw new IllegalArgumentException("Cannot create empty chat room");
        }

        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setName(request.getName());
        GroupChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

        createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
        usersToAdd.forEach(member -> createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, member));
        log.debug("Group chat room created");
        return savedChatRoom;
    }

    @Override
    @Transactional
    public LeagueChatRoom createLeagueChatRoom(Long leagueId, Long creatorUserId) {
        LeagueChatRoom chatRoom = new LeagueChatRoom();
        chatRoom.setLeagueId(leagueId);
        // chk_group_chat_has_name requires name IS NOT NULL for non-DM rooms. The leagues module
        // doesn't (yet) expose per-aggregate chat-room naming, so we seed a stable placeholder that
        // the UI can override once a rename surface is added.
        chatRoom.setName("League " + leagueId);
        LeagueChatRoom saved = chatRoomRepository.save(chatRoom);
        createChatRoomMember(saved, ChatRoomRole.ADMIN, creatorUserId);
        log.debug("League chat room created for league {}", leagueId);
        return saved;
    }

    @Override
    @Transactional
    public CasualGroupChatRoom createCasualGroupChatRoom(Long groupId, Long creatorUserId) {
        CasualGroupChatRoom chatRoom = new CasualGroupChatRoom();
        chatRoom.setGroupId(groupId);
        // chk_group_chat_has_name requires name IS NOT NULL for non-DM rooms. Same stable
        // placeholder approach as createLeagueChatRoom until a rename surface exists.
        chatRoom.setName("Group " + groupId);
        CasualGroupChatRoom saved = chatRoomRepository.save(chatRoom);
        createChatRoomMember(saved, ChatRoomRole.ADMIN, creatorUserId);
        log.debug("Casual group chat room created for group {}", groupId);
        return saved;
    }

    @Override
    @Transactional
    public ChatRoomMember syncMember(Long chatRoomId, Long userId, ChatRoomRole role) {
        ChatRoom chatRoom = requireAggregateChatRoom(chatRoomId);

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
        publishMemberChange(chatRoomId, userId, SystemChatMessageType.MEMBER_JOINED, chatRoomMember.getCreatedDate());
        log.debug("Synced member {} added to chat room {} as {}", userId, chatRoomId, role);
        return chatRoomMember;
    }

    @Override
    @Transactional
    public void removeSyncedMember(Long chatRoomId, Long userId) {
        requireAggregateChatRoom(chatRoomId);

        Optional<ChatRoomMember> existing = chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(chatRoomId, userId);
        if (existing.isEmpty()) {
            return;
        }

        chatRoomMemberRepository.deleteById(existing.get().getId());
        publishMemberChange(chatRoomId, userId, SystemChatMessageType.MEMBER_LEFT, Instant.now());
        log.debug("Synced member {} removed from chat room {}", userId, chatRoomId);
    }

    @Override
    @Transactional
    public void markReadOnly(Long chatRoomId) {
        requireAggregateChatRoom(chatRoomId);
        // Idempotent: the first timestamp wins. Targeted update so lastModifiedDate is not bumped.
        chatRoomRepository.markReadOnly(chatRoomId, Instant.now());
        log.debug("Chat room {} marked read-only", chatRoomId);
    }

    /** Sync is only defined for rooms that mirror a league / casual-group membership. */
    private ChatRoom requireAggregateChatRoom(Long chatRoomId) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(chatRoomId)
                .orElseThrow(() -> new ResourceNotFoundException(CHAT_ROOM_RESOURCE_NAME, "id", chatRoomId));
        if (!(chatRoom instanceof LeagueChatRoom) && !(chatRoom instanceof CasualGroupChatRoom)) {
            throw new IllegalArgumentException(
                    "Chat room " + chatRoomId + " is not a league or casual-group room; membership sync not allowed");
        }
        return chatRoom;
    }

    private static boolean isAggregateChatRoom(ChatRoom chatRoom) {
        return chatRoom instanceof LeagueChatRoom || chatRoom instanceof CasualGroupChatRoom;
    }

    /** League / casual-group rooms mirror their aggregate's membership; users cannot change it by hand. */
    private void requireNotAggregate(ChatRoom chatRoom) {
        if (isAggregateChatRoom(chatRoom)) {
            throw new ManagedChatRoomException(
                    "Members of this chat room are managed automatically and cannot be changed manually");
        }
    }

    /** Saves the MEMBER_JOINED / MEMBER_LEFT system message and publishes the member + message events after commit. */
    private void publishMemberChange(
            Long chatRoomId, Long userId, SystemChatMessageType type, Instant memberEventDate) {
        SystemChatMessage savedSystemMessage =
                chatMessageRepository.save(createMemberSystemMessage(chatRoomId, userId, type));

        if (type == SystemChatMessageType.MEMBER_JOINED) {
            ChatRoomMemberAddedEvent memberEvent = new ChatRoomMemberAddedEvent();
            memberEvent.setChatRoomId(chatRoomId);
            memberEvent.setCreatedDate(memberEventDate);
            chatEventPublisher.publishAfterCommit(memberEvent);
        } else {
            ChatRoomMemberRemovedEvent memberEvent = new ChatRoomMemberRemovedEvent();
            memberEvent.setChatRoomId(chatRoomId);
            memberEvent.setCreatedDate(memberEventDate);
            memberEvent.setUserId(userId);
            chatEventPublisher.publishAfterCommit(memberEvent);
        }

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(messageEvent);
    }

    private Set<Long> filterUsersFromCreateChatRoomRequest(Set<Long> members, PlaygroundPrincipal principal) {
        return members.stream()
                .filter(userId -> !principal.id().equals(userId))
                .filter(userId -> !followService.isEitherUserBlocked(principal.id(), userId))
                .collect(Collectors.toSet());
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
            Set<Long> memberIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.findAllByIdIn(
                memberIds, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatRoomMember> getChatRoomMembers(
            Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return chatRoomMemberRepository.findByChatRoom_Id(
                chatRoomId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public ChatRoomMember addChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException("Cannot add members to a direct message chat room");
        }
        requireNotAggregate(chatRoom);

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.ADD, principal);

        if (!followService.areMutualFollows(principal.id(), userId)) {
            throw new MutualFollowRequiredException("Both users must follow each other to add a member to a chat room");
        }

        Optional<ChatRoomMember> chatRoomMemberOpt =
                chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(chatRoomId, userId);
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
        chatEventPublisher.publishAfterCommit(memberEvent);

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(messageEvent);

        log.debug("Member {} added to chat room {}", userId, chatRoomId);
        return chatRoomMember;
    }

    @Override
    @Transactional
    public Optional<ChatRoomMember> removeChatRoomMember(Long chatRoomId, Long userId, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException("Cannot remove members from a direct message chat room");
        }
        requireNotAggregate(chatRoom);

        // Step 1: Cerbos check - is the principal an Owner or Admin of the room?
        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.REMOVE, principal);

        ChatRoomMember targetMember = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));

        // Step 2: Admin-on-Admin / Admin-on-Owner guard
        // If the principal is not the Owner, they are an Admin.
        // Admins cannot remove other Admins or the Owner.
        ChatRoomMember principalMember = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, principal.id())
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
        chatEventPublisher.publishAfterCommit(memberEvent);

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(messageEvent);

        log.debug("Member {} removed from chat room {}", userId, chatRoomId);
        return Optional.of(targetMember);
    }

    @Override
    @Transactional
    public ChatRoom renameChatRoom(Long chatRoomId, String name, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException("Cannot rename a direct message chat room");
        }
        requireNotAggregate(chatRoom);

        checkChatRoomPermission(chatRoom, PlaygroundResourceAction.UPDATE, principal);

        chatRoom.setName(name);
        return chatRoomRepository.save(chatRoom);
    }

    @Override
    @Transactional
    public UpdateChatRoomMemberRoleResult updateChatRoomMemberRole(
            Long chatRoomId, Long userId, ChatRoomRole newRole, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = getChatRoomStrict(chatRoomId, principal);

        if (chatRoom instanceof DirectMessageChatRoom) {
            throw new DirectMessageNotAllowedException(
                    "Role management is not applicable to direct message chat rooms");
        }
        requireNotAggregate(chatRoom);

        ChatRoomMember target = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, userId)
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
                    .findByChatRoom_IdAndUser_Id(chatRoomId, principal.id())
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
        requireNotAggregate(chatRoom);

        ChatRoomMember member = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, principal.id())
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
        chatEventPublisher.publishAfterCommit(memberEvent);

        ChatMessageSentEvent messageEvent = new ChatMessageSentEvent();
        messageEvent.setChatRoomId(chatRoomId);
        messageEvent.setChatMessageId(savedSystemMessage.getId());
        messageEvent.setCreatedDate(savedSystemMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(messageEvent);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DirectMessageChatRoom> getDirectMessageChatRoom(Long otherUserId, PlaygroundPrincipal principal) {
        return findDirectMessageBetweenUsers(principal.id(), otherUserId);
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
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("memberId", userId);
        systemMessage.setMetadata(metadata);
        return systemMessage;
    }
}
