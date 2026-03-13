package com.wilton.playground.common.file.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.InvalidUploadContextError;
import com.wilton.playground.common.controller.dto.error.ResourceNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.file.controller.dto.ConfirmUploadInputGraphQLDto;
import com.wilton.playground.common.file.controller.dto.ConfirmUploadResponseGraphQLDto;
import com.wilton.playground.common.file.controller.dto.DeleteResourceInputGraphQLDto;
import com.wilton.playground.common.file.controller.dto.DeleteResourceResponseGraphQLDto;
import com.wilton.playground.common.file.controller.dto.RequestUploadInputGraphQLDto;
import com.wilton.playground.common.file.controller.dto.RequestUploadResponseGraphQLDto;
import com.wilton.playground.common.file.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.common.file.controller.dto.UploadContextInputGraphQLDto;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.domain.ResourceOwnerType;
import com.wilton.playground.common.file.domain.ResourceStorageType;
import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.common.file.service.dto.PresignedUrlResponse;
import com.wilton.playground.common.file.service.dto.RequestUploadRequest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
public class ResourceController {
    private static final Logger log = LoggerFactory.getLogger(ResourceController.class);

    private final ResourceService resourceService;
    private final ConversionService conversionService;

    @Autowired
    public ResourceController(ResourceService resourceService, ConversionService conversionService) {
        this.resourceService = resourceService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object requestUpload(
            @Argument RequestUploadInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UploadContextInputGraphQLDto context = input.context();

            ResourceOwnerType ownerType;
            String ownerEntityId;

            if (context.userProfilePicture() != null) {
                ownerType = ResourceOwnerType.USER;
                ownerEntityId = principal.id();
            } else if (context.gameMedia() != null) {
                ownerType = ResourceOwnerType.GAME;
                ownerEntityId = context.gameMedia().gameId().toString();
            } else if (context.chatMedia() != null) {
                ownerType = ResourceOwnerType.CHAT_MESSAGE;
                ownerEntityId = context.chatMedia().chatRoomId().toString();
            } else {
                throw new IllegalArgumentException("Exactly one upload context must be provided");
            }

            RequestUploadRequest request = new RequestUploadRequest(
                    ownerType,
                    ownerEntityId,
                    input.filename(),
                    input.mimeType(),
                    input.size(),
                    ResourceStorageType.REMOTE);

            PresignedUrlResponse response = resourceService.requestUpload(request, principal);
            RequestUploadResponseGraphQLDto dto = new RequestUploadResponseGraphQLDto();
            dto.setUploadUrl(response.url());
            dto.setResourceId(response.resourceId());
            return dto;
        } catch (IllegalArgumentException e) {
            return new InvalidUploadContextError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object confirmUpload(
            @Argument ConfirmUploadInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ResourceMetadata resourceMetadata = resourceService.confirmUpload(input.resourceId(), principal);
            ConfirmUploadResponseGraphQLDto response = new ConfirmUploadResponseGraphQLDto();
            response.setResource(conversionService.convert(resourceMetadata, ResourceGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new ResourceNotFoundError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteResource(
            @Argument DeleteResourceInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            resourceService.deleteResource(input.resourceId(), principal);
            DeleteResourceResponseGraphQLDto response = new DeleteResourceResponseGraphQLDto();
            response.setId(input.resourceId());
            return response;
        } catch (ResourceNotFoundException e) {
            return new ResourceNotFoundError(e.getMessage());
        }
    }

    @SchemaMapping(typeName = "Game", field = "media")
    public Window<ResourceGraphQLDto> gameMedia(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Scrollable scrollable = new Scrollable(position, limit, sort);
        Window<ResourceMetadata> window =
                resourceService.getGameMedia(game.getId(), scrollable, principal, blockedUserContext);
        return window.map(resource -> conversionService.convert(resource, ResourceGraphQLDto.class));
    }

    @BatchMapping(typeName = "User", field = "profilePicture")
    public Map<UserGraphQLDto, ResourceGraphQLDto> userProfilePicture(List<UserGraphQLDto> users) {
        Set<String> ownerIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        Map<String, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        fetchResourcesByOwners(ResourceOwnerType.USER, ownerIds, resourcesByOwner);

        Map<UserGraphQLDto, ResourceGraphQLDto> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            List<ResourceGraphQLDto> resources = resourcesByOwner.get(user.getId());
            result.put(user, resources != null && !resources.isEmpty() ? resources.getFirst() : null);
        }
        return result;
    }

    @BatchMapping(typeName = "CurrentUser", field = "profilePicture")
    public Map<CurrentUserGraphQLDto, ResourceGraphQLDto> currentUserProfilePicture(List<CurrentUserGraphQLDto> users) {
        Set<String> ownerIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        Map<String, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        fetchResourcesByOwners(ResourceOwnerType.USER, ownerIds, resourcesByOwner);

        Map<CurrentUserGraphQLDto, ResourceGraphQLDto> result = new HashMap<>();
        for (CurrentUserGraphQLDto user : users) {
            List<ResourceGraphQLDto> resources = resourcesByOwner.get(user.getId());
            result.put(user, resources != null && !resources.isEmpty() ? resources.getFirst() : null);
        }
        return result;
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "resource")
    public Map<MediaChatMessageGraphQLDto, ResourceGraphQLDto> mediaChatMessageResource(
            List<MediaChatMessageGraphQLDto> messages) {
        Set<String> ownerIds = messages.stream().map(m -> m.getId().toString()).collect(Collectors.toSet());

        Map<String, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        try {
            fetchResourcesByOwners(ResourceOwnerType.CHAT_MESSAGE, ownerIds, resourcesByOwner);
        } catch (Exception e) {
            log.warn("Failed to fetch resources for MediaChatMessage batch, returning nulls", e);
            Map<MediaChatMessageGraphQLDto, ResourceGraphQLDto> result = new HashMap<>();
            messages.forEach(m -> result.put(m, null));
            return result;
        }

        Map<MediaChatMessageGraphQLDto, ResourceGraphQLDto> result = new HashMap<>();
        for (MediaChatMessageGraphQLDto message : messages) {
            List<ResourceGraphQLDto> resources =
                    resourcesByOwner.get(message.getId().toString());
            if (resources == null || resources.isEmpty()) {
                log.warn("Missing resource for MediaChatMessage id={}", message.getId());
                result.put(message, null);
            } else {
                result.put(message, resources.getFirst());
            }
        }
        return result;
    }

    @SchemaMapping(typeName = "ImageResource", field = "downloadUrl")
    public String imageResourceDownloadUrl(ResourceGraphQLDto resource) {
        return resourceService.generateDownloadUrl(resource.getId());
    }

    @SchemaMapping(typeName = "FileResource", field = "downloadUrl")
    public String fileResourceDownloadUrl(ResourceGraphQLDto resource) {
        return resourceService.generateDownloadUrl(resource.getId());
    }

    private void fetchResourcesByOwners(
            ResourceOwnerType ownerType, Set<String> ownerIds, Map<String, List<ResourceGraphQLDto>> resourcesByOwner) {
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        boolean hasNext;
        do {
            Window<ResourceMetadata> window =
                    resourceService.getResourcesByOwners(ownerType, ownerIds, new Scrollable(position, limit, sort));

            for (ResourceMetadata resource : window) {
                ResourceGraphQLDto dto = conversionService.convert(resource, ResourceGraphQLDto.class);
                resourcesByOwner
                        .computeIfAbsent(resource.getOwnerEntityId(), unused -> new ArrayList<>())
                        .add(dto);
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);
    }
}
