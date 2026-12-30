package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.domain.UserChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.LastMessageDateRow;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ChatMessageServiceImpl implements ChatMessageService {
    private static final Logger log = LoggerFactory.getLogger(ChatMessageServiceImpl.class);

    private final ChatMessageRepository chatMessageRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;
    private final ResourceService resourceService;
    private final ChatActions chatActions;
    private final EntityManager entityManager;

    private static final String CHAT_MESSAGE_RESOURCE_NAME = "chat-message";

    @Autowired
    ChatMessageServiceImpl(
            ChatMessageRepository chatMessageRepository,
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService,
            ResourceService resourceService,
            ChatActions chatActions,
            EntityManager entityManager) {
        this.chatMessageRepository = chatMessageRepository;
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.resourceService = resourceService;
        this.chatActions = chatActions;
        this.entityManager = entityManager;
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

    private ResourceAttributeEnricher chatMessageEnricher(UserChatMessage message, Long chatRoomId) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.putAll(ResourceAttributeEnrichers.messageAuthor(message.getCreatedBy())
                    .enrich());
            attrs.putAll(chatRoomEnricher(chatRoomId).enrich());
            return attrs;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(chatRoomId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", chatRoomId));

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.READ,
                chatRoomEnricher(chatRoom.getId()));

        return chatMessageRepository.findByRoom_Id(
                chatRoom.getId(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ChatMessage> findMessagesWhereMember(Set<Long> ids, Long userId) {
        if (userId == null || ids.isEmpty()) {
            return Map.of();
        }
        return chatMessageRepository.findByIdInAndRoom_Members_User_Id(ids, userId).stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ChatMessage> findLastMessages(Set<Long> chatRoomIds) {
        return chatMessageRepository.findLastMessages(chatRoomIds).stream()
                .collect(Collectors.toMap(message -> message.getRoom().getId(), Function.identity()));
    }

    @Override
    @Transactional
    public ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal) {
        Optional<ChatMessage> replayed = findSentMessage(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        Long chatRoomId = request.getChatRoomId();
        chatActions.require(ChatQuestion.ofChat(chatRoomId, ChatAction.SEND_MESSAGE), principal);

        ChatMessage savedMessage =
                chatMessageRepository.saveAndFlush(convertSendMessageRequestToChatMessage(request, principal));

        if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            CleanUpload upload = mediaRequest.getUpload();
            ResourceMetadata pendingResource = resourceService.lockPendingUpload(
                    upload.resourceId(), UploadPurpose.CHAT_MEDIA, chatRoomId, principal);
            resourceService.promote(pendingResource, upload, savedMessage.getId());
        }

        chatRoomRepository.lock(chatRoomId);
        LastMessageDateRow lastMessageDate = chatRoomRepository
                .raiseLastMessageDate(chatRoomId, savedMessage.getId())
                .orElseThrow(WrongStateException::new);
        chatMessageRepository.setDates(savedMessage.getId(), lastMessageDate.getCurrent());
        chatRoomMemberRepository.readOwnMessage(
                chatRoomId, principal.id(), lastMessageDate.getPrevious(), lastMessageDate.getCurrent());
        entityManager.refresh(savedMessage);

        chatEventPublisher.publishAfterCommit(new ChatMessageSentEvent(chatRoomId, savedMessage.getId()));

        log.debug("Message sent in room {}", chatRoomId);
        return savedMessage;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChatMessage> findSentMessage(SendChatMessageRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.getRequestId(), "requestId");
        return chatMessageRepository.findByCreatedByAndRequestIdAndRoom_IdAndRoom_Members_User_Id(
                principal.id(), request.getRequestId(), request.getChatRoomId(), principal.id());
    }

    @Override
    @Transactional
    public ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageRepository
                .findWithLockById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", request.getId()));

        if (!(chatMessage instanceof TextChatMessage textChatMessage)
                || !(request instanceof UpdateTextChatMessageRequest textRequest)) {
            throw new InvalidRequestException();
        }

        ChatRoom chatRoom = chatMessage.getRoom();

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                textChatMessage,
                PlaygroundResourceAction.UPDATE,
                chatMessageEnricher(textChatMessage, chatRoom.getId()));
        chatActions.require(ChatQuestion.ofChat(chatRoom.getId(), ChatAction.SEND_MESSAGE), principal);

        if (textChatMessage.getDeletedDate() != null) {
            throw new WrongStateException();
        }

        TextChatMessage savedMessage = updateTextMessage(textChatMessage, textRequest);

        chatEventPublisher.publishAfterCommit(new ChatMessageUpdatedEvent(chatRoom.getId(), savedMessage.getId()));

        return savedMessage;
    }

    private TextChatMessage updateTextMessage(TextChatMessage message, UpdateTextChatMessageRequest request) {
        message.setContent(request.getMessage());
        return chatMessageRepository.save(message);
    }

    @Override
    @Transactional
    public void deleteMessage(Long id, PlaygroundPrincipal principal) {
        UserChatMessage userChatMessage = chatMessageRepository
                .findWithLockById(id)
                .filter(UserChatMessage.class::isInstance)
                .map(UserChatMessage.class::cast)
                .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", id));

        ChatRoom chatRoom = userChatMessage.getRoom();

        if (principal.id().equals(userChatMessage.getCreatedBy())) {
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    CHAT_MESSAGE_RESOURCE_NAME,
                    userChatMessage,
                    PlaygroundResourceAction.DELETE,
                    chatMessageEnricher(userChatMessage, chatRoom.getId()));
        } else {
            chatActions.require(ChatQuestion.ofChat(chatRoom.getId(), ChatAction.MODERATE_MESSAGES), principal);
        }

        if (userChatMessage.getDeletedDate() != null) {
            return;
        }

        userChatMessage.setDeletedDate(Instant.now());
        if (userChatMessage instanceof TextChatMessage textChatMessage) {
            textChatMessage.setContent(null);
        } else if (userChatMessage instanceof MediaChatMessage mediaChatMessage) {
            mediaChatMessage.setCaption(null);
            resourceService
                    .getResourcesByOwner(UploadPurpose.CHAT_MEDIA, mediaChatMessage.getId(), Scrollable.unbounded())
                    .forEach(resource -> resourceService.deleteForOwningModule(resource.getId()));
        }

        ChatMessage savedMessage = chatMessageRepository.save(userChatMessage);

        chatEventPublisher.publishAfterCommit(new ChatMessageUpdatedEvent(chatRoom.getId(), savedMessage.getId()));
    }

    private ChatMessage convertSendMessageRequestToChatMessage(
            SendChatMessageRequest request, PlaygroundPrincipal principal) {
        if (request instanceof SendTextChatMessageRequest textRequest) {
            return convertToTextChatMessage(textRequest, principal);
        } else if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            return convertToMediaChatMessage(mediaRequest, principal);
        }
        return null;
    }

    private TextChatMessage convertToTextChatMessage(
            SendTextChatMessageRequest request, PlaygroundPrincipal principal) {
        TextChatMessage message = new TextChatMessage();
        addCommonAttributes(request, message, principal);
        message.setContent(request.getMessage());
        return message;
    }

    private MediaChatMessage convertToMediaChatMessage(
            SendMediaChatMessageRequest request, PlaygroundPrincipal principal) {
        MediaChatMessage message = new MediaChatMessage();
        addCommonAttributes(request, message, principal);
        message.setCaption(request.getCaption());
        return message;
    }

    private void addCommonAttributes(
            SendChatMessageRequest request, UserChatMessage chatMessage, PlaygroundPrincipal principal) {
        chatMessage.setRoom(chatRoomRepository.getReferenceById(request.getChatRoomId()));
        chatMessage.setSender(playgroundUserRepository.getReferenceById(principal.id()));
        chatMessage.setRequestId(request.getRequestId());
        if (request.getReplyToId() != null) {
            chatMessage.setReplyTo(chatMessageRepository
                    .findByIdAndRoom_Id(request.getReplyToId(), request.getChatRoomId())
                    .filter(UserChatMessage.class::isInstance)
                    .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", request.getReplyToId())));
        }
    }
}
