package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.impl.ChatRules.ChatRule;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import com.wilton.playground.user.service.FollowService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ChatActionsImpl implements ChatActions {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final FollowService followService;
    private final PermissionService permissionService;
    private final EntityManager entityManager;

    @Autowired
    ChatActionsImpl(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            FollowService followService,
            PermissionService permissionService,
            EntityManager entityManager) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.followService = followService;
        this.permissionService = permissionService;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean can(ChatQuestion question, PlaygroundPrincipal principal) {
        Optional<ChatRoom> room = chatRoomRepository.findById(question.chatRoomId());
        if (room.isEmpty() || !existsIn(room.get(), question)) {
            return false;
        }
        List<ChatRoomMember> members = membersOf(question);
        return isPermitted(question, members, principal) && isPossibleNow(question, room.get(), members, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public void require(ChatQuestion question, PlaygroundPrincipal principal) {
        ChatRoom room = roomOf(question);
        requireExistsIn(room, question);
        List<ChatRoomMember> members = membersOf(question);
        requirePermitted(question, members, principal);
        requirePossibleNow(question, room, members, principal);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedMembers lockAndRequire(ChatQuestion question, PlaygroundPrincipal principal) {
        ChatRoom room = roomOf(question);
        requireExistsIn(room, question);
        List<ChatRoomMember> members = membersOf(question);
        requirePermitted(question, members, principal);
        ChatRoomRole permittedRole = roleOf(principal.id(), members);

        chatRoomRepository.lock(room.getId());
        ChatRoomMember caller = currentMember(room.getId(), principal.id());
        ChatRoomMember member =
                question.memberUserId() == null ? null : currentMember(room.getId(), question.memberUserId());
        if (question.action() != Action.LEAVE && caller.getRole() != permittedRole) {
            throw new WrongStateException();
        }
        requirePossibleNow(question, room, member == null ? List.of(caller) : List.of(caller, member), principal);
        return new LockedMembers(caller, member);
    }

    private ChatRoom roomOf(ChatQuestion question) {
        return chatRoomRepository
                .findById(question.chatRoomId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", question.chatRoomId()));
    }

    private static void requireExistsIn(ChatRoom room, ChatQuestion question) {
        if (!existsIn(room, question)) {
            throw new WrongStateException();
        }
    }

    private static boolean existsIn(ChatRoom room, ChatQuestion question) {
        return ChatRules.RULES.get(question.action()).kinds().contains(Kind.of(room));
    }

    private List<ChatRoomMember> membersOf(ChatQuestion question) {
        return chatRoomMemberRepository.findByChatRoom_IdIn(Set.of(question.chatRoomId()));
    }

    private ChatRoomMember currentMember(Long chatRoomId, Long userId) {
        ChatRoomMember member = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));
        entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);
        return member;
    }

    private void requirePermitted(ChatQuestion question, List<ChatRoomMember> members, PlaygroundPrincipal principal) {
        if (!isPermitted(question, members, principal)) {
            throw new AccessDeniedException("The caller may not do this in the chat");
        }
    }

    private void requirePossibleNow(
            ChatQuestion question, ChatRoom room, List<ChatRoomMember> members, PlaygroundPrincipal principal) {
        if (!isPossibleNow(question, room, members, principal)) {
            throw new WrongStateException();
        }
    }

    private boolean isPermitted(ChatQuestion question, List<ChatRoomMember> members, PlaygroundPrincipal principal) {
        ChatRule rule = ChatRules.RULES.get(question.action());
        PermissionResource resource = PermissionResource.builder()
                .kind(rule.resourceKind())
                .id(question.chatRoomId().toString())
                .attributes(ResourceAttributeEnrichers.chatRoomMemberList(
                                members, m -> m.getUser().getId(), ChatRoomMember::getRole)
                        .enrich())
                .build();
        Map<PlaygroundResourceAction, Boolean> answer = permissionService.hasPermission(
                SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal),
                new PermissionActionsOnResource(resource, rule.policyActions()));
        return rule.policyActions().stream().allMatch(action -> answer.getOrDefault(action, false));
    }

    private boolean isPossibleNow(
            ChatQuestion question, ChatRoom room, List<ChatRoomMember> members, PlaygroundPrincipal principal) {
        Kind kind = Kind.of(room);
        ChatState state = new ChatState(
                kind,
                room.getReadOnlyAt() != null,
                kind == Kind.DIRECT && mayChatWithTheOther(principal.id(), members),
                roleOf(principal.id(), members),
                roleOf(question.memberUserId(), members));
        return ChatRules.RULES.get(question.action()).possibleNow().test(state);
    }

    private boolean mayChatWithTheOther(Long userId, List<ChatRoomMember> members) {
        return members.stream()
                .map(member -> member.getUser().getId())
                .filter(memberUserId -> !memberUserId.equals(userId))
                .anyMatch(otherUserId -> ChatRules.mayChatWith(userId, otherUserId, followService));
    }

    private static ChatRoomRole roleOf(Long userId, List<ChatRoomMember> members) {
        return members.stream()
                .filter(member -> member.getUser().getId().equals(userId))
                .map(ChatRoomMember::getRole)
                .findFirst()
                .orElse(null);
    }
}
