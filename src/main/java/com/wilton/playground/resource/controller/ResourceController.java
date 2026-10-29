package com.wilton.playground.resource.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.controller.dto.ConfirmUploadInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.ConfirmUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.DeleteResourceInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.DeleteResourceResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.RequestUploadInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.RequestUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.UploadContextInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.error.InvalidUploadContextError;
import com.wilton.playground.resource.controller.dto.error.ResourceNotFoundError;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceOwnerType;
import com.wilton.playground.resource.domain.ResourceStorageType;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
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
            @Argument @Valid RequestUploadInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UploadContextInputGraphQLDto context = input.context();

            ResourceOwnerType ownerType;
            Long ownerEntityId;

            if (context.userProfilePicture() != null) {
                ownerType = ResourceOwnerType.USER;
                ownerEntityId = principal.id();
            } else if (context.gameMedia() != null) {
                ownerType = ResourceOwnerType.GAME;
                ownerEntityId = context.gameMedia().gameId();
            } else if (context.chatMedia() != null) {
                ownerType = ResourceOwnerType.CHAT_MESSAGE;
                ownerEntityId = context.chatMedia().chatRoomId();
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
            return new RequestUploadResponseGraphQLDto(response.url(), response.resourceId());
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
            return new ConfirmUploadResponseGraphQLDto(
                    conversionService.convert(resourceMetadata, ResourceGraphQLDto.class));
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
            return new DeleteResourceResponseGraphQLDto(input.resourceId());
        } catch (ResourceNotFoundException e) {
            return new ResourceNotFoundError(e.getMessage());
        }
    }

    @BatchMapping(typeName = "User", field = "profilePicture")
    public Map<UserGraphQLDto, ResourceGraphQLDto> userProfilePicture(List<UserGraphQLDto> users) {
        return resolveProfilePictures(users, UserGraphQLDto::getId);
    }

    @BatchMapping(typeName = "CurrentUser", field = "profilePicture")
    public Map<CurrentUserGraphQLDto, ResourceGraphQLDto> currentUserProfilePicture(List<CurrentUserGraphQLDto> users) {
        return resolveProfilePictures(users, CurrentUserGraphQLDto::getId);
    }

    private <T> Map<T, ResourceGraphQLDto> resolveProfilePictures(List<T> dtos, Function<T, Long> idExtractor) {
        Set<Long> ownerIds = dtos.stream().map(idExtractor).collect(Collectors.toSet());

        Map<Long, List<ResourceGraphQLDto>> resourcesByOwner = new HashMap<>();
        fetchResourcesByOwners(ResourceOwnerType.USER, ownerIds, resourcesByOwner);

        Map<T, ResourceGraphQLDto> result = new HashMap<>();
        for (T dto : dtos) {
            List<ResourceGraphQLDto> resources = resourcesByOwner.get(idExtractor.apply(dto));
            // Rows scroll ascending by id, so the last is the newest. Interim until U3's single-cardinality replace.
            result.put(dto, resources != null && !resources.isEmpty() ? resources.getLast() : null);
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
            ResourceOwnerType ownerType, Set<Long> ownerIds, Map<Long, List<ResourceGraphQLDto>> resourcesByOwner) {
        Scrollable scrollable = Scrollable.unbounded();

        boolean hasNext;
        do {
            Window<ResourceMetadata> window = resourceService.getResourcesByOwners(ownerType, ownerIds, scrollable);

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
