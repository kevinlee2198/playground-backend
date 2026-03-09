package com.wilton.playground.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public class ChatMessageServiceImplTest {

    private ChatMessageService chatMessageService;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private ChatEventPublisher chatEventPublisher;

    @Mock
    private PermissionService permissionService;

    @Mock
    private ResourceService resourceService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        chatMessageService = new ChatMessageServiceImpl(
                chatMessageRepository,
                chatRoomRepository,
                chatRoomMemberRepository,
                playgroundUserRepository,
                chatEventPublisher,
                permissionService,
                resourceService,
                blockedUserContext);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    // -------------------------------------------------------------------------
    // sendChatMessage
    // -------------------------------------------------------------------------

    @Nested
    class SendChatMessage {

        @Test
        void memberSendsMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            TextChatMessage savedMsg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(any(TextChatMessage.class))).thenReturn(savedMsg);
            when(playgroundUserRepository.getReferenceById("sender-user")).thenReturn(createUser("sender-user"));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
            request.setChatRoomId(1L);
            request.setMessage("Hello!");

            assertNotNull(chatMessageService.sendChatMessage(request, createPrincipal("sender-user")));
        }

        @Test
        void nonMemberTriesToSend_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.SEND);

            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
            request.setChatRoomId(1L);
            request.setMessage("Hello!");

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.sendChatMessage(request, createPrincipal("non-member")));

            verify(chatMessageRepository, never()).save(any());
        }
    }

    // -------------------------------------------------------------------------
    // updateChatMessage
    // -------------------------------------------------------------------------

    @Nested
    class UpdateChatMessage {

        @Test
        void senderUpdatesOwnMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            UpdateTextChatMessageRequest request = new UpdateTextChatMessageRequest();
            request.setId(100L);
            request.setMessage("Updated content");

            assertNotNull(chatMessageService.updateChatMessage(request, createPrincipal("sender-user")));
        }

        @Test
        void otherMemberTriesToUpdateMessage_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, "other-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateTextChatMessageRequest request = new UpdateTextChatMessageRequest();
            request.setId(100L);
            request.setMessage("Hacked content");

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.updateChatMessage(request, createPrincipal("other-user")));

            verify(chatMessageRepository, never()).save(any());
        }
    }

    // -------------------------------------------------------------------------
    // deleteMessage
    // -------------------------------------------------------------------------

    @Nested
    class DeleteMessage {

        @Test
        void senderDeletesOwnMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, createPrincipal("sender-user")));
        }

        @Test
        void ownerDeletesMemberMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, createPrincipal("owner-user")));
        }

        @Test
        void adminDeletesMemberMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, adminMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, createPrincipal("admin-user")));
        }

        @Test
        void memberTriesToDeleteAnotherMembersMessage_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, "sender-user", ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, "other-user", ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.deleteMessage(100L, createPrincipal("other-user")));

            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void adminDeletesOwnerMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            TextChatMessage msg = createTextMessage(100L, "owner-user", chatRoom);

            when(chatMessageRepository.findById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, createPrincipal("admin-user")));
        }
    }

    // -------------------------------------------------------------------------
    // getMessages
    // -------------------------------------------------------------------------

    @Nested
    class GetMessages {

        @Test
        void roomMemberReadsMessages_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember readerMember = createMember(30L, "reader-user", ChatRoomRole.MEMBER);
            Window<com.wilton.playground.notification.domain.ChatMessage> window =
                    Window.from(List.of(), i -> ScrollPosition.offset(), false);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, readerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.findByRoomId(
                            any(Long.class), any(ScrollPosition.class), any(Limit.class), any(Sort.class)))
                    .thenReturn(window);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            assertNotNull(chatMessageService.getMessages(1L, scrollable, createPrincipal("reader-user")));
        }

        @Test
        void nonMemberTriesToRead_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.READ);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.getMessages(1L, scrollable, createPrincipal("non-member")));
        }
    }

    // -------------------------------------------------------------------------
    // getChatMessages (PlanResources)
    // -------------------------------------------------------------------------

    @Nested
    class GetChatMessages {

        @Test
        void alwaysAllowed_returnsChatMessagesFromRepository() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            TextChatMessage msg = createTextMessage(100L, "sender-user", chatRoom);
            Window<ChatMessage> expectedWindow = Window.from(List.of(msg), i -> ScrollPosition.offset(), false);
            when(chatMessageRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            Window<ChatMessage> result =
                    chatMessageService.getChatMessages(Set.of(100L), scrollable, createPrincipal("user1"));

            assertNotNull(result);
            assertTrue(result.getContent().size() == 1);
            verify(chatMessageRepository).findBy(any(Specification.class), any());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            Window<ChatMessage> result =
                    chatMessageService.getChatMessages(Set.of(100L), scrollable, createPrincipal("user1"));

            assertTrue(result.getContent().isEmpty());
            verify(chatMessageRepository, never()).findBy(any(Specification.class), any());
        }

        @Test
        void conditional_combinesSpecificationAndQueriesRepository() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.chat_room_member_ids")
                            .build();
            Engine.PlanResourcesFilter.Expression.Operand valueOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setValue(Value.newBuilder().setStringValue("user1").build())
                            .build();
            Engine.PlanResourcesFilter.Expression eqExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("eq")
                    .addOperands(variableOp)
                    .addOperands(valueOp)
                    .build();
            Engine.PlanResourcesFilter.Expression.Operand condition =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setExpression(eqExpr)
                            .build();

            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(false);
            when(plan.getCondition()).thenReturn(Optional.of(condition));
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            Window<ChatMessage> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatMessageRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            chatMessageService.getChatMessages(Set.of(100L), scrollable, createPrincipal("user1"));

            verify(chatMessageRepository).findBy(any(Specification.class), any());
        }
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private GroupChatRoom createGroupChatRoom(Long id) {
        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(id);
        chatRoom.setName("Test Group");
        return chatRoom;
    }

    private ChatRoomMember createMember(Long id, String userId, ChatRoomRole role) {
        PlaygroundUser user = createUser(userId);
        ChatRoomMember member = new ChatRoomMember();
        member.setId(id);
        member.setUser(user);
        member.setRole(role);
        return member;
    }

    private PlaygroundUser createUser(String userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private TextChatMessage createTextMessage(Long id, String createdBy, ChatRoom chatRoom) {
        TextChatMessage msg = new TextChatMessage();
        msg.setId(id);
        msg.setCreatedBy(createdBy);
        msg.setRoom(chatRoom);
        msg.setContent("Hello!");
        return msg;
    }

    /**
     * Stubs all permission checks to allow any action.
     */
    private void stubPermissionAlwaysAllowed() {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource req = invocation.getArgument(1);
                    Map<PlaygroundResourceAction, Boolean> result = new HashMap<>();
                    for (PlaygroundResourceAction a : req.getResourceActions()) {
                        result.put(a, true);
                    }
                    return result;
                });
    }

    /**
     * Stubs permission checks to deny the specified action and allow READ.
     */
    private void stubPermissionDenied(PlaygroundResourceAction deniedAction) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource req = invocation.getArgument(1);
                    Map<PlaygroundResourceAction, Boolean> result = new HashMap<>();
                    for (PlaygroundResourceAction a : req.getResourceActions()) {
                        result.put(a, a != deniedAction);
                    }
                    return result;
                });
    }
}
