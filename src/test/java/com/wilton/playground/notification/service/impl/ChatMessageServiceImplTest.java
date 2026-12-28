package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.LastMessageDateRow;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;

class ChatMessageServiceImplTest {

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
    private ChatActions chatActions;

    @Mock
    private EntityManager entityManager;

    @Mock
    private LastMessageDateRow lastMessageDate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(chatRoomRepository.raiseLastMessageDate(any(), any())).thenReturn(Optional.of(lastMessageDate));
        chatMessageService = new ChatMessageServiceImpl(
                chatMessageRepository,
                chatRoomRepository,
                chatRoomMemberRepository,
                playgroundUserRepository,
                chatEventPublisher,
                permissionService,
                resourceService,
                chatActions,
                entityManager);
    }

    @Nested
    class SendChatMessage {

        @Test
        void memberSendsMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            TextChatMessage savedMsg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.saveAndFlush(any(TextChatMessage.class))).thenReturn(savedMsg);
            when(playgroundUserRepository.getReferenceById(30L)).thenReturn(createUser(30L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.sendChatMessage(textRequest(1L), TestConstants.principal(30L)));
        }

        @Test
        void withoutARequestId_isAnError_andReadsNoOtherMessage() {
            SendTextChatMessageRequest request = textRequest(1L);
            request.setRequestId(null);

            assertThatThrownBy(() -> chatMessageService.sendChatMessage(request, TestConstants.principal(30L)))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("requestId");

            verifyNoInteractions(chatMessageRepository);
        }

        @Nested
        class SendMediaMessage {

            private static final Long ROOM_ID = 1L;
            private static final Long SENDER_ID = 30L;
            private static final Long RESOURCE_ID = 99L;
            private static final Long MESSAGE_ID = 100L;

            private final PlaygroundPrincipal principal = TestConstants.principal(SENDER_ID);
            private GroupChatRoom chatRoom;

            @BeforeEach
            void stubMemberOfRoom() {
                chatRoom = createGroupChatRoom(ROOM_ID);
                when(chatRoomRepository.getReferenceById(ROOM_ID)).thenReturn(chatRoom);
                when(playgroundUserRepository.getReferenceById(SENDER_ID)).thenReturn(createUser(SENDER_ID));
            }

            @Test
            void savesTheMessage_beforeItLocksTheUpload_thenLinksTheTwo() {
                ResourceMetadata pending = new ResourceMetadata();
                when(resourceService.lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal))
                        .thenReturn(pending);
                MediaChatMessage savedMessage = new MediaChatMessage();
                savedMessage.setId(MESSAGE_ID);
                savedMessage.setRoom(chatRoom);
                when(chatMessageRepository.saveAndFlush(any(MediaChatMessage.class)))
                        .thenReturn(savedMessage);

                ChatMessage result = chatMessageService.sendChatMessage(mediaRequest(), principal);

                assertThat(result).isSameAs(savedMessage);
                InOrder inOrder = inOrder(resourceService, chatMessageRepository);
                inOrder.verify(chatMessageRepository).saveAndFlush(any(MediaChatMessage.class));
                inOrder.verify(resourceService)
                        .lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal);
                inOrder.verify(resourceService).verifyAndPromote(pending, MESSAGE_ID);
            }

            @Test
            void whenSendingIsRefused_neitherTheFileNorAMessageIsTouched() {
                doThrow(new WrongStateException())
                        .when(chatActions)
                        .require(ChatQuestion.ofChat(ROOM_ID, Action.SEND_MESSAGE), principal);

                assertThatThrownBy(() -> chatMessageService.sendChatMessage(mediaRequest(), principal))
                        .isInstanceOf(WrongStateException.class);

                verifyNoInteractions(resourceService);
                verify(chatMessageRepository, never()).saveAndFlush(any());
            }

            @Test
            void resourceNotFound_isRefused_andTellsNobody() {
                when(chatMessageRepository.saveAndFlush(any())).thenReturn(new MediaChatMessage());
                when(resourceService.lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal))
                        .thenThrow(new ResourceNotFoundException("resource_metadata", "id", RESOURCE_ID));

                assertThatThrownBy(() -> chatMessageService.sendChatMessage(mediaRequest(), principal))
                        .isInstanceOf(ResourceNotFoundException.class);

                verify(resourceService, never()).verifyAndPromote(any(), any());
                verifyNoInteractions(chatEventPublisher);
            }

            private SendMediaChatMessageRequest mediaRequest() {
                SendMediaChatMessageRequest request = new SendMediaChatMessageRequest();
                request.setRequestId(UUID.randomUUID());
                request.setChatRoomId(ROOM_ID);
                request.setResourceId(RESOURCE_ID);
                request.setCaption("A photo");
                return request;
            }
        }

        private SendTextChatMessageRequest textRequest(Long chatRoomId) {
            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
            request.setRequestId(UUID.randomUUID());
            request.setChatRoomId(chatRoomId);
            request.setMessage("Hello!");
            return request;
        }
    }

    @Nested
    class UpdateChatMessage {

        @Test
        void senderUpdatesOwnMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);

            UpdateTextChatMessageRequest request = new UpdateTextChatMessageRequest();
            request.setId(100L);
            request.setMessage("Updated content");

            assertNotNull(chatMessageService.updateChatMessage(request, TestConstants.principal(30L)));
        }

        @Test
        void otherMemberTriesToUpdateMessage_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, 31L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateTextChatMessageRequest request = new UpdateTextChatMessageRequest();
            request.setId(100L);
            request.setMessage("Hacked content");

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.updateChatMessage(request, TestConstants.principal(31L)));

            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void otherMemberTriesToUpdateADeletedMessage_isDeniedLikeALiveMessage() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, 31L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);
            msg.setContent(null);
            msg.setDeletedDate(Instant.parse("2026-01-01T00:00:00Z"));

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateTextChatMessageRequest request = new UpdateTextChatMessageRequest();
            request.setId(100L);
            request.setMessage("Hacked content");

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.updateChatMessage(request, TestConstants.principal(31L)));

            verify(chatMessageRepository, never()).save(any());
            verifyNoInteractions(chatEventPublisher);
        }
    }

    @Nested
    class DeleteMessage {

        @Test
        void senderDeletesOwnMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);

            chatMessageService.deleteMessage(100L, TestConstants.principal(30L));

            assertNotNull(msg.getDeletedDate());
        }

        @Test
        void somebodyElsesMessage_isDeletedByWhoeverMayModerate() {
            TextChatMessage msg = createTextMessage(100L, 30L, createGroupChatRoom(1L));
            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatMessageRepository.save(msg)).thenReturn(msg);

            chatMessageService.deleteMessage(100L, TestConstants.principal(10L));

            assertNotNull(msg.getDeletedDate());
        }

        @Test
        void senderDeletesOwnMediaMessage_erasesCaption_andDeletesTheFileThroughTheResourceModule() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            MediaChatMessage msg = new MediaChatMessage();
            msg.setId(100L);
            msg.setCreatedBy(30L);
            msg.setRoom(chatRoom);
            msg.setCaption("Look at this");
            ResourceMetadata file = new ResourceMetadata();
            file.setId(7L);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(resourceService.getResourcesByOwner(eq(UploadPurpose.CHAT_MEDIA), eq(100L), any()))
                    .thenReturn(Window.from(List.of(file), p -> ScrollPosition.offset()));
            when(chatMessageRepository.save(msg)).thenReturn(msg);

            chatMessageService.deleteMessage(100L, TestConstants.principal(30L));

            assertThat(msg.getCaption()).isNull();
            assertThat(msg.getDeletedDate()).isNotNull();
            verify(resourceService).deleteForOwningModule(7L);
        }

        @Test
        void deletingADeletedMessage_changesNothing_andPublishesNoEvent() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);
            Instant deletedDate = Instant.parse("2026-01-01T00:00:00Z");
            msg.setContent(null);
            msg.setDeletedDate(deletedDate);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            chatMessageService.deleteMessage(100L, TestConstants.principal(30L));

            assertThat(msg.getDeletedDate()).isEqualTo(deletedDate);
            verify(chatMessageRepository, never()).save(any());
            verifyNoInteractions(chatEventPublisher);
        }

        @Test
        void memberTriesToDeleteAnotherMembersDeletedMessage_isDeniedLikeALiveMessage() {
            PlaygroundPrincipal otherMember = TestConstants.principal(31L);
            TextChatMessage msg = createTextMessage(100L, 30L, createGroupChatRoom(1L));
            msg.setContent(null);
            msg.setDeletedDate(Instant.parse("2026-01-01T00:00:00Z"));

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            doThrow(new AccessDeniedException("denied"))
                    .when(chatActions)
                    .require(ChatQuestion.ofChat(1L, Action.MODERATE_MESSAGES), otherMember);

            assertThrows(AccessDeniedException.class, () -> chatMessageService.deleteMessage(100L, otherMember));

            verify(chatMessageRepository, never()).save(any());
            verifyNoInteractions(chatEventPublisher);
        }
    }

    @Nested
    class GetMessages {

        @Test
        void roomMemberReadsMessages_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember readerMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            Window<com.wilton.playground.notification.domain.ChatMessage> window =
                    Window.from(List.of(), i -> ScrollPosition.offset(), false);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, readerMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.findByRoom_Id(
                            any(Long.class), any(ScrollPosition.class), any(Limit.class), any(Sort.class)))
                    .thenReturn(window);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            assertNotNull(chatMessageService.getMessages(1L, scrollable, TestConstants.principal(30L)));
        }

        @Test
        void nonMemberTriesToRead_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.READ);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.getMessages(1L, scrollable, TestConstants.principal(99L)));
        }
    }

    @Nested
    class FindMessagesWhereMember {

        @Test
        void nobodySignedIn_orNoMessageAskedFor_findsNothing_withoutAQuery() {
            assertThat(chatMessageService.findMessagesWhereMember(Set.of(100L), null))
                    .isEmpty();
            assertThat(chatMessageService.findMessagesWhereMember(
                            Set.of(100L), SecurityUtil.getAnonymousUser().id()))
                    .isEmpty();
            assertThat(chatMessageService.findMessagesWhereMember(Set.of(), 1L)).isEmpty();

            verifyNoInteractions(chatMessageRepository);
        }
    }

    private GroupChatRoom createGroupChatRoom(Long id) {
        GroupChatRoom chatRoom = new GroupChatRoom();
        chatRoom.setId(id);
        chatRoom.setName("Test Group");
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

    private TextChatMessage createTextMessage(Long id, Long createdBy, ChatRoom chatRoom) {
        TextChatMessage msg = new TextChatMessage();
        msg.setId(id);
        msg.setCreatedBy(createdBy);
        msg.setRoom(chatRoom);
        msg.setContent("Hello!");
        return msg;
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
