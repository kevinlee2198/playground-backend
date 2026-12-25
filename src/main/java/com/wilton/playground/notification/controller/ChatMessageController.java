package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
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
import com.wilton.playground.notification.controller.dto.error.ChatMessageNotFoundError;
import com.wilton.playground.notification.controller.dto.error.ChatRoomNotFoundError;
import com.wilton.playground.notification.controller.dto.error.ChatRoomReadOnlyError;
import com.wilton.playground.notification.controller.dto.error.MessageNotEditableError;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.exception.ChatRoomReadOnlyException;
import com.wilton.playground.notification.exception.MessageNotEditableException;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.error.ResourceNotFoundError;
import com.wilton.playground.resource.controller.dto.error.UploadRejectedError;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.user.controller.dto.error.MutualFollowRequiredError;
import com.wilton.playground.user.exception.MutualFollowRequiredException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.dataloader.Try;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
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

    @BatchMapping(typeName = "TextChatMessage", field = "replyTo")
    public Map<TextChatMessageGraphQLDto, UserChatMessageGraphQLDto> textReplyTo(
            List<TextChatMessageGraphQLDto> chatMessages,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveReplyTo(chatMessages, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "replyTo")
    public Map<MediaChatMessageGraphQLDto, UserChatMessageGraphQLDto> mediaReplyTo(
            List<MediaChatMessageGraphQLDto> chatMessages,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveReplyTo(chatMessages, principal, blockedUserContext);
    }

    private <T extends UserChatMessageGraphQLDto> Map<T, UserChatMessageGraphQLDto> resolveReplyTo(
            List<T> chatMessages, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> replyToIds = chatMessages.stream()
                .map(UserChatMessageGraphQLDto::getReplyToId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<T, UserChatMessageGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> chatMessageByReplyToId = new HashMap<>();
        for (T chatMessageGraphQLDto : chatMessages) {
            if (chatMessageGraphQLDto.getReplyToId() != null) {
                chatMessageByReplyToId
                        .computeIfAbsent(chatMessageGraphQLDto.getReplyToId(), _ -> new ArrayList<>())
                        .add(chatMessageGraphQLDto);
            }
        }

        boolean hasNext;
        do {
            Window<ChatMessage> window =
                    chatMessageService.getChatMessages(replyToIds, scrollable, principal, blockedUserContext);

            for (ChatMessage replyChatMessage : window) {
                ChatMessageGraphQLDto converted =
                        conversionService.convert(replyChatMessage, ChatMessageGraphQLDto.class);
                if (converted instanceof UserChatMessageGraphQLDto parentMessage) {
                    List<T> children = chatMessageByReplyToId.get(replyChatMessage.getId());
                    if (children != null) {
                        children.forEach(child -> response.put(child, parentMessage));
                    }
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendChatMessage(
            @Argument SendChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatMessage chatMessage = chatMessageService.sendChatMessage(
                    conversionService.convert(input, SendChatMessageRequest.class), principal);
            return new SendChatMessageResponseGraphQLDto(
                    conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            if (ResourceService.RESOURCE_NAME.equals(e.getResourceName())) {
                return new ResourceNotFoundError(e.getMessage());
            }
            return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (MutualFollowRequiredException e) {
            return new MutualFollowRequiredError(e.getMessage());
        } catch (ChatRoomReadOnlyException e) {
            return new ChatRoomReadOnlyError(e.getMessage(), e.getChatRoomId());
        } catch (InputNotAcceptedException _) {
            return new UploadRejectedError("This file can't be uploaded here.", UploadRejectionReason.CONTENT_MISMATCH);
        } catch (UploadNotArrivedException e) {
            return new UploadRejectedError(e.getMessage(), UploadRejectionReason.NOT_UPLOADED);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateChatMessage(
            @Argument UpdateChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatMessage chatMessage = chatMessageService.updateChatMessage(
                    conversionService.convert(input, UpdateChatMessageRequest.class), principal);
            return new UpdateChatMessageResponseGraphQLDto(
                    conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new ChatMessageNotFoundError(e.getMessage());
        } catch (MessageNotEditableException e) {
            return new MessageNotEditableError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteChatMessage(
            @Argument DeleteChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            chatMessageService.deleteMessage(input.id(), principal);
            return new DeleteChatMessageResponseGraphQLDto(input.id());
        } catch (ResourceNotFoundException e) {
            return new ChatMessageNotFoundError(e.getMessage());
        }
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "resource")
    public Map<MediaChatMessageGraphQLDto, Try<ResourceGraphQLDto>> mediaChatMessageResource(
            List<MediaChatMessageGraphQLDto> messages) {
        Set<Long> ownerIds = messages.stream()
                .filter(message -> message.getDeletedDate() == null)
                .map(MediaChatMessageGraphQLDto::getId)
                .collect(Collectors.toSet());

        Map<Long, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        if (!ownerIds.isEmpty()) {
            fetchResourcesByOwners(UploadPurpose.CHAT_MEDIA, ownerIds, resourcesByOwner);
        }

        Set<Long> withoutFile = new HashSet<>(ownerIds);
        withoutFile.removeAll(resourcesByOwner.keySet());
        Set<Long> liveWithoutFile =
                withoutFile.isEmpty() ? Set.of() : chatMessageService.getLiveMediaMessageIds(withoutFile);

        Map<MediaChatMessageGraphQLDto, Try<ResourceGraphQLDto>> result = new HashMap<>();
        for (MediaChatMessageGraphQLDto message : messages) {
            List<ResourceGraphQLDto> resources = resourcesByOwner.get(message.getId());
            if (resources != null) {
                result.put(message, Try.succeeded(resources.getFirst()));
            } else if (liveWithoutFile.contains(message.getId())) {
                result.put(message, Try.failed(new IllegalStateException("A media message has no stored file")));
            } else {
                result.put(message, Try.succeeded(null));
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
