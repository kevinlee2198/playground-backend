package com.wilton.playground.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.ChatRoomRole;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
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
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.FriendshipService;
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

public class ChatRoomServiceImplTest {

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
    private FriendshipService friendshipService;

    @Mock
    private ChatEventPublisher chatEventPublisher;

    @Mock
    private PermissionService permissionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        chatRoomService = new ChatRoomServiceImpl(
                chatRoomRepository,
                directMessageChatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                playgroundUserRepository,
                friendshipService,
                chatEventPublisher,
                permissionService,
                blockedUserContext);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    // -------------------------------------------------------------------------
    // removeChatRoomMember
    // -------------------------------------------------------------------------

    @Nested
    class RemoveChatRoomMember {

        @Test
        void ownerRemovesAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.removeChatRoomMember(1L, "admin-user", createPrincipal("owner-user"));

            verify(chatRoomMemberRepository).deleteById(20L);
        }

        @Test
        void adminRemovesMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.removeChatRoomMember(1L, "member-user", createPrincipal("admin-user"));

            verify(chatRoomMemberRepository).deleteById(30L);
        }

        @Test
        void adminRemovesAdmin_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember1 = createMember(20L, "admin-user-1", ChatRoomRole.ADMIN);
            ChatRoomMember adminMember2 = createMember(21L, "admin-user-2", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember1, adminMember2), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user-2"))
                    .thenReturn(Optional.of(adminMember2));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user-1"))
                    .thenReturn(Optional.of(adminMember1));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, "admin-user-2", createPrincipal("admin-user-1")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void adminRemovesOwner_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, "owner-user", createPrincipal("admin-user")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void ownerRemovesOwnerSelf_throwsIllegalArgument() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));

            assertThrows(
                    IllegalArgumentException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, "owner-user", createPrincipal("owner-user")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void nonMemberCallsRemove_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember targetMember = createMember(20L, "target-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(targetMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, "target-user", createPrincipal("non-member")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        @Test
        void removeNonExistentMember_throwsResourceNotFoundException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "non-existent"))
                    .thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, "non-existent", createPrincipal("owner-user")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }
    }

    // -------------------------------------------------------------------------
    // addChatRoomMember
    // -------------------------------------------------------------------------

    @Nested
    class AddChatRoomMember {

        @Test
        void ownerAddsNewMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            SystemChatMessage sysMsg = createSystemMessage(100L);
            ChatRoomMember saved = createMember(30L, "new-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "new-user"))
                    .thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById("new-user")).thenReturn(createUser("new-user"));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            ChatRoomMember result = chatRoomService.addChatRoomMember(1L, "new-user", createPrincipal("owner-user"));

            assertNotNull(result);
            verify(chatRoomMemberRepository).save(any(ChatRoomMember.class));
        }

        @Test
        void adminAddsNewMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);
            ChatRoomMember saved = createMember(30L, "new-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "new-user"))
                    .thenReturn(Optional.empty());
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById("new-user")).thenReturn(createUser("new-user"));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            ChatRoomMember result = chatRoomService.addChatRoomMember(1L, "new-user", createPrincipal("admin-user"));

            assertNotNull(result);
        }

        @Test
        void memberTriesToAdd_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.ADD);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.addChatRoomMember(1L, "new-user", createPrincipal("member-user")));
        }

        @Test
        void addToDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.addChatRoomMember(1L, "new-user", createPrincipal("owner-user")));
        }
    }

    // -------------------------------------------------------------------------
    // leaveChatRoom
    // -------------------------------------------------------------------------

    @Nested
    class LeaveChatRoom {

        @Test
        void memberLeaves_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.leaveChatRoom(1L, createPrincipal("member-user"));

            verify(chatRoomMemberRepository).deleteById(30L);
        }

        @Test
        void adminLeaves_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            SystemChatMessage sysMsg = createSystemMessage(100L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            chatRoomService.leaveChatRoom(1L, createPrincipal("admin-user"));

            verify(chatRoomMemberRepository).deleteById(20L);
        }

        @Test
        void ownerTriesToLeave_throwsOwnerCannotLeaveException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));

            assertThrows(
                    OwnerCannotLeaveException.class,
                    () -> chatRoomService.leaveChatRoom(1L, createPrincipal("owner-user")));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }

        // Note: Cerbos is mocked to allow all actions. In production, a non-member would
        // receive AccessDeniedException from the READ check before reaching this code path.
        @Test
        void nonMemberTriesToLeave_throwsResourceNotFoundException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "non-member"))
                    .thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.leaveChatRoom(1L, createPrincipal("non-member")));
        }

        @Test
        void leaveFromDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.leaveChatRoom(1L, createPrincipal("owner-user")));
        }
    }

    // -------------------------------------------------------------------------
    // renameChatRoom
    // -------------------------------------------------------------------------

    @Nested
    class RenameChatRoom {

        @Test
        void ownerRenames_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            ChatRoom result = chatRoomService.renameChatRoom(1L, "New Name", createPrincipal("owner-user"));

            assertNotNull(result);
            assertEquals("New Name", result.getName());
        }

        @Test
        void adminRenames_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            ChatRoom result = chatRoomService.renameChatRoom(1L, "Admin Name", createPrincipal("admin-user"));

            assertNotNull(result);
        }

        @Test
        void memberTriesToRename_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.renameChatRoom(1L, "New Name", createPrincipal("member-user")));
        }

        @Test
        void renameDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.renameChatRoom(1L, "New Name", createPrincipal("owner-user")));
        }
    }

    // -------------------------------------------------------------------------
    // updateChatRoomMemberRole
    // -------------------------------------------------------------------------

    @Nested
    class UpdateChatRoomMemberRole {

        @Test
        void ownerPromotesMemberToAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.save(regularMember)).thenReturn(regularMember);

            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    1L, "member-user", ChatRoomRole.ADMIN, createPrincipal("owner-user"));

            assertNotNull(result);
            assertEquals(ChatRoomRole.ADMIN, result.member().getRole());
        }

        @Test
        void ownerDemotesAdminToMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.save(adminMember)).thenReturn(adminMember);

            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    1L, "admin-user", ChatRoomRole.MEMBER, createPrincipal("owner-user"));

            assertNotNull(result);
            assertEquals(ChatRoomRole.MEMBER, result.member().getRole());
        }

        @Test
        void ownerTransfersOwnershipToMember_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.save(ownerMember)).thenReturn(ownerMember);
            when(chatRoomMemberRepository.save(regularMember)).thenReturn(regularMember);

            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    1L, "member-user", ChatRoomRole.OWNER, createPrincipal("owner-user"));

            assertNotNull(result);
            assertEquals(ChatRoomRole.OWNER, result.member().getRole());
            assertNotNull(result.previousOwner());
            assertEquals(ChatRoomRole.MEMBER, result.previousOwner().getRole());
        }

        @Test
        void ownerTransfersOwnershipToAdmin_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));
            when(chatRoomMemberRepository.save(ownerMember)).thenReturn(ownerMember);
            when(chatRoomMemberRepository.save(adminMember)).thenReturn(adminMember);

            UpdateChatRoomMemberRoleResult result = chatRoomService.updateChatRoomMemberRole(
                    1L, "admin-user", ChatRoomRole.OWNER, createPrincipal("owner-user"));

            assertNotNull(result);
            assertEquals(ChatRoomRole.OWNER, result.member().getRole());
            assertNotNull(result.previousOwner());
            assertEquals(ChatRoomRole.MEMBER, result.previousOwner().getRole());
        }

        @Test
        void ownerTriesToPromoteAdmin_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "admin-user", ChatRoomRole.ADMIN, createPrincipal("owner-user")));
        }

        @Test
        void ownerTriesToDemoteMember_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "member-user", ChatRoomRole.MEMBER, createPrincipal("owner-user")));
        }

        @Test
        void ownerTransfersToSelf_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "owner-user"))
                    .thenReturn(Optional.of(ownerMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "owner-user", ChatRoomRole.OWNER, createPrincipal("owner-user")));
        }

        @Test
        void ownerTransfersToNonMember_throwsResourceNotFound() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "non-member"))
                    .thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "non-member", ChatRoomRole.OWNER, createPrincipal("owner-user")));
        }

        @Test
        void adminTriesToPromote_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);
            ChatRoomMember regularMember = createMember(30L, "member-user", ChatRoomRole.MEMBER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(ownerMember, adminMember, regularMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.PROMOTE);
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "member-user"))
                    .thenReturn(Optional.of(regularMember));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "member-user", ChatRoomRole.ADMIN, createPrincipal("admin-user")));
        }

        @Test
        void roleChangeInDm_throwsDirectMessageNotAllowedException() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    DirectMessageNotAllowedException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "member-user", ChatRoomRole.ADMIN, createPrincipal("owner-user")));
        }

        @Test
        void settingSameRole_throwsInvalidRoleTransitionException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "owner-user", ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, "admin-user", ChatRoomRole.ADMIN);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoomId(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatRoomMemberRepository.findByChatRoomIdAndUserId(1L, "admin-user"))
                    .thenReturn(Optional.of(adminMember));

            assertThrows(
                    InvalidRoleTransitionException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, "admin-user", ChatRoomRole.ADMIN, createPrincipal("owner-user")));
        }
    }

    // -------------------------------------------------------------------------
    // createDirectMessage
    // -------------------------------------------------------------------------

    @Nested
    class CreateDirectMessage {

        @Test
        void noBlockRelationship_createsDmSuccessfully() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            DirectMessageChatRoom savedRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "user-a", ChatRoomRole.OWNER);
            ChatRoomMember otherMember = createMember(11L, "user-b", ChatRoomRole.MEMBER);

            stubPermissionAlwaysAllowed();
            when(friendshipService.isEitherUserBlocked("user-a", "user-b")).thenReturn(false);
            when(directMessageChatRoomRepository.findByMembersUserId(eq("user-a"), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));
            when(chatRoomRepository.save(any(DirectMessageChatRoom.class))).thenReturn(savedRoom);
            when(playgroundUserRepository.getReferenceById("user-a")).thenReturn(createUser("user-a"));
            when(playgroundUserRepository.getReferenceById("user-b")).thenReturn(createUser("user-b"));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenReturn(ownerMember)
                    .thenReturn(otherMember);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId("user-b");

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
            verify(chatRoomRepository).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void principalBlockedOtherUser_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            stubPermissionAlwaysAllowed();
            when(friendshipService.isEitherUserBlocked("user-a", "user-b")).thenReturn(true);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId("user-b");

            assertThrows(AccessDeniedException.class, () -> chatRoomService.createDirectMessage(request, principal));

            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void otherUserBlockedPrincipal_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            stubPermissionAlwaysAllowed();
            when(friendshipService.isEitherUserBlocked("user-a", "user-b")).thenReturn(true);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId("user-b");

            assertThrows(AccessDeniedException.class, () -> chatRoomService.createDirectMessage(request, principal));

            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void existingDmAlreadyExists_returnsExistingDm_idempotent() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            DirectMessageChatRoom existingRoom = createDmChatRoom(1L);
            ChatRoomMember memberA = createMember(10L, "user-a", ChatRoomRole.OWNER);
            ChatRoomMember memberB = createMember(11L, "user-b", ChatRoomRole.MEMBER);
            existingRoom.setMembers(Set.of(memberA, memberB));

            stubPermissionAlwaysAllowed();
            when(friendshipService.isEitherUserBlocked("user-a", "user-b")).thenReturn(false);
            when(directMessageChatRoomRepository.findByMembersUserId(eq("user-a"), any(), any(), any()))
                    .thenReturn(Window.from(List.of(existingRoom), p -> ScrollPosition.offset()));

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId("user-b");

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
            assertEquals(1L, result.getId());
            verify(chatRoomRepository, never()).save(any(DirectMessageChatRoom.class));
        }

        @Test
        void acceptedFriendship_createsDmSuccessfully() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            DirectMessageChatRoom savedRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, "user-a", ChatRoomRole.OWNER);
            ChatRoomMember otherMember = createMember(11L, "user-b", ChatRoomRole.MEMBER);

            stubPermissionAlwaysAllowed();
            when(friendshipService.isEitherUserBlocked("user-a", "user-b")).thenReturn(false);
            when(directMessageChatRoomRepository.findByMembersUserId(eq("user-a"), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));
            when(chatRoomRepository.save(any(DirectMessageChatRoom.class))).thenReturn(savedRoom);
            when(playgroundUserRepository.getReferenceById("user-a")).thenReturn(createUser("user-a"));
            when(playgroundUserRepository.getReferenceById("user-b")).thenReturn(createUser("user-b"));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenReturn(ownerMember)
                    .thenReturn(otherMember);

            CreateDirectMessageRequest request = new CreateDirectMessageRequest();
            request.setUserId("user-b");

            DirectMessageChatRoom result = chatRoomService.createDirectMessage(request, principal);

            assertNotNull(result);
        }
    }

    // -------------------------------------------------------------------------
    // getChatRooms (PlanResources)
    // -------------------------------------------------------------------------

    @Nested
    class GetChatRooms {

        @Test
        void alwaysAllowed_queriesRepository() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result = chatRoomService.getChatRooms(scrollable, createPrincipal("user1"));

            assertEquals(emptyWindow, result);
            verify(chatRoomRepository).findBy(any(Specification.class), any());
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
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result = chatRoomService.getChatRooms(scrollable, createPrincipal("user1"));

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

            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(false);
            when(plan.getCondition()).thenReturn(Optional.of(condition));
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            chatRoomService.getChatRooms(scrollable, createPrincipal("user1"));

            verify(chatRoomRepository).findBy(any(Specification.class), any());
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

    private DirectMessageChatRoom createDmChatRoom(Long id) {
        DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
        chatRoom.setId(id);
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

    private SystemChatMessage createSystemMessage(Long id) {
        SystemChatMessage msg = new SystemChatMessage();
        msg.setId(id);
        return msg;
    }

    /**
     * Stubs all permission checks to allow any action. READ is always allowed since
     * getChatRoomStrict performs a READ check internally.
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
     * Stubs permission checks so that READ is always allowed (used by getChatRoomStrict),
     * but the given action is denied.
     */
    private void stubPermissionDenied(PlaygroundResourceAction deniedAction) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource req = invocation.getArgument(1);
                    Map<PlaygroundResourceAction, Boolean> result = new HashMap<>();
                    for (PlaygroundResourceAction a : req.getResourceActions()) {
                        // READ is always allowed (used in getChatRoomStrict)
                        result.put(a, a != deniedAction);
                    }
                    return result;
                });
    }
}
