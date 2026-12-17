package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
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
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;

class ChatRoomServiceImplTest {

    private ChatRoomService chatRoomService;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private DirectMessageChatRoomRepository directMessageChatRoomRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private FollowService followService;

    @Mock
    private ChatEventPublisher chatEventPublisher;

    @Mock
    private PermissionService permissionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private PlanResourcesResult plan;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        chatRoomService = new ChatRoomServiceImpl(
                chatRoomRepository,
                directMessageChatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                playgroundUserRepository,
                followService,
                chatEventPublisher,
                permissionService);
    }

    @Nested
    class MarkReadOnly {

        @Test
        void aggregateRoom_isMarkedThroughTheTargetedUpdate() {
            when(chatRoomRepository.findById(5L)).thenReturn(Optional.of(new LeagueChatRoom()));

            chatRoomService.markReadOnly(5L);

            verify(chatRoomRepository).markReadOnly(eq(5L), any(Instant.class));
            verify(chatRoomRepository, never()).save(any());
        }

        @Test
        void casualGroupRoom_isMarkedThroughTheTargetedUpdate() {
            when(chatRoomRepository.findById(7L)).thenReturn(Optional.of(new CasualGroupChatRoom()));

            chatRoomService.markReadOnly(7L);

            verify(chatRoomRepository).markReadOnly(eq(7L), any(Instant.class));
        }

        @Test
        void directMessageRoom_isRejected() {
            when(chatRoomRepository.findById(6L)).thenReturn(Optional.of(new DirectMessageChatRoom()));

            assertThrows(IllegalArgumentException.class, () -> chatRoomService.markReadOnly(6L));

            verify(chatRoomRepository, never()).markReadOnly(any(), any());
        }

        @Test
        void missingRoom_isRejected() {
            when(chatRoomRepository.findById(8L)).thenReturn(Optional.empty());

            assertThrows(ResourceNotFoundException.class, () -> chatRoomService.markReadOnly(8L));

            verify(chatRoomRepository, never()).markReadOnly(any(), any());
        }
    }

    @Nested
    class RemoveChatRoomMember {

        @Test
        void ownerRemovesAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.removeChatRoomMember(1L, 20L, TestConstants.principal(10L));

            verify(chatRoomMemberRepository).deleteById(20L);
        }

        @Test
        void adminRemovesMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.removeChatRoomMember(1L, 30L, TestConstants.principal(20L));

            verify(chatRoomMemberRepository).deleteById(30L);
        }

        @Test
        void adminRemovesAdmin_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember1 = createMember(20L, 20L, ChatRoomRole.ADMIN);
            ChatRoomMember adminMember2 = createMember(21L, 21L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember1, adminMember2), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 21L)).thenReturn(Optional.of(adminMember2));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember1));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 21L, TestConstants.principal(20L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void adminRemovesOwner_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 10L, TestConstants.principal(20L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void ownerRemovesOwnerSelf_throwsIllegalArgument() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));

            assertThrows(
                    IllegalArgumentException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 10L, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void nonMemberCallsRemove_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember targetMember = createMember(20L, 20L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(targetMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 20L, TestConstants.principal(99L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void removeNonExistentMember_throwsResourceNotFoundException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 99L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 99L, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }
    }

    @Nested
    class AddChatRoomMember {

        @Test
        void ownerAddsNewMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            SystemChatMessage sysMsg = createSystemMessage(100L);
            ChatRoomMember saved = createMember(30L, 40L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(followService.areMutualFollows(10L, 40L)).thenReturn(true);
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            ChatRoomMember result = chatRoomService.addChatRoomMember(1L, 40L, TestConstants.principal(10L));

            assertNotNull(result);
            verify(chatRoomMemberRepository).save(any(ChatRoomMember.class));
        }

        @Test
        void newMember_publishesAddedEventCarryingTheMember() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember saved = createMember(30L, 40L, ChatRoomRole.MEMBER);
            saved.setCreatedDate(Instant.parse("2026-12-16T10:00:00Z"));

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(followService.areMutualFollows(10L, 40L)).thenReturn(true);
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(createSystemMessage(100L));

            chatRoomService.addChatRoomMember(1L, 40L, TestConstants.principal(10L));

            ChatRoomMemberAddedEvent event = publishedEvent(ChatRoomMemberAddedEvent.class);
            assertEquals(1L, event.getChatRoomId());
            assertEquals(30L, event.getChatRoomMemberId());
            assertEquals(40L, event.getUserId());
            assertEquals(ChatRoomRole.MEMBER, event.getRole());
            assertEquals(saved.getCreatedDate(), event.getJoinedDate());
            assertEquals(saved.getCreatedDate(), event.getCreatedDate());
        }

        @Test
        void adminAddsNewMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);
            ChatRoomMember saved = createMember(30L, 40L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(followService.areMutualFollows(20L, 40L)).thenReturn(true);
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            ChatRoomMember result = chatRoomService.addChatRoomMember(1L, 40L, TestConstants.principal(20L));

            assertNotNull(result);
        }

        @Test
        void memberTriesToAdd_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.ADD);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.addChatRoomMember(1L, 40L, TestConstants.principal(30L)));
        }

        @Test
        void addToDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.addChatRoomMember(1L, 40L, TestConstants.principal(10L)));
        }
    }

    @Nested
    class LeaveChatRoom {

        @Test
        void memberLeaves_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.leaveChatRoom(1L, TestConstants.principal(30L));

            verify(chatRoomMemberRepository).deleteById(30L);
        }

        @Test
        void adminLeaves_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.leaveChatRoom(1L, TestConstants.principal(20L));

            verify(chatRoomMemberRepository).deleteById(20L);
        }

        @Test
        void ownerTriesToLeave_throwsOwnerCannotLeaveException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));

            assertThrows(
                    OwnerCannotLeaveException.class,
                    () -> chatRoomService.leaveChatRoom(1L, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void nonMemberTriesToLeave_throwsResourceNotFoundException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 99L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.leaveChatRoom(1L, TestConstants.principal(99L)));
        }

        @Test
        void leaveFromDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.leaveChatRoom(1L, TestConstants.principal(10L)));
        }
    }

    @Nested
    class RenameChatRoom {

        @Test
        void ownerRenames_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            ChatRoom result = chatRoomService.renameChatRoom(1L, "New Name", TestConstants.principal(10L));

            assertNotNull(result);
            assertEquals("New Name", result.getName());
        }

        @Test
        void adminRenames_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            ChatRoom result = chatRoomService.renameChatRoom(1L, "Admin Name", TestConstants.principal(20L));

            assertNotNull(result);
        }

        @Test
        void memberTriesToRename_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.renameChatRoom(1L, "New Name", TestConstants.principal(30L)));
        }

        @Test
        void renameDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.renameChatRoom(1L, "New Name", TestConstants.principal(10L)));
        }
    }

    @Nested
    class UpdateChatRoomMemberRole {

        @Test
        void ownerPromotesMemberToAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.save(regularMember)).thenReturn(regularMember);

            UpdateChatRoomMemberRoleResult result =
                    chatRoomService.updateChatRoomMemberRole(1L, 30L, ChatRoomRole.ADMIN, TestConstants.principal(10L));

            assertNotNull(result);
            assertEquals(ChatRoomRole.ADMIN, result.member().getRole());
        }

        @Test
        void ownerDemotesAdminToMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.save(adminMember)).thenReturn(adminMember);

            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    1L, 20L, ChatRoomRole.MEMBER, TestConstants.principal(10L));

            assertNotNull(result);
            assertEquals(ChatRoomRole.MEMBER, result.member().getRole());
        }

        @Test
        void ownerTransfersOwnershipToMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.save(ownerMember)).thenReturn(ownerMember);
            when(chatRoomMemberRepository.save(regularMember)).thenReturn(regularMember);

            UpdateChatRoomMemberRoleResult result =
                    chatRoomService.updateChatRoomMemberRole(1L, 30L, ChatRoomRole.OWNER, TestConstants.principal(10L));

            assertNotNull(result);
            assertEquals(ChatRoomRole.OWNER, result.member().getRole());
            assertNotNull(result.previousOwner());
            assertEquals(ChatRoomRole.MEMBER, result.previousOwner().getRole());
        }

        @Test
        void ownerTransfersOwnershipToAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.save(ownerMember)).thenReturn(ownerMember);
            when(chatRoomMemberRepository.save(adminMember)).thenReturn(adminMember);

            UpdateChatRoomMemberRoleResult result =
                    chatRoomService.updateChatRoomMemberRole(1L, 20L, ChatRoomRole.OWNER, TestConstants.principal(10L));

            assertNotNull(result);
            assertEquals(ChatRoomRole.OWNER, result.member().getRole());
            assertNotNull(result.previousOwner());
            assertEquals(ChatRoomRole.MEMBER, result.previousOwner().getRole());
        }

        @Test
        void ownerTriesToPromoteAdmin_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 20L, ChatRoomRole.ADMIN, TestConstants.principal(10L)));
        }

        @Test
        void ownerTriesToDemoteMember_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 30L, ChatRoomRole.MEMBER, TestConstants.principal(10L)));
        }

        @Test
        void ownerTransfersToSelf_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 10L)).thenReturn(Optional.of(ownerMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 10L, ChatRoomRole.OWNER, TestConstants.principal(10L)));
        }

        @Test
        void ownerTransfersToNonMember_throwsResourceNotFound() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 99L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 99L, ChatRoomRole.OWNER, TestConstants.principal(10L)));
        }

        @Test
        void adminTriesToPromote_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            ChatRoomMember regularMember = createMember(30L, 30L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.PROMOTE);
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 30L)).thenReturn(Optional.of(regularMember));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 30L, ChatRoomRole.ADMIN, TestConstants.principal(20L)));
        }

        @Test
        void roleChangeInDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 30L, ChatRoomRole.ADMIN, TestConstants.principal(10L)));
        }

        @Test
        void settingSameRole_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 20L)).thenReturn(Optional.of(adminMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 20L, ChatRoomRole.ADMIN, TestConstants.principal(10L)));
        }
    }

    @Nested
    class ManagedChatRoomRejectsManualChanges {

        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("com.wilton.playground.notification.service.impl.ChatRoomServiceImplTest#managedRoomOperations")
        void manualChange_throwsManagedChatRoomException(String roomKind, String operation, ManualChange change) {
            ChatRoom room =
                    roomKind.equals("LeagueChatRoom") ? createLeagueChatRoom(1L) : createCasualGroupChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createMember(10L, 10L, ChatRoomRole.OWNER)), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThatThrownBy(() -> change.apply(chatRoomService, TestConstants.principal(10L)))
                    .isInstanceOf(ManagedChatRoomException.class);

            verify(chatRoomMemberRepository, never()).save(any());
        }
    }

    @FunctionalInterface
    interface ManualChange {
        void apply(ChatRoomService service, PlaygroundPrincipal principal);
    }

    static Stream<Arguments> managedRoomOperations() {
        List<Arguments> arguments = new ArrayList<>();
        for (String roomKind : List.of("LeagueChatRoom", "CasualGroupChatRoom")) {
            arguments.add(Arguments.of(roomKind, "add", (ManualChange)
                    (service, principal) -> service.addChatRoomMember(1L, 40L, principal)));
            arguments.add(Arguments.of(roomKind, "remove", (ManualChange)
                    (service, principal) -> service.removeChatRoomMember(1L, 40L, principal)));
            arguments.add(Arguments.of(roomKind, "rename", (ManualChange)
                    (service, principal) -> service.renameChatRoom(1L, "X", principal)));
            arguments.add(Arguments.of(roomKind, "updateMemberRole", (ManualChange)
                    (service, principal) -> service.updateChatRoomMemberRole(1L, 40L, ChatRoomRole.ADMIN, principal)));
            arguments.add(Arguments.of(
                    roomKind, "leave", (ManualChange) (service, principal) -> service.leaveChatRoom(1L, principal)));
        }
        return arguments.stream();
    }

    @Nested
    class CreateDirectMessage {

        @Test
        void noBlockRelationship_createsDmSuccessfully() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            DirectMessageChatRoom savedRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 1L, ChatRoomRole.OWNER);
            ChatRoomMember otherMember = createMember(11L, 2L, ChatRoomRole.MEMBER);

            stubPermissionAlwaysAllowed();
            when(followService.isEitherUserBlocked(1L, 2L)).thenReturn(false);
            when(followService.areMutualFollows(1L, 2L)).thenReturn(true);
            when(directMessageChatRoomRepository.findByMembers_User_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));
            when(chatRoomRepository.save(any(DirectMessageChatRoom.class))).thenReturn(savedRoom);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(createUser(1L));
            when(playgroundUserRepository.getReferenceById(2L)).thenReturn(createUser(2L));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenReturn(ownerMember)
                    .thenReturn(otherMember);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId(2L);

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
            verify(chatRoomRepository).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void principalBlockedOtherUser_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            stubPermissionAlwaysAllowed();
            when(followService.isEitherUserBlocked(1L, 2L)).thenReturn(true);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId(2L);

            assertThrows(AccessDeniedException.class, () -> chatRoomService.createDirectMessage(request, principal));

            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void otherUserBlockedPrincipal_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            stubPermissionAlwaysAllowed();
            when(followService.isEitherUserBlocked(1L, 2L)).thenReturn(true);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId(2L);

            assertThrows(AccessDeniedException.class, () -> chatRoomService.createDirectMessage(request, principal));

            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void existingDmAlreadyExists_returnsExistingDm_idempotent() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            DirectMessageChatRoom existingRoom = createDmChatRoom(1L);
            ChatRoomMember memberA = createMember(10L, 1L, ChatRoomRole.OWNER);
            ChatRoomMember memberB = createMember(11L, 2L, ChatRoomRole.MEMBER);
            existingRoom.setMembers(Set.of(memberA, memberB));

            stubPermissionAlwaysAllowed();
            when(followService.isEitherUserBlocked(1L, 2L)).thenReturn(false);
            when(directMessageChatRoomRepository.findByMembers_User_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(existingRoom), p -> ScrollPosition.offset()));

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId(2L);

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
            assertEquals(1L, result.getId());
            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void mutualFollow_createsDmSuccessfully() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            DirectMessageChatRoom savedRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 1L, ChatRoomRole.OWNER);
            ChatRoomMember otherMember = createMember(11L, 2L, ChatRoomRole.MEMBER);

            stubPermissionAlwaysAllowed();
            when(followService.isEitherUserBlocked(1L, 2L)).thenReturn(false);
            when(followService.areMutualFollows(1L, 2L)).thenReturn(true);
            when(directMessageChatRoomRepository.findByMembers_User_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));
            when(chatRoomRepository.save(any(DirectMessageChatRoom.class))).thenReturn(savedRoom);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(createUser(1L));
            when(playgroundUserRepository.getReferenceById(2L)).thenReturn(createUser(2L));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenReturn(ownerMember)
                    .thenReturn(otherMember);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId(2L);

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
        }
    }

    @Nested
    class GetChatRooms {

        @Test
        void alwaysAllowed_queriesRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result =
                    chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L), blockedUserContext);

            assertEquals(emptyWindow, result);
            verify(chatRoomRepository).findBy(any(Specification.class), any());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result =
                    chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
            verify(chatRoomRepository, never()).findBy(any(Specification.class), any());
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

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(false);
            when(plan.getCondition()).thenReturn(Optional.of(condition));
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L), blockedUserContext);

            verify(chatRoomRepository).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class CreateCasualGroupChatRoom {

        @Test
        void createsRoomWithGroupIdNameAndAdminCreator() {
            when(chatRoomRepository.save(any(CasualGroupChatRoom.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(playgroundUserRepository.getReferenceById(10L)).thenReturn(createUser(10L));

            CasualGroupChatRoom result = chatRoomService.createCasualGroupChatRoom(5L, 10L);

            assertEquals(5L, result.getGroupId());
            assertNotNull(result.getName());
            ArgumentCaptor<ChatRoomMember> memberCaptor = ArgumentCaptor.forClass(ChatRoomMember.class);
            verify(chatRoomMemberRepository).save(memberCaptor.capture());
            assertEquals(ChatRoomRole.ADMIN, memberCaptor.getValue().getRole());
            assertEquals(result, memberCaptor.getValue().getChatRoom());
        }
    }

    @Nested
    class SyncMember {

        @Test
        void newUserOnLeagueRoom_createsMemberWithRoleSystemMessageAndEvents() {
            LeagueChatRoom room = createLeagueChatRoom(1L);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(room);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            ChatRoomMember result = chatRoomService.syncMember(1L, 40L, ChatRoomRole.ADMIN);

            assertEquals(ChatRoomRole.ADMIN, result.getRole());
            assertEquals(room, result.getChatRoom());
            verify(chatMessageRepository).save(any(SystemChatMessage.class));
            verify(chatEventPublisher, times(2)).publishAfterCommit(any());
            ChatRoomMemberAddedEvent event = publishedEvent(ChatRoomMemberAddedEvent.class);
            assertEquals(1L, event.getChatRoomId());
            assertEquals(40L, event.getUserId());
            assertEquals(ChatRoomRole.ADMIN, event.getRole());
        }

        @Test
        void existingMemberSameRole_isNoOp() {
            CasualGroupChatRoom room = createCasualGroupChatRoom(1L);
            ChatRoomMember existing = createMember(30L, 40L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.of(existing));

            ChatRoomMember result = chatRoomService.syncMember(1L, 40L, ChatRoomRole.MEMBER);

            assertEquals(existing, result);
            verify(chatRoomMemberRepository, never()).save(any());
            verify(chatMessageRepository, never()).save(any());
            verify(chatEventPublisher, never()).publishAfterCommit(any());
        }

        @Test
        void existingMemberDifferentRole_updatesRoleWithoutMessageOrEvents() {
            LeagueChatRoom room = createLeagueChatRoom(1L);
            ChatRoomMember existing = createMember(30L, 40L, ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.of(existing));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            ChatRoomMember result = chatRoomService.syncMember(1L, 40L, ChatRoomRole.ADMIN);

            assertEquals(ChatRoomRole.ADMIN, result.getRole());
            verify(chatRoomMemberRepository).save(existing);
            verify(chatMessageRepository, never()).save(any());
            verify(chatEventPublisher, never()).publishAfterCommit(any());
        }

        @Test
        void nonAggregateRoom_throwsIllegalArgumentException() {
            GroupChatRoom room = createGroupChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));

            assertThrows(
                    IllegalArgumentException.class, () -> chatRoomService.syncMember(1L, 40L, ChatRoomRole.MEMBER));
            verify(chatRoomMemberRepository, never()).save(any());
        }

        @Test
        void missingRoom_throwsResourceNotFoundException() {
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class, () -> chatRoomService.syncMember(1L, 40L, ChatRoomRole.MEMBER));
        }
    }

    @Nested
    class RemoveSyncedMember {

        @Test
        void presentMember_deletesWithSystemMessageAndEvents() {
            LeagueChatRoom room = createLeagueChatRoom(1L);
            ChatRoomMember existing = createMember(30L, 40L, ChatRoomRole.MEMBER);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.of(existing));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(room);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.removeSyncedMember(1L, 40L);

            verify(chatRoomMemberRepository).deleteById(30L);
            verify(chatMessageRepository).save(any(SystemChatMessage.class));
            verify(chatEventPublisher, times(2)).publishAfterCommit(any());
        }

        @Test
        void absentMember_isNoOp() {
            LeagueChatRoom room = createLeagueChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());

            chatRoomService.removeSyncedMember(1L, 40L);

            verify(chatRoomMemberRepository, never()).deleteById(any());
            verify(chatMessageRepository, never()).save(any());
            verify(chatEventPublisher, never()).publishAfterCommit(any());
        }

        @Test
        void nonAggregateRoom_throwsIllegalArgumentException() {
            GroupChatRoom room = createGroupChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));

            assertThrows(IllegalArgumentException.class, () -> chatRoomService.removeSyncedMember(1L, 40L));
        }
    }

    @Nested
    class GetChatRoomMembers {
        private final Scrollable scrollable = new Scrollable(
                ScrollPosition.keyset(), Limit.of(10), Sort.by("id").ascending());

        @Test
        void member_getsTheMembers() {
            PlaygroundPrincipal viewer = TestConstants.principal(10L);
            ChatRoomMember member = createMember(1L, 10L, ChatRoomRole.MEMBER);
            Window<ChatRoomMember> page = Window.from(List.of(member), ScrollPosition::offset, false);
            when(chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(5L, 10L))
                    .thenReturn(true);
            when(chatRoomMemberRepository.findByChatRoom_Id(
                            5L, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(page);

            assertEquals(page, chatRoomService.getChatRoomMembers(5L, scrollable, viewer));
        }

        @Test
        void notInTheRoom_isRefusedWithoutReadingMembers() {
            PlaygroundPrincipal viewer = TestConstants.principal(10L);
            when(chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(5L, 10L))
                    .thenReturn(false);

            assertThrows(AccessDeniedException.class, () -> chatRoomService.getChatRoomMembers(5L, scrollable, viewer));
            verify(chatRoomMemberRepository, never()).findByChatRoom_Id(any(), any(), any(), any());
        }
    }

    @Nested
    class FindRoomsWhereMember {

        @Test
        void anonymous_returnsEmptyWithoutQuery() {
            Map<Long, ChatRoom> result =
                    chatRoomService.findRoomsWhereMember(Set.of(1L, 2L), SecurityConstants.ANONYMOUS_USER_ID);

            assertTrue(result.isEmpty());
            verifyNoInteractions(chatRoomMemberRepository);
        }

        @Test
        void nullUser_returnsEmptyWithoutQuery() {
            assertTrue(chatRoomService.findRoomsWhereMember(Set.of(1L), null).isEmpty());
            verifyNoInteractions(chatRoomMemberRepository);
        }

        @Test
        void emptyIds_returnsEmptyWithoutQuery() {
            assertTrue(chatRoomService.findRoomsWhereMember(Set.of(), 10L).isEmpty());
            verifyNoInteractions(chatRoomMemberRepository);
        }

        @Test
        void member_returnsOnlyRoomsTheUserBelongsTo() {
            LeagueChatRoom room = createLeagueChatRoom(1L);
            ChatRoomMember member = createMember(10L, 10L, ChatRoomRole.MEMBER);
            member.setChatRoom(room);
            when(chatRoomMemberRepository.findByChatRoom_IdInAndUser_Id(Set.of(1L, 2L), 10L))
                    .thenReturn(List.of(member));

            Map<Long, ChatRoom> result = chatRoomService.findRoomsWhereMember(Set.of(1L, 2L), 10L);

            assertEquals(Map.of(1L, room), result);
        }
    }

    @Nested
    class CapabilitiesFor {

        private static final ChatRoomCapabilities SEND_ONLY =
                new ChatRoomCapabilities(true, false, false, false, false, false);

        @Test
        void anonymous_returnsNoneWithoutQueries() {
            Map<Long, ChatRoomCapabilities> result = chatRoomService.capabilitiesFor(Set.of(1L), null);

            assertEquals(Map.of(1L, ChatRoomCapabilities.NONE), result);
            verifyNoInteractions(chatRoomRepository, chatRoomMemberRepository, permissionService, followService);
        }

        @Test
        void nonMember_returnsNoneWithoutCerbos() {
            GroupChatRoom room = createGroupChatRoom(1L);
            stubRooms(room);
            stubMembers(createMember(10L, 10L, ChatRoomRole.OWNER, room));

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L), TestConstants.principal(99L));

            assertEquals(Map.of(1L, ChatRoomCapabilities.NONE), result);
            verifyNoInteractions(permissionService);
        }

        @Test
        void directMessage_mutualFollow_onlySendMessage() {
            DirectMessageChatRoom room = createDmChatRoom(1L);
            stubRooms(room);
            stubMembers(
                    createMember(10L, 10L, ChatRoomRole.MEMBER, room),
                    createMember(11L, 20L, ChatRoomRole.MEMBER, room));
            when(followService.filterFollowing(10L, Set.of(20L))).thenReturn(Set.of(20L));
            when(followService.filterFollowers(10L, Set.of(20L))).thenReturn(Set.of(20L));

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L), TestConstants.principal(10L));

            assertEquals(Map.of(1L, SEND_ONLY), result);
            verifyNoInteractions(permissionService);
        }

        @Test
        void directMessage_viewerFollowsButNotFollowedBack_sendMessageFalse() {
            DirectMessageChatRoom room = createDmChatRoom(1L);
            stubRooms(room);
            stubMembers(
                    createMember(10L, 10L, ChatRoomRole.MEMBER, room),
                    createMember(11L, 20L, ChatRoomRole.MEMBER, room));
            when(followService.filterFollowing(10L, Set.of(20L))).thenReturn(Set.of(20L));
            when(followService.filterFollowers(10L, Set.of(20L))).thenReturn(Set.of());

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L), TestConstants.principal(10L));

            assertEquals(Map.of(1L, ChatRoomCapabilities.NONE), result);
        }

        @Test
        void leagueAndCasualGroupRooms_adminCanOnlySend_cerbosNeverAsked() {
            LeagueChatRoom leagueRoom = createLeagueChatRoom(1L);
            CasualGroupChatRoom groupRoom = createCasualGroupChatRoom(2L);
            stubRooms(leagueRoom, groupRoom);
            stubMembers(
                    createMember(10L, 10L, ChatRoomRole.ADMIN, leagueRoom),
                    createMember(11L, 10L, ChatRoomRole.ADMIN, groupRoom));

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L, 2L), TestConstants.principal(10L));

            assertEquals(Map.of(1L, SEND_ONLY, 2L, SEND_ONLY), result);
            verifyNoInteractions(permissionService);
        }

        @Test
        void groupOwner_everythingTrueExceptLeave() {
            GroupChatRoom room = createGroupChatRoom(1L);
            stubRooms(room);
            stubMembers(createMember(10L, 10L, ChatRoomRole.OWNER, room));
            stubCerbosAllowing(Set.of(
                    PlaygroundResourceAction.ADD,
                    PlaygroundResourceAction.REMOVE,
                    PlaygroundResourceAction.UPDATE,
                    PlaygroundResourceAction.LEAVE,
                    PlaygroundResourceAction.PROMOTE));

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L), TestConstants.principal(10L));

            assertEquals(Map.of(1L, new ChatRoomCapabilities(true, true, true, true, false, true)), result);
        }

        @Test
        void groupMember_sendAndLeaveOnly() {
            GroupChatRoom room = createGroupChatRoom(1L);
            stubRooms(room);
            stubMembers(
                    createMember(10L, 10L, ChatRoomRole.OWNER, room),
                    createMember(11L, 20L, ChatRoomRole.MEMBER, room));
            stubCerbosAllowing(Set.of(PlaygroundResourceAction.LEAVE));

            Map<Long, ChatRoomCapabilities> result =
                    chatRoomService.capabilitiesFor(Set.of(1L), TestConstants.principal(20L));

            assertEquals(Map.of(1L, new ChatRoomCapabilities(true, false, false, false, true, false)), result);
        }

        @Test
        void manyRooms_oneRoomLoad_oneMemberLoad_oneCerbosBatch() {
            GroupChatRoom first = createGroupChatRoom(1L);
            GroupChatRoom second = createGroupChatRoom(2L);
            stubRooms(first, second);
            stubMembers(
                    createMember(10L, 10L, ChatRoomRole.MEMBER, first),
                    createMember(11L, 10L, ChatRoomRole.MEMBER, second));
            stubCerbosAllowing(Set.of(PlaygroundResourceAction.LEAVE));

            chatRoomService.capabilitiesFor(Set.of(1L, 2L), TestConstants.principal(10L));

            verify(chatRoomRepository, times(1)).findAllById(any());
            verify(chatRoomMemberRepository, times(1)).findByChatRoom_IdIn(any());
            verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), anyList());
        }

        private void stubRooms(ChatRoom... rooms) {
            when(chatRoomRepository.findAllById(any())).thenReturn(List.of(rooms));
        }

        private void stubMembers(ChatRoomMember... members) {
            when(chatRoomMemberRepository.findByChatRoom_IdIn(any())).thenReturn(List.of(members));
        }

        private void stubCerbosAllowing(Set<PlaygroundResourceAction> allowed) {
            when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                    .thenAnswer(invocation -> {
                        List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                        for (PermissionActionsOnResource request : requests) {
                            Map<PlaygroundResourceAction, Boolean> byAction = new HashMap<>();
                            for (PlaygroundResourceAction action : request.getResourceActions()) {
                                byAction.put(action, allowed.contains(action));
                            }
                            result.put(request.getResource(), byAction);
                        }
                        return result;
                    });
        }

        private ChatRoomMember createMember(Long id, Long userId, ChatRoomRole role, ChatRoom room) {
            ChatRoomMember member = ChatRoomServiceImplTest.this.createMember(id, userId, role);
            member.setChatRoom(room);
            return member;
        }
    }

    private LeagueChatRoom createLeagueChatRoom(Long id) {
        LeagueChatRoom chatRoom = new LeagueChatRoom();
        chatRoom.setId(id);
        chatRoom.setLeagueId(7L);
        chatRoom.setName("League 7");
        return chatRoom;
    }

    private CasualGroupChatRoom createCasualGroupChatRoom(Long id) {
        CasualGroupChatRoom chatRoom = new CasualGroupChatRoom();
        chatRoom.setId(id);
        chatRoom.setGroupId(8L);
        chatRoom.setName("Group 8");
        return chatRoom;
    }

    private GroupChatRoom createGroupChatRoom(Long id) {
        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(id);
        chatRoom.setName("Test Group");
        return chatRoom;
    }

    private DirectMessageChatRoom createDmChatRoom(Long id) {
        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(id);
        return chatRoom;
    }

    private ChatRoomMember createMember(Long id, Long userId, ChatRoomRole role) {
        PlaygroundUser user = createUser(userId);
        ChatRoomMember member = new ChatRoomMember();
        member.setId(id);
        member.setUser(user);
        member.setRole(role);
        return member;
    }

    private PlaygroundUser createUser(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private SystemChatMessage createSystemMessage(Long id) {
        SystemChatMessage msg = new SystemChatMessage();
        msg.setId(id);
        return msg;
    }

    private <E extends ChatEvent> E publishedEvent(Class<E> type) {
        ArgumentCaptor<ChatEvent> events = ArgumentCaptor.forClass(ChatEvent.class);
        verify(chatEventPublisher, atLeastOnce()).publishAfterCommit(events.capture());
        return events.getAllValues().stream()
                .filter(type::isInstance)
                .map(type::cast)
                .findFirst()
                .orElseThrow();
    }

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
