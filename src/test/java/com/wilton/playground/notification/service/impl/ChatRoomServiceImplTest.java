package com.wilton.playground.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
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
import com.wilton.playground.notification.domain.CommunityChatRoom;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.DirectMessageChatRoomRepository;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatActions.LockedMembers;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import com.wilton.playground.notification.service.dto.UpdateChatRoomMemberRoleResult;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.UserActions;
import com.wilton.playground.user.service.UserPairLock;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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
    private UserActions userActions;

    @Mock
    private UserPairLock userPairLock;

    @Mock
    private ChatEventPublisher chatEventPublisher;

    @Mock
    private PermissionService permissionService;

    @Mock
    private ChatActions chatActions;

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
                userActions,
                userPairLock,
                chatEventPublisher,
                permissionService,
                chatActions);
    }

    @Nested
    class MarkReadOnly {

        @Test
        void communityRoom_isMarkedThroughTheTargetedUpdate() {
            when(chatRoomRepository.findById(5L)).thenReturn(Optional.of(new CommunityChatRoom()));

            chatRoomService.markReadOnly(5L);

            verify(chatRoomRepository).markReadOnly(eq(5L), any(Instant.class));
            verify(chatRoomRepository, never()).save(any());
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
    class CreateGroupChat {

        @Test
        void withoutARequestId_isAnError_andReadsNoOtherChat() {
            CreateGroupChatRequest request = new CreateGroupChatRequest();
            stubPermissionAlwaysAllowed();

            NullPointerException error = assertThrows(
                    NullPointerException.class,
                    () -> chatRoomService.createGroupChat(request, TestConstants.principal(10L)));

            assertEquals("requestId", error.getMessage());
            verifyNoInteractions(chatRoomRepository);
        }
    }

    @Nested
    class RemoveChatRoomMember {

        @Test
        void deletesTheMember_andPublishesTheRemoval() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            allowed(chatRoom, createMember(10L, 10L, ChatRoomRole.OWNER), createMember(20L, 21L, ChatRoomRole.ADMIN));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(createSystemMessage(100L));

            chatRoomService.removeChatRoomMember(1L, 21L, TestConstants.principal(10L));

            verify(chatRoomMemberRepository).deleteById(20L);
            assertEquals(new ChatRoomMemberRemovedEvent(1L, 21L), publishedEvent(ChatRoomMemberRemovedEvent.class));
        }

        @Test
        void whenRefused_deletesNobody() {
            refused(createGroupChatRoom(1L));

            assertThrows(
                    WrongStateException.class,
                    () -> chatRoomService.removeChatRoomMember(1L, 21L, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
        }
    }

    @Nested
    class AddChatRoomMembers {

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
            when(userActions.mayMessage(10L, Set.of(40L))).thenReturn(Set.of(40L));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(sysMsg);

            List<ChatRoomMember> result =
                    chatRoomService.addChatRoomMembers(1L, Set.of(40L), TestConstants.principal(10L));

            assertEquals(List.of(saved), result);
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
            when(userActions.mayMessage(10L, Set.of(40L))).thenReturn(Set.of(40L));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenReturn(saved);
            when(playgroundUserRepository.getReferenceById(40L)).thenReturn(createUser(40L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(createSystemMessage(100L));

            chatRoomService.addChatRoomMembers(1L, Set.of(40L), TestConstants.principal(10L));

            ChatRoomMemberAddedEvent event = publishedEvent(ChatRoomMemberAddedEvent.class);
            assertEquals(1L, event.chatRoomId());
            assertEquals(30L, event.member().getId());
            assertEquals(40L, event.member().getUser().getId());
            assertEquals(ChatRoomRole.MEMBER, event.member().getRole());
            assertEquals(saved.getCreatedDate(), event.member().getCreatedDate());
        }

        @Test
        void whenRefused_addsNobody() {
            refused(createGroupChatRoom(1L));
            when(userActions.mayMessage(10L, Set.of(40L))).thenReturn(Set.of(40L));

            assertThrows(
                    WrongStateException.class,
                    () -> chatRoomService.addChatRoomMembers(1L, Set.of(40L), TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).save(any());
        }
    }

    @Nested
    class LeaveChatRoom {

        @Test
        void deletesTheCaller_andPublishesTheRemoval() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            allowed(chatRoom, createMember(20L, 30L, ChatRoomRole.MEMBER), null);
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatMessageRepository.save(any())).thenReturn(createSystemMessage(100L));

            chatRoomService.leaveChatRoom(1L, TestConstants.principal(30L));

            verify(chatRoomMemberRepository).deleteById(20L);
            assertEquals(new ChatRoomMemberRemovedEvent(1L, 30L), publishedEvent(ChatRoomMemberRemovedEvent.class));
        }

        @Test
        void whenRefused_deletesNobody() {
            refused(createGroupChatRoom(1L));

            assertThrows(
                    WrongStateException.class, () -> chatRoomService.leaveChatRoom(1L, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).deleteById(any());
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
        void renameDm_isRefused() {
            DirectMessageChatRoom dmRoom = createDmChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(dmRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            assertThrows(
                    WrongStateException.class,
                    () -> chatRoomService.renameChatRoom(1L, "New Name", TestConstants.principal(10L)));
        }
    }

    @Nested
    class UpdateChatRoomMemberRole {

        @Test
        void anotherRole_isWritten_andTheCallerKeepsTheirs() {
            ChatRoomMember owner = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember member = createMember(30L, 30L, ChatRoomRole.MEMBER);
            allowed(createGroupChatRoom(1L), owner, member);

            UpdateChatRoomMemberRoleResult result =
                    chatRoomService.updateChatRoomMemberRole(1L, 30L, ChatRoomRole.ADMIN, TestConstants.principal(10L));

            assertEquals(ChatRoomRole.ADMIN, result.member().getRole());
            assertNull(result.previousOwner());
            assertEquals(ChatRoomRole.OWNER, owner.getRole());
        }

        @Test
        void ownership_goesOver_andTheCallerBecomesAMember() {
            ChatRoomMember owner = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember admin = createMember(20L, 20L, ChatRoomRole.ADMIN);
            allowed(createGroupChatRoom(1L), owner, admin);

            UpdateChatRoomMemberRoleResult result =
                    chatRoomService.updateChatRoomMemberRole(1L, 20L, ChatRoomRole.OWNER, TestConstants.principal(10L));

            assertEquals(ChatRoomRole.OWNER, result.member().getRole());
            assertSame(owner, result.previousOwner());
            assertEquals(ChatRoomRole.MEMBER, owner.getRole());
        }

        @Test
        void whenRefused_writesNothing() {
            refused(createGroupChatRoom(1L));

            assertThrows(
                    WrongStateException.class,
                    () -> chatRoomService.updateChatRoomMemberRole(
                            1L, 30L, ChatRoomRole.ADMIN, TestConstants.principal(10L)));

            verify(chatRoomMemberRepository, never()).save(any());
        }
    }

    @Nested
    class RenameManagedChatRoom {

        @Test
        void renaming_isRefused() {
            ChatRoom room = new CommunityChatRoom();
            room.setId(1L);
            readable(room);

            assertThrows(
                    WrongStateException.class,
                    () -> chatRoomService.renameChatRoom(1L, "X", TestConstants.principal(10L)));
        }
    }

    @Nested
    class CreateDirectMessage {

        @Test
        void existingDmAlreadyExists_returnsExistingDm_idempotent() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            DirectMessageChatRoom existingRoom = createDmChatRoom(1L);
            ChatRoomMember memberA = createMember(10L, 1L, ChatRoomRole.OWNER);
            ChatRoomMember memberB = createMember(11L, 2L, ChatRoomRole.MEMBER);
            existingRoom.setMembers(Set.of(memberA, memberB));

            stubPermissionAlwaysAllowed();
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
            when(userActions.mayMessage(1L, Set.of(2L))).thenReturn(Set.of(2L));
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

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result = chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L));

            assertEquals(emptyWindow, result);
            verify(chatRoomRepository).findBy(any(Specification.class), any());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            Window<ChatRoom> result = chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L));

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

            Window<ChatRoom> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatRoomRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "createdDate"));

            chatRoomService.getChatRooms(scrollable, TestConstants.principal(1L));

            verify(chatRoomRepository).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class CreateCommunityChatRoom {

        @Test
        void createsRoomWithCommunityIdNameAndAdminCreator() {
            when(chatRoomRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            when(chatRoomMemberRepository.save(any(ChatRoomMember.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(playgroundUserRepository.getReferenceById(10L)).thenReturn(createUser(10L));

            chatRoomService.createCommunityChatRoom(5L, "Group 5", 10L);

            ArgumentCaptor<CommunityChatRoom> roomCaptor = ArgumentCaptor.forClass(CommunityChatRoom.class);
            verify(chatRoomRepository).save(roomCaptor.capture());
            CommunityChatRoom room = roomCaptor.getValue();
            assertEquals(5L, room.getCommunityId());
            assertEquals("Group 5", room.getName());
            ArgumentCaptor<ChatRoomMember> memberCaptor = ArgumentCaptor.forClass(ChatRoomMember.class);
            verify(chatRoomMemberRepository).save(memberCaptor.capture());
            assertEquals(ChatRoomRole.ADMIN, memberCaptor.getValue().getRole());
            assertEquals(room, memberCaptor.getValue().getChatRoom());
        }
    }

    @Nested
    class SyncMember {

        @Test
        void newUserOnCommunityRoom_createsMemberWithRoleSystemMessageAndEvents() {
            CommunityChatRoom room = createCommunityChatRoom(1L);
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
            assertEquals(1L, event.chatRoomId());
            assertEquals(40L, event.member().getUser().getId());
            assertEquals(ChatRoomRole.ADMIN, event.member().getRole());
        }

        @Test
        void existingMemberSameRole_isNoOp() {
            CommunityChatRoom room = createCommunityChatRoom(1L);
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
            CommunityChatRoom room = createCommunityChatRoom(1L);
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
        void roomOfNoCommunity_throwsIllegalArgumentException() {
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
            CommunityChatRoom room = createCommunityChatRoom(1L);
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
            CommunityChatRoom room = createCommunityChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
            when(chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(1L, 40L)).thenReturn(Optional.empty());

            chatRoomService.removeSyncedMember(1L, 40L);

            verify(chatRoomMemberRepository, never()).deleteById(any());
            verify(chatMessageRepository, never()).save(any());
            verify(chatEventPublisher, never()).publishAfterCommit(any());
        }

        @Test
        void roomOfNoCommunity_throwsIllegalArgumentException() {
            GroupChatRoom room = createGroupChatRoom(1L);
            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));

            assertThrows(IllegalArgumentException.class, () -> chatRoomService.removeSyncedMember(1L, 40L));
        }
    }

    @Nested
    class GetChatRoomStrict {

        @Test
        void member_getsTheRoom() {
            GroupChatRoom room = createGroupChatRoom(1L);
            readable(room);

            assertSame(room, chatRoomService.getChatRoomStrict(1L, TestConstants.principal(10L)));
        }

        @Test
        void aRoomTheViewerMayNotRead_isAnsweredLikeAMissingOne() {
            readable(createGroupChatRoom(1L));
            stubPermissionDenied(PlaygroundResourceAction.READ);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> chatRoomService.getChatRoomStrict(1L, TestConstants.principal(99L)));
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
            CommunityChatRoom room = createCommunityChatRoom(1L);
            ChatRoomMember member = createMember(10L, 10L, ChatRoomRole.MEMBER);
            member.setChatRoom(room);
            when(chatRoomMemberRepository.findByChatRoom_IdInAndUser_Id(Set.of(1L, 2L), 10L))
                    .thenReturn(List.of(member));

            Map<Long, ChatRoom> result = chatRoomService.findRoomsWhereMember(Set.of(1L, 2L), 10L);

            assertEquals(Map.of(1L, room), result);
        }
    }

    @Nested
    class FindCommunityRoomsWhereMember {

        @Test
        void nullUser_orNoIds_returnsEmptyWithoutQuery() {
            assertTrue(chatRoomService
                    .findCommunityRoomsWhereMember(Set.of(7L), null)
                    .isEmpty());
            assertTrue(
                    chatRoomService.findCommunityRoomsWhereMember(Set.of(), 10L).isEmpty());
            verifyNoInteractions(chatRoomRepository);
        }

        @Test
        void member_getsTheRooms_byTheIdOfTheCommunity() {
            CommunityChatRoom room = createCommunityChatRoom(1L);
            when(chatRoomRepository.findOfCommunitiesWhereMember(Set.of(7L, 8L), 10L))
                    .thenReturn(List.of(room));

            assertEquals(Map.of(7L, room), chatRoomService.findCommunityRoomsWhereMember(Set.of(7L, 8L), 10L));
        }
    }

    private CommunityChatRoom createCommunityChatRoom(Long id) {
        CommunityChatRoom chatRoom = new CommunityChatRoom();
        chatRoom.setId(id);
        chatRoom.setCommunityId(7L);
        chatRoom.setName("League 7");
        return chatRoom;
    }

    private void allowed(ChatRoom room, ChatRoomMember caller, ChatRoomMember member) {
        readable(room);
        when(chatActions.lockAndRequire(any(), any())).thenReturn(new LockedMembers(caller, member));
        when(chatRoomMemberRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void refused(ChatRoom room) {
        readable(room);
        when(chatActions.lockAndRequire(any(), any())).thenThrow(new WrongStateException());
    }

    private void readable(ChatRoom room) {
        when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(room));
        when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                .thenReturn(
                        Window.from(List.of(createMember(10L, 10L, ChatRoomRole.OWNER)), p -> ScrollPosition.offset()));
        stubPermissionAlwaysAllowed();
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

    private <E extends ChatRoomEvent> E publishedEvent(Class<E> type) {
        ArgumentCaptor<ChatRoomEvent> events = ArgumentCaptor.forClass(ChatRoomEvent.class);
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
