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
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.ChatQuestion.OfChat;
import com.wilton.playground.notification.service.ChatQuestion.OfMember;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import com.wilton.playground.user.service.UserActions;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ChatActionsImpl implements ChatActions {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final UserActions userActions;
    private final PermissionService permissionService;
    private final EntityManager entityManager;

    @Autowired
    ChatActionsImpl(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            UserActions userActions,
            PermissionService permissionService,
            EntityManager entityManager) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.userActions = userActions;
        this.permissionService = permissionService;
        this.entityManager = entityManager;
    }

    private record Chat(ChatRoom room, List<ChatRoomMember> members) {

        Kind kind() {
            return Kind.of(room);
        }

        ChatRoomRole roleOf(Long userId) {
            return members.stream()
                    .filter(member -> member.getUser().getId().equals(userId))
                    .map(ChatRoomMember::getRole)
                    .findFirst()
                    .orElse(null);
        }

        Set<Long> othersThan(Long userId) {
            return members.stream()
                    .map(member -> member.getUser().getId())
                    .filter(memberUserId -> !memberUserId.equals(userId))
                    .collect(Collectors.toSet());
        }
    }

    private record PolicyTarget(Long chatRoomId, String resourceKind) {

        static PolicyTarget of(ChatQuestion question) {
            return new PolicyTarget(
                    question.chatRoomId(), ChatRules.ruleFor(question).resourceKind());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<ChatQuestion, Boolean> can(Set<ChatQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, ChatRoom> rooms = chatRoomRepository.findAllById(chatRoomIdsOf(questions)).stream()
                .collect(Collectors.toMap(ChatRoom::getId, Function.identity()));
        Set<ChatQuestion> existing = questions.stream()
                .filter(question -> rooms.containsKey(question.chatRoomId()))
                .filter(question -> existsIn(rooms.get(question.chatRoomId()), question))
                .collect(Collectors.toSet());
        Map<Long, Chat> chats =
                chatsOf(chatRoomIdsOf(existing).stream().map(rooms::get).toList());
        Set<ChatQuestion> possible = possibleNow(existing, chats, principal);
        Set<ChatQuestion> permitted = permitted(possible, chats, principal);
        return questions.stream().collect(Collectors.toMap(Function.identity(), permitted::contains));
    }

    @Override
    @Transactional(readOnly = true)
    public void require(ChatQuestion question, PlaygroundPrincipal principal) {
        Chat chat = chatOf(question);
        requirePermitted(question, chat, principal);
        requirePossibleNow(question, chat, principal);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedMembers lockAndRequire(ChatQuestion question, PlaygroundPrincipal principal) {
        Chat chat = chatOf(question);
        requirePermitted(question, chat, principal);
        ChatRoomRole permittedRole = chat.roleOf(principal.id());

        Long chatRoomId = question.chatRoomId();
        chatRoomRepository.lock(chatRoomId);
        ChatRoomMember caller = currentMember(chatRoomId, principal.id());
        ChatRoomMember member =
                switch (question) {
                    case OfChat _ -> null;
                    case OfMember ofMember -> currentMember(chatRoomId, ofMember.memberUserId());
                };
        if (!isLeave(question) && caller.getRole() != permittedRole) {
            throw new WrongStateException();
        }
        List<ChatRoomMember> current = member == null ? List.of(caller) : List.of(caller, member);
        requirePossibleNow(question, new Chat(chat.room(), current), principal);
        return new LockedMembers(caller, member);
    }

    private static Set<Long> chatRoomIdsOf(Set<ChatQuestion> questions) {
        return questions.stream().map(ChatQuestion::chatRoomId).collect(Collectors.toSet());
    }

    private static boolean isLeave(ChatQuestion question) {
        return question instanceof OfChat ofChat && ofChat.action() == ChatAction.LEAVE;
    }

    private static boolean existsIn(ChatRoom room, ChatQuestion question) {
        return ChatRules.ruleFor(question).kinds().contains(Kind.of(room));
    }

    private Chat chatOf(ChatQuestion question) {
        ChatRoom room = chatRoomRepository
                .findById(question.chatRoomId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", question.chatRoomId()));
        if (!existsIn(room, question)) {
            throw new WrongStateException();
        }
        return chatsOf(List.of(room)).get(room.getId());
    }

    private Map<Long, Chat> chatsOf(List<ChatRoom> rooms) {
        if (rooms.isEmpty()) {
            return Map.of();
        }
        Set<Long> chatRoomIds = rooms.stream().map(ChatRoom::getId).collect(Collectors.toSet());
        Map<Long, List<ChatRoomMember>> members = chatRoomMemberRepository.findByChatRoom_IdIn(chatRoomIds).stream()
                .collect(Collectors.groupingBy(member -> member.getChatRoom().getId()));
        return rooms.stream()
                .collect(Collectors.toMap(
                        ChatRoom::getId, room -> new Chat(room, members.getOrDefault(room.getId(), List.of()))));
    }

    private ChatRoomMember currentMember(Long chatRoomId, Long userId) {
        ChatRoomMember member = chatRoomMemberRepository
                .findByChatRoom_IdAndUser_Id(chatRoomId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room-member", "userId", userId));
        entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);
        return member;
    }

    private void requirePermitted(ChatQuestion question, Chat chat, PlaygroundPrincipal principal) {
        if (permitted(Set.of(question), Map.of(question.chatRoomId(), chat), principal)
                .isEmpty()) {
            throw new AccessDeniedException("The caller may not do this in the chat");
        }
    }

    private void requirePossibleNow(ChatQuestion question, Chat chat, PlaygroundPrincipal principal) {
        if (possibleNow(Set.of(question), Map.of(question.chatRoomId(), chat), principal)
                .isEmpty()) {
            throw new WrongStateException();
        }
    }

    private Set<ChatQuestion> permitted(
            Set<ChatQuestion> questions, Map<Long, Chat> chats, PlaygroundPrincipal principal) {
        if (questions.isEmpty()) {
            return Set.of();
        }
        Map<PolicyTarget, PermissionActionsOnResource> requests = new HashMap<>();
        questions.stream()
                .collect(Collectors.groupingBy(PolicyTarget::of))
                .forEach((target, about) ->
                        requests.put(target, requestOf(target, chats.get(target.chatRoomId()), about)));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal), List.copyOf(requests.values()));
        return questions.stream()
                .filter(question -> isPermitted(question, requests.get(PolicyTarget.of(question)), answers))
                .collect(Collectors.toSet());
    }

    private static PermissionActionsOnResource requestOf(PolicyTarget target, Chat chat, List<ChatQuestion> questions) {
        PermissionResource resource = PermissionResource.builder()
                .kind(target.resourceKind())
                .id(target.chatRoomId().toString())
                .attributes(ResourceAttributeEnrichers.chatRoomMemberList(
                                chat.members(), m -> m.getUser().getId(), ChatRoomMember::getRole)
                        .enrich())
                .build();
        Set<PlaygroundResourceAction> policyActions = questions.stream()
                .flatMap(question -> ChatRules.ruleFor(question).policyActions().stream())
                .collect(Collectors.toSet());
        return new PermissionActionsOnResource(resource, policyActions);
    }

    private static boolean isPermitted(
            ChatQuestion question,
            PermissionActionsOnResource request,
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers) {
        Map<PlaygroundResourceAction, Boolean> answer = answers.getOrDefault(request.getResource(), Map.of());
        return ChatRules.ruleFor(question).policyActions().stream()
                .allMatch(action -> answer.getOrDefault(action, false));
    }

    private Set<ChatQuestion> possibleNow(
            Set<ChatQuestion> questions, Map<Long, Chat> chats, PlaygroundPrincipal principal) {
        Set<Long> mayChatWith = mayChatWith(chats.values(), principal.id());
        return questions.stream()
                .filter(question -> ChatRules.ruleFor(question)
                        .possibleNow()
                        .test(stateOf(question, chats.get(question.chatRoomId()), mayChatWith, principal.id())))
                .collect(Collectors.toSet());
    }

    private Set<Long> mayChatWith(Collection<Chat> chats, Long viewerId) {
        Set<Long> others = chats.stream()
                .filter(chat -> chat.kind() == Kind.DIRECT)
                .flatMap(chat -> chat.othersThan(viewerId).stream())
                .collect(Collectors.toSet());
        return userActions.mayMessage(viewerId, others);
    }

    private static ChatState stateOf(ChatQuestion question, Chat chat, Set<Long> mayChatWith, Long viewerId) {
        return new ChatState(
                chat.kind(),
                chat.room().getReadOnlyAt() != null,
                chat.kind() == Kind.DIRECT && chat.othersThan(viewerId).stream().anyMatch(mayChatWith::contains),
                chat.roleOf(viewerId),
                switch (question) {
                    case OfChat _ -> null;
                    case OfMember ofMember -> chat.roleOf(ofMember.memberUserId());
                });
    }
}
