package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.UserChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.SendMediaChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ChatMessageController {
    private static final Logger log = LoggerFactory.getLogger(ChatMessageController.class);
    private static final String MESSAGE_REQUEST_INDEX = "chat_message_request_uidx";

    private final ChatMessageService chatMessageService;
    private final ConversionService conversionService;
    private final ResourceService resourceService;

    @Autowired
    ChatMessageController(
            ChatMessageService chatMessageService,
            ConversionService conversionService,
            ResourceService resourceService) {
        this.chatMessageService = chatMessageService;
        this.conversionService = conversionService;
        this.resourceService = resourceService;
    }

    @SchemaMapping(typeName = "ChatRoom", field = "chatMessages")
    public Window<ChatMessageGraphQLDto> chatMessages(
            ChatRoomGraphQLDto chatRoom,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return getChatRoomMessages(chatRoom.getId(), subrange, principal);
    }

    private Window<ChatMessageGraphQLDto> getChatRoomMessages(
            Long roomId, ScrollSubrange subrange, PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("createdDate").ascending().and(Sort.by("id").ascending());

        Window<ChatMessage> messages =
                chatMessageService.getMessages(roomId, new Scrollable(position, limit, sort), principal);
        return messages.map(message -> conversionService.convert(message, ChatMessageGraphQLDto.class));
    }

    @BatchMapping(typeName = "ChatRoom", field = "lastMessage")
    public Map<ChatRoomGraphQLDto, ChatMessageGraphQLDto> lastMessage(List<ChatRoomGraphQLDto> chatRooms) {
        Set<Long> roomIds = chatRooms.stream().map(ChatRoomGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, ChatMessage> messagesByRoomId = chatMessageService.findLastMessages(roomIds);
        Map<ChatRoomGraphQLDto, ChatMessageGraphQLDto> response = new HashMap<>();
        for (ChatRoomGraphQLDto chatRoom : chatRooms) {
            response.put(
                    chatRoom,
                    conversionService.convert(messagesByRoomId.get(chatRoom.getId()), ChatMessageGraphQLDto.class));
        }
        return response;
    }

    @BatchMapping(typeName = "TextChatMessage", field = "replyTo")
    public Map<TextChatMessageGraphQLDto, UserChatMessageGraphQLDto> textReplyTo(
            List<TextChatMessageGraphQLDto> chatMessages, @ContextValue PlaygroundPrincipal principal) {
        return resolveReplyTo(chatMessages, principal);
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "replyTo")
    public Map<MediaChatMessageGraphQLDto, UserChatMessageGraphQLDto> mediaReplyTo(
            List<MediaChatMessageGraphQLDto> chatMessages, @ContextValue PlaygroundPrincipal principal) {
        return resolveReplyTo(chatMessages, principal);
    }

    private <T extends UserChatMessageGraphQLDto> Map<T, UserChatMessageGraphQLDto> resolveReplyTo(
            List<T> chatMessages, PlaygroundPrincipal principal) {
        Map<Long, List<T>> repliesByReplyToId = chatMessages.stream()
                .filter(chatMessage -> chatMessage.getReplyToId() != null)
                .collect(Collectors.groupingBy(UserChatMessageGraphQLDto::getReplyToId));
        Map<T, UserChatMessageGraphQLDto> response = new HashMap<>();
        chatMessageService
                .findMessagesWhereMember(repliesByReplyToId.keySet(), principal.id())
                .forEach((id, message) -> {
                    if (conversionService.convert(message, ChatMessageGraphQLDto.class)
                            instanceof UserChatMessageGraphQLDto replyTo) {
                        repliesByReplyToId.get(id).forEach(reply -> response.put(reply, replyTo));
                    }
                });
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendChatMessage(
            @Argument @Valid SendChatMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        SendChatMessageRequest request = conversionService.convert(input, SendChatMessageRequest.class);
        if (request instanceof SendMediaChatMessageRequest mediaRequest) {
            Optional<ChatMessage> sent = findSentOrCleanUpload(mediaRequest, principal);
            if (sent.isPresent()) {
                return response(sent.get());
            }
        }
        try {
            return response(chatMessageService.sendChatMessage(request, principal));
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(MESSAGE_REQUEST_INDEX, e)) {
                throw e;
            }
            return chatMessageService
                    .findSentMessage(request, principal)
                    .map(this::response)
                    .orElseThrow(() -> e);
        }
    }

    private Optional<ChatMessage> findSentOrCleanUpload(
            SendMediaChatMessageRequest request, PlaygroundPrincipal principal) {
        Optional<ChatMessage> sentBefore = chatMessageService.findSentMessage(request, principal);
        if (sentBefore.isPresent()) {
            return sentBefore;
        }
        try {
            request.setUpload(resourceService.cleanUpload(request.getResourceId(), principal));
            return Optional.empty();
        } catch (RuntimeException e) {
            Optional<ChatMessage> sentMeanwhile = chatMessageService.findSentMessage(request, principal);
            if (sentMeanwhile.isEmpty()) {
                throw e;
            }
            return sentMeanwhile;
        }
    }

    private SendChatMessageResponseGraphQLDto response(ChatMessage chatMessage) {
        return new SendChatMessageResponseGraphQLDto(
                conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateChatMessage(
            @Argument @Valid UpdateChatMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageService.updateChatMessage(
                conversionService.convert(input, UpdateChatMessageRequest.class), principal);
        return new UpdateChatMessageResponseGraphQLDto(
                conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteChatMessage(
            @Argument DeleteChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        chatMessageService.deleteMessage(input.id(), principal);
        return new DeleteChatMessageResponseGraphQLDto(input.id());
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "resource")
    public Map<MediaChatMessageGraphQLDto, ResourceGraphQLDto> mediaChatMessageResource(
            List<MediaChatMessageGraphQLDto> messages) {
        Set<Long> ownerIds = messages.stream()
                .filter(message -> message.getDeletedDate() == null)
                .map(MediaChatMessageGraphQLDto::getId)
                .collect(Collectors.toSet());

        Map<Long, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        if (!ownerIds.isEmpty()) {
            fetchResourcesByOwners(UploadPurpose.CHAT_MEDIA, ownerIds, resourcesByOwner);
        }

        for (Long id : ownerIds) {
            if (!resourcesByOwner.containsKey(id)) {
                log.warn("The file of chat message {} is missing", id);
            }
        }

        Map<MediaChatMessageGraphQLDto, ResourceGraphQLDto> result = new HashMap<>();
        for (MediaChatMessageGraphQLDto message : messages) {
            List<ResourceGraphQLDto> resources = resourcesByOwner.get(message.getId());
            if (resources != null) {
                result.put(message, resources.getFirst());
            }
        }
        return result;
    }

    private void fetchResourcesByOwners(
            UploadPurpose purpose, Set<Long> ownerIds, Map<Long, List<ResourceGraphQLDto>> resourcesByOwner) {
        Scrollable scrollable = Scrollable.unbounded();

        boolean hasNext;
        do {
            Window<ResourceMetadata> window = resourceService.getResourcesByOwners(purpose, ownerIds, scrollable);

            for (ResourceMetadata resource : window) {
                ResourceGraphQLDto dto = conversionService.convert(resource, ResourceGraphQLDto.class);
                resourcesByOwner
                        .computeIfAbsent(resource.getOwnerEntityId(), _ -> new ArrayList<>())
                        .add(dto);
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);
    }
}
