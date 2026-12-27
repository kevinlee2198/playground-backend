package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.domain.UserChatMessage;
import com.wilton.playground.notification.exception.ChatRoomReadOnlyException;
import com.wilton.playground.notification.exception.MessageNotEditableException;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.repository.LastMessageDateRow;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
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
    private final FollowService followService;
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
            FollowService followService,
            EntityManager entityManager) {
        this.chatMessageRepository = chatMessageRepository;
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.resourceService = resourceService;
        this.followService = followService;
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
        if (userId == null || SecurityConstants.ANONYMOUS_USER_ID.equals(userId) || ids.isEmpty()) {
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
        ChatRoom chatRoom = chatRoomRepository
                .findById(request.getChatRoomId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", request.getChatRoomId()));

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                chatRoom,
                PlaygroundResourceAction.SEND,
                chatRoomEnricher(chatRoom.getId()));

        if (chatRoom.getReadOnlyAt() != null) {
            throw new ChatRoomReadOnlyException(chatRoom.getId());
        }

        if (chatRoom instanceof DirectMessageChatRoom) {
            var s = Scrollable.unbounded();
            Long otherUserId =
                    chatRoomMemberRepository
                            .findByChatRoom_Id(chatRoom.getId(), s.position(), s.limit(), s.sort())
                            .getContent()
                            .stream()
                            .map(m -> m.getUser().getId())
                            .filter(id -> !id.equals(principal.id()))
                            .findFirst()
                            .orElseThrow(() ->
                                    new ResourceNotFoundException("chat-room-member", "chatRoomId", chatRoom.getId()));
            if (!followService.areMutualFollows(principal.id(), otherUserId)) {
                throw new MutualFollowRequiredException("You can no longer send messages to this person");
            }
        }

        ResourceMetadata pendingResource = null;
        if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            pendingResource = resourceService.lockPendingUpload(
                    mediaRequest.getResourceId(), UploadPurpose.CHAT_MEDIA, chatRoom.getId(), principal);
        }

        ChatMessage chatMessageToSave = convertSendMessageRequestToChatMessage(request, principal);
        ChatMessage savedMessage = chatMessageRepository.save(chatMessageToSave);

        if (pendingResource != null) {
            resourceService.verifyAndPromote(pendingResource, savedMessage.getId());
        }

        chatMessageRepository.flush();
        chatRoomRepository.lock(chatRoom.getId());
        LastMessageDateRow lastMessageDate = chatRoomRepository
                .raiseLastMessageDate(chatRoom.getId(), savedMessage.getId())
                .orElseThrow(() -> new ChatRoomReadOnlyException(chatRoom.getId()));
        chatMessageRepository.setDates(savedMessage.getId(), lastMessageDate.getCurrent());
        chatRoomMemberRepository.readOwnMessage(
                chatRoom.getId(), principal.id(), lastMessageDate.getPrevious(), lastMessageDate.getCurrent());
        entityManager.refresh(savedMessage);

        ChatMessageSentEvent event = new ChatMessageSentEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        log.debug("Message sent in room {}", chatRoom.getId());
        return savedMessage;
    }

    @Override
    @Transactional
    public ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageRepository
                .findWithLockById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", request.getId()));

        if (!(chatMessage instanceof TextChatMessage textChatMessage)
                || !(request instanceof UpdateTextChatMessageRequest textRequest)) {
            throw new MessageNotEditableException("Only text messages can be updated");
        }

        ChatRoom chatRoom = chatMessage.getRoom();

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                textChatMessage,
                PlaygroundResourceAction.UPDATE,
                chatMessageEnricher(textChatMessage, chatRoom.getId()));

        if (textChatMessage.getDeletedDate() != null) {
            throw new MessageNotEditableException("Deleted messages cannot be updated");
        }

        TextChatMessage savedMessage = updateTextMessage(textChatMessage, textRequest);

        ChatMessageUpdatedEvent event = new ChatMessageUpdatedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        return savedMessage;
    }

    private TextChatMessage updateTextMessage(TextChatMessage message, UpdateTextChatMessageRequest request) {
        message.setContent(request.getMessage());
        return chatMessageRepository.save(message);
    }

    @Override
    @Transactional
    public Optional<ChatMessage> deleteMessage(Long id, PlaygroundPrincipal principal) {
        Optional<ChatMessage> chatMessageOptional = chatMessageRepository.findWithLockById(id);
        if (chatMessageOptional.isEmpty()) {
            return chatMessageOptional;
        }
        ChatMessage chatMessage = chatMessageOptional.get();

        if (!(chatMessage instanceof UserChatMessage userChatMessage)) {
            return Optional.empty();
        }

        ChatRoom chatRoom = chatMessage.getRoom();

        canUserPerformActionStrict(
                permissionService,
                principal,
                CHAT_MESSAGE_RESOURCE_NAME,
                userChatMessage,
                PlaygroundResourceAction.DELETE,
                chatMessageEnricher(userChatMessage, chatRoom.getId()));

        if (userChatMessage.getDeletedDate() != null) {
            return Optional.of(userChatMessage);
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

        ChatMessage savedMessage = chatMessageRepository.save(chatMessage);

        ChatMessageDeletedEvent event = new ChatMessageDeletedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        chatEventPublisher.publishAfterCommit(event);

        return Optional.of(savedMessage);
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
        if (request.getReplyToId() != null) {
            chatMessage.setReplyTo(chatMessageRepository.getReferenceById(request.getReplyToId()));
        }
    }
}
