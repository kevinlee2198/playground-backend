package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.domain.UserChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ChatMessageServiceImpl implements ChatMessageService {
    private final ChatMessageRepository chatMessageRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final ChatEventPublisher chatEventPublisher;
    private final PermissionService permissionService;
    private final ResourceService resourceService;

    @Autowired
    public ChatMessageServiceImpl(
            ChatMessageRepository chatMessageRepository,
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            PlaygroundUserRepository playgroundUserRepository,
            ChatEventPublisher chatEventPublisher,
            PermissionService permissionService,
            ResourceService resourceService) {
        this.chatMessageRepository = chatMessageRepository;
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.chatEventPublisher = chatEventPublisher;
        this.permissionService = permissionService;
        this.resourceService = resourceService;
    }

    @Override
    @Transactional(readOnly = true)
    public ChatMessage getChatMessageStrict(Long id, PlaygroundPrincipal principal) {
        return chatMessageRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("chat-message", "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ChatMessage> getMessages(Long chatRoomId, Scrollable scrollable, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(chatRoomId)
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", chatRoomId));
        boolean isChatRoomMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoomId, principal.id())
                .isPresent();

        // todo - send to permission service
        return chatMessageRepository
                .findByRoomId(chatRoom.getId(), scrollable.position(), scrollable.limit(), scrollable.sort())
                .map(this::removeDeletedContent);
    }

    @Override
    public Window<ChatMessage> getChatMessages(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        Window<ChatMessage> chatMessages =
                chatMessageRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());

        // todo Check if user is allowed to see those msgs
        Set<Long> chatRoomIds = chatMessages.stream()
                .map(chatMessage -> chatMessage.getRoom().getId())
                .collect(Collectors.toSet());
        List<ChatRoomMember> memberShip =
                chatRoomMemberRepository.findByChatRoomIdInAndUserId(chatRoomIds, principal.id());
        // todo - send to cerbos
        return chatMessages;
    }

    private ChatMessage removeDeletedContent(ChatMessage chatMessage) {
        if (chatMessage instanceof UserChatMessage userChatMessage
                && userChatMessage.getDeletedDate() != null
                && userChatMessage instanceof TextChatMessage textChatMessage) {
            textChatMessage.setContent(null);
        }
        return chatMessage;
    }

    @Override
    @Transactional
    public ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatRoom chatRoom = chatRoomRepository
                .findById(request.getChatRoomId())
                .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", request.getChatRoomId()));
        boolean isChatRoomMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoom.getId(), principal.id())
                .isPresent();

        ChatMessage chatMessageToSave = convertSendMessageRequestToChatMessage(request, principal);
        ChatMessage savedMessage = chatMessageRepository.save(chatMessageToSave);

        // For media messages, confirm the resource and link it to the saved message
        if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            resourceService.confirmAndLinkResource(
                    mediaRequest.getResourceId(), savedMessage.getId().toString(), principal);
        }

        // Update the chat room modified date
        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageSentEvent event = new ChatMessageSentEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        broadcastChatMessageEvent(event);

        return savedMessage;
    }

    @Override
    @Transactional
    public ChatMessage updateChatMessage(UpdateChatMessageRequest request, PlaygroundPrincipal principal) {
        ChatMessage chatMessage = getChatMessageStrict(request.getId(), principal);

        if (!(chatMessage instanceof TextChatMessage textChatMessage)
                || !(request instanceof UpdateTextChatMessageRequest textRequest)) {
            throw new IllegalArgumentException("Only text messages can be updated");
        }

        ChatRoom chatRoom = chatMessage.getRoom();
        boolean isChatRoomMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoom.getId(), principal.id())
                .isPresent();

        TextChatMessage savedMessage = updateTextMessage(textChatMessage, textRequest);

        // Update the chat room modified date
        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageUpdatedEvent event = new ChatMessageUpdatedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        broadcastChatMessageEvent(event);

        return savedMessage;
    }

    private TextChatMessage updateTextMessage(TextChatMessage message, UpdateTextChatMessageRequest request) {
        message.setContent(request.getMessage());
        return chatMessageRepository.save(message);
    }

    @Override
    @Transactional
    public Optional<ChatMessage> deleteMessage(Long id, PlaygroundPrincipal principal) {
        Optional<ChatMessage> chatMessageOptional = chatMessageRepository.findById(id);
        if (chatMessageOptional.isEmpty()) {
            return chatMessageOptional;
        }
        ChatMessage chatMessage = chatMessageOptional.get();

        if (!(chatMessage instanceof UserChatMessage userChatMessage)) {
            return Optional.empty();
        }

        ChatRoom chatRoom = chatMessage.getRoom();
        boolean isChatRoomMember = chatRoomMemberRepository
                .findByChatRoomIdAndUserId(chatRoom.getId(), principal.id())
                .isPresent();

        userChatMessage.setDeletedDate(Instant.now());

        ChatMessage savedMessage = chatMessageRepository.save(chatMessage);
        chatRoom.setLastModifiedDate(Instant.now());
        chatRoomRepository.save(chatRoom);

        ChatMessageDeletedEvent event = new ChatMessageDeletedEvent();
        event.setChatRoomId(chatRoom.getId());
        event.setChatMessageId(savedMessage.getId());
        event.setCreatedDate(savedMessage.getCreatedDate());
        broadcastChatMessageEvent(event);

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

    private void broadcastChatMessageEvent(ChatEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                chatEventPublisher.publish(event);
            }
        });
    }
}
