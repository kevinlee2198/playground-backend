package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.exception.ChatRoomReadOnlyException;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.MediaChatMessageRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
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
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;

class ChatMessageServiceImplTest {

    private ChatMessageService chatMessageService;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private MediaChatMessageRepository mediaChatMessageRepository;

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
    private FollowService followService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private PlanResourcesResult plan;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        chatMessageService = new ChatMessageServiceImpl(
                chatMessageRepository,
                mediaChatMessageRepository,
                chatRoomRepository,
                chatRoomMemberRepository,
                playgroundUserRepository,
                chatEventPublisher,
                permissionService,
                resourceService,
                followService);
    }

    @Nested
    class SendChatMessage {

        @Test
        void memberSendsMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage savedMsg = createTextMessage(100L, 30L, chatRoom);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(any(TextChatMessage.class))).thenReturn(savedMsg);
            when(playgroundUserRepository.getReferenceById(30L)).thenReturn(createUser(30L));
            when(chatRoomRepository.getReferenceById(1L)).thenReturn(chatRoom);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
            request.setChatRoomId(1L);
            request.setMessage("Hello!");

            assertNotNull(chatMessageService.sendChatMessage(request, TestConstants.principal(30L)));
        }

        @Test
        void nonMemberTriesToSend_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.SEND);

            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
            request.setChatRoomId(1L);
            request.setMessage("Hello!");

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.sendChatMessage(request, TestConstants.principal(99L)));

            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void sendChatMessage_readOnly_throwsBeforeSave() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            chatRoom.setReadOnlyAt(Instant.now());

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createMember(30L, 30L, ChatRoomRole.MEMBER)), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();

            ChatRoomReadOnlyException thrown = assertThrows(
                    ChatRoomReadOnlyException.class,
                    () -> chatMessageService.sendChatMessage(textRequest(1L), TestConstants.principal(30L)));

            assertEquals(1L, thrown.getChatRoomId());
            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void sendChatMessage_dmNonMember_isDeniedBeforeTheFollowCheck() {
            DirectMessageChatRoom chatRoom = createDirectMessageChatRoom(1L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createMember(10L, 10L, ChatRoomRole.MEMBER)), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.SEND);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.sendChatMessage(textRequest(1L), TestConstants.principal(99L)));

            verify(followService, never()).areMutualFollows(any(), any());
        }

        @Test
        void sendChatMessage_dmMemberWithoutMutualFollow_throwsMutualFollowRequired() {
            DirectMessageChatRoom chatRoom = createDirectMessageChatRoom(1L);

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(
                                    createMember(10L, 10L, ChatRoomRole.MEMBER),
                                    createMember(30L, 30L, ChatRoomRole.MEMBER)),
                            p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(followService.areMutualFollows(30L, 10L)).thenReturn(false);

            assertThrows(
                    MutualFollowRequiredException.class,
                    () -> chatMessageService.sendChatMessage(textRequest(1L), TestConstants.principal(30L)));

            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void sendChatMessage_readOnlyAndNotAMember_isDeniedRatherThanRevealingReadOnly() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            chatRoom.setReadOnlyAt(Instant.now());

            when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(chatRoom));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createMember(10L, 10L, ChatRoomRole.OWNER)), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.SEND);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.sendChatMessage(textRequest(1L), TestConstants.principal(99L)));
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
                when(chatRoomRepository.findById(ROOM_ID)).thenReturn(Optional.of(chatRoom));
                when(chatRoomMemberRepository.findByChatRoom_Id(eq(ROOM_ID), any(), any(), any()))
                        .thenReturn(Window.from(
                                List.of(createMember(SENDER_ID, SENDER_ID, ChatRoomRole.MEMBER)),
                                p -> ScrollPosition.offset()));
                stubPermissionAlwaysAllowed();
                when(chatRoomRepository.getReferenceById(ROOM_ID)).thenReturn(chatRoom);
                when(playgroundUserRepository.getReferenceById(SENDER_ID)).thenReturn(createUser(SENDER_ID));
            }

            @Test
            void locksResourceForThisRoom_beforeSavingMessage_thenLinksToMessage() {
                ResourceMetadata pending = new ResourceMetadata();
                when(resourceService.lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal))
                        .thenReturn(pending);
                MediaChatMessage savedMessage = new MediaChatMessage();
                savedMessage.setId(MESSAGE_ID);
                savedMessage.setRoom(chatRoom);
                when(chatMessageRepository.save(any(MediaChatMessage.class))).thenReturn(savedMessage);

                ChatMessage result = chatMessageService.sendChatMessage(mediaRequest(), principal);

                assertThat(result).isSameAs(savedMessage);
                InOrder inOrder = inOrder(resourceService, chatMessageRepository);
                inOrder.verify(resourceService)
                        .lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal);
                inOrder.verify(chatMessageRepository).save(any(MediaChatMessage.class));
                inOrder.verify(resourceService).verifyAndPromote(pending, MESSAGE_ID);
            }

            @Test
            void readOnlyRoom_throwsBeforeTouchingResource() {
                chatRoom.setReadOnlyAt(Instant.now());

                assertThatThrownBy(() -> chatMessageService.sendChatMessage(mediaRequest(), principal))
                        .isInstanceOf(ChatRoomReadOnlyException.class);

                verifyNoInteractions(resourceService);
                verify(chatMessageRepository, never()).save(any());
            }

            @Test
            void resourceNotFound_neverSavesMessage() {
                when(resourceService.lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, ROOM_ID, principal))
                        .thenThrow(new ResourceNotFoundException(ResourceService.RESOURCE_NAME, "id", RESOURCE_ID));

                assertThatThrownBy(() -> chatMessageService.sendChatMessage(mediaRequest(), principal))
                        .isInstanceOf(ResourceNotFoundException.class);

                verify(chatMessageRepository, never()).save(any());
                verify(resourceService, never()).verifyAndPromote(any(), any());
            }

            private SendMediaChatMessageRequest mediaRequest() {
                SendMediaChatMessageRequest request = new SendMediaChatMessageRequest();
                request.setChatRoomId(ROOM_ID);
                request.setResourceId(RESOURCE_ID);
                request.setCaption("A photo");
                return request;
            }
        }

        private DirectMessageChatRoom createDirectMessageChatRoom(Long id) {
            DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
            chatRoom.setId(id);
            return chatRoom;
        }

        private SendTextChatMessageRequest textRequest(Long chatRoomId) {
            SendTextChatMessageRequest request = new SendTextChatMessageRequest();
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
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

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
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, TestConstants.principal(30L)));
        }

        @Test
        void ownerDeletesMemberMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, TestConstants.principal(10L)));
        }

        @Test
        void adminDeletesMemberMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, adminMember, senderMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, TestConstants.principal(20L)));
        }

        @Test
        void memberTriesToDeleteAnotherMembersMessage_throwsAccessDeniedException() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, 31L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(ownerMember, senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.deleteMessage(100L, TestConstants.principal(31L)));

            verify(chatMessageRepository, never()).save(any());
        }

        @Test
        void adminDeletesOwnerMessage_succeeds() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember ownerMember = createMember(10L, 10L, ChatRoomRole.OWNER);
            ChatRoomMember adminMember = createMember(20L, 20L, ChatRoomRole.ADMIN);
            TextChatMessage msg = createTextMessage(100L, 10L, chatRoom);

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ownerMember, adminMember), p -> ScrollPosition.offset()));
            stubPermissionAlwaysAllowed();
            when(chatMessageRepository.save(msg)).thenReturn(msg);
            when(chatRoomRepository.save(chatRoom)).thenReturn(chatRoom);

            assertNotNull(chatMessageService.deleteMessage(100L, TestConstants.principal(20L)));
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
            verify(chatRoomRepository, never()).save(any());
            verifyNoInteractions(chatEventPublisher);
        }

        @Test
        void memberTriesToDeleteAnotherMembersDeletedMessage_isDeniedLikeALiveMessage() {
            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            ChatRoomMember senderMember = createMember(30L, 30L, ChatRoomRole.MEMBER);
            ChatRoomMember otherMember = createMember(31L, 31L, ChatRoomRole.MEMBER);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);
            msg.setContent(null);
            msg.setDeletedDate(Instant.parse("2026-01-01T00:00:00Z"));

            when(chatMessageRepository.findWithLockById(100L)).thenReturn(Optional.of(msg));
            when(chatRoomMemberRepository.findByChatRoom_Id(eq(1L), any(), any(), any()))
                    .thenReturn(Window.from(List.of(senderMember, otherMember), p -> ScrollPosition.offset()));
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> chatMessageService.deleteMessage(100L, TestConstants.principal(31L)));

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
    class GetChatMessages {

        @Test
        void alwaysAllowed_returnsChatMessagesFromRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            GroupChatRoom chatRoom = createGroupChatRoom(1L);
            TextChatMessage msg = createTextMessage(100L, 30L, chatRoom);
            Window<ChatMessage> expectedWindow = Window.from(List.of(msg), i -> ScrollPosition.offset(), false);
            when(chatMessageRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            Window<ChatMessage> result = chatMessageService.getChatMessages(
                    Set.of(100L), scrollable, TestConstants.principal(1L), blockedUserContext);

            assertNotNull(result);
            assertTrue(result.getContent().size() == 1);
            verify(chatMessageRepository).findBy(any(Specification.class), any());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            Window<ChatMessage> result = chatMessageService.getChatMessages(
                    Set.of(100L), scrollable, TestConstants.principal(1L), blockedUserContext);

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

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(false);
            when(plan.getCondition()).thenReturn(Optional.of(condition));
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Window<ChatMessage> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(chatMessageRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by(Sort.Direction.ASC, "createdDate"));

            chatMessageService.getChatMessages(
                    Set.of(100L), scrollable, TestConstants.principal(1L), blockedUserContext);

            verify(chatMessageRepository).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class GetDeletedMediaMessageIds {

        @Test
        void answersTheIdsOfTheMessagesTheDatabaseHoldsAsDeleted() {
            MediaChatMessage deleted = new MediaChatMessage();
            deleted.setId(202L);
            when(mediaChatMessageRepository.findByIdInAndDeletedDateIsNotNull(Set.of(201L, 202L)))
                    .thenReturn(List.of(deleted));

            assertThat(chatMessageService.getDeletedMediaMessageIds(Set.of(201L, 202L)))
                    .containsExactly(202L);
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
