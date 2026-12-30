package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatMemberAction;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.UserActions;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

class ChatActionsImplTest {

    private static final Long ROOM_ID = 1L;
    private static final Long VIEWER_ID = 10L;
    private static final Long OTHER_ID = 20L;

    private final PlaygroundPrincipal viewer = TestConstants.principal(VIEWER_ID);
    private final ChatQuestion send = ChatQuestion.ofChat(ROOM_ID, ChatAction.SEND_MESSAGE);
    private final ChatQuestion add = ChatQuestion.ofChat(ROOM_ID, ChatAction.ADD_MEMBER);
    private final ChatQuestion changeRole = ChatQuestion.ofMember(ROOM_ID, OTHER_ID, ChatMemberAction.CHANGE_ROLE);

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private UserActions userActions;

    @Mock
    private PermissionService permissionService;

    @Mock
    private EntityManager entityManager;

    private ChatActions chatActions;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        chatActions = new ChatActionsImpl(
                chatRoomRepository, chatRoomMemberRepository, userActions, permissionService, entityManager);
        policyAllowsAllBut();
    }

    @Test
    void aMissingChat_isNotFoundToRequire() {
        assertThatThrownBy(() -> chatActions.require(send, viewer)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void whatTheKindOfChatNeverHas_isRefused_withoutTheMembersThePolicyOrTheLock() {
        room(new DirectMessageChatRoom());

        assertThat(can(add)).isFalse();
        assertThatThrownBy(() -> chatActions.require(add, viewer)).isInstanceOf(WrongStateException.class);
        assertThatThrownBy(() -> chatActions.lockAndRequire(add, viewer)).isInstanceOf(WrongStateException.class);

        verifyNoInteractions(chatRoomMemberRepository, permissionService);
        verify(chatRoomRepository, never()).lock(any());
    }

    @Test
    void whomThePolicyDenies_isRefused_withoutTheLock() {
        room(new GroupChatRoom());
        policyAllowsAllBut(PlaygroundResourceAction.ADD);

        assertThatThrownBy(() -> chatActions.lockAndRequire(add, viewer)).isInstanceOf(AccessDeniedException.class);

        verify(chatRoomRepository, never()).lock(any());
    }

    @Test
    void changingARole_needsEveryPolicyActionOfARoleChange() {
        room(new GroupChatRoom());

        assertThat(can(changeRole)).isTrue();

        policyAllowsAllBut(PlaygroundResourceAction.TRANSFER);
        assertThat(can(changeRole)).isFalse();
    }

    @Test
    void questionsAskedTogether_areAnsweredEachByItsOwnPolicyActions() {
        room(new GroupChatRoom());
        policyAllowsAllBut(PlaygroundResourceAction.ADD, PlaygroundResourceAction.TRANSFER);
        ChatQuestion remove = ChatQuestion.ofMember(ROOM_ID, OTHER_ID, ChatMemberAction.REMOVE);

        assertThat(chatActions.can(Set.of(send, add, changeRole, remove), viewer))
                .isEqualTo(Map.of(send, true, add, false, changeRole, false, remove, true));
    }

    @Test
    void sendingInADirectChat_needsThatTheTwoFollowEachOther() {
        room(new DirectMessageChatRoom());

        assertThat(can(send)).isFalse();
        assertThatThrownBy(() -> chatActions.require(send, viewer)).isInstanceOf(WrongStateException.class);

        when(userActions.mayMessage(VIEWER_ID, Set.of(OTHER_ID))).thenReturn(Set.of(OTHER_ID));
        assertThat(can(send)).isTrue();
        chatActions.require(send, viewer);
    }

    @Test
    void theFollow_isNotReadForSomebodyThePolicyDenies() {
        room(new DirectMessageChatRoom());
        policyAllowsAllBut(PlaygroundResourceAction.SEND);

        assertThatThrownBy(() -> chatActions.require(send, viewer)).isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(userActions);
    }

    @Test
    void aClosedChat_isDeniedToAStranger_andTheWrongStateToAMember() {
        ChatRoom closed = new GroupChatRoom();
        closed.setReadOnlyAt(Instant.now());
        room(closed);

        assertThatThrownBy(() -> chatActions.require(send, viewer)).isInstanceOf(WrongStateException.class);

        policyAllowsAllBut(PlaygroundResourceAction.SEND);
        assertThatThrownBy(() -> chatActions.require(send, viewer)).isInstanceOf(AccessDeniedException.class);
    }

    private boolean can(ChatQuestion question) {
        return chatActions.can(Set.of(question), viewer).get(question);
    }

    private void room(ChatRoom room) {
        room.setId(ROOM_ID);
        when(chatRoomRepository.findById(ROOM_ID)).thenReturn(Optional.of(room));
        when(chatRoomRepository.findAllById(Set.of(ROOM_ID))).thenReturn(List.of(room));
        when(chatRoomMemberRepository.findByChatRoom_IdIn(Set.of(ROOM_ID)))
                .thenReturn(List.of(
                        member(room, VIEWER_ID, ChatRoomRole.OWNER), member(room, OTHER_ID, ChatRoomRole.MEMBER)));
    }

    private static ChatRoomMember member(ChatRoom room, Long userId, ChatRoomRole role) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        ChatRoomMember member = new ChatRoomMember();
        member.setChatRoom(room);
        member.setUser(user);
        member.setRole(role);
        return member;
    }

    private void policyAllowsAllBut(PlaygroundResourceAction... denied) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(call -> call.<List<PermissionActionsOnResource>>getArgument(1).stream()
                        .collect(Collectors.toMap(
                                PermissionActionsOnResource::getResource,
                                asked -> asked.getResourceActions().stream()
                                        .collect(Collectors.toMap(
                                                Function.identity(),
                                                action -> !Set.of(denied).contains(action))))));
    }
}
