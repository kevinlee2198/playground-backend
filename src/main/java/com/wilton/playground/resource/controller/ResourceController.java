package com.wilton.playground.resource.controller;

import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.controller.dto.error.RateLimitedError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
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
import com.wilton.playground.resource.controller.dto.UploadHeaderGraphQLDto;
import com.wilton.playground.resource.controller.dto.error.ResourceNotFoundError;
import com.wilton.playground.resource.controller.dto.error.UploadNotPermittedError;
import com.wilton.playground.resource.controller.dto.error.UploadRejectedError;
import com.wilton.playground.resource.controller.dto.error.UploadTargetNotFoundError;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.exception.UploadNotPermittedException;
import com.wilton.playground.resource.service.exception.UploadRateLimitException;
import com.wilton.playground.resource.service.exception.UploadTargetNotFoundException;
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
            PresignedUrlResponse response = resourceService.requestUpload(toRequest(input, principal), principal);
            List<UploadHeaderGraphQLDto> headers = response.headers().stream()
                    .map(header -> new UploadHeaderGraphQLDto(header.name(), header.value()))
                    .toList();
            return new RequestUploadResponseGraphQLDto(response.url(), headers, response.resourceId());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        } catch (UploadTargetNotFoundException e) {
            return new UploadTargetNotFoundError(e.getMessage(), e.getTargetId());
        } catch (UploadNotPermittedException e) {
            return new UploadNotPermittedError(e.getMessage());
        } catch (UploadRateLimitException e) {
            return new RateLimitedError(e.getMessage(), e.getRetryAfterSeconds());
        }
    }

    private RequestUploadRequest toRequest(RequestUploadInputGraphQLDto input, PlaygroundPrincipal principal) {
        UploadContextInputGraphQLDto context = input.context();

        UploadPurpose purpose;
        Long targetId;

        if (context.userProfilePicture() != null) {
            purpose = UploadPurpose.USER_PROFILE_PICTURE;
            targetId = principal.id();
        } else if (context.gameMedia() != null) {
            purpose = UploadPurpose.GAME_MEDIA;
            targetId = context.gameMedia().gameId();
        } else {
            purpose = UploadPurpose.CHAT_MEDIA;
            targetId = context.chatMedia().chatRoomId();
        }

        return new RequestUploadRequest(purpose, targetId, input.filename(), input.mimeType(), input.size());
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
        } catch (UploadRejectedException e) {
            return new UploadRejectedError(e.getMessage(), e.getReason());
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
        fetchResourcesByOwners(UploadPurpose.USER_PROFILE_PICTURE, ownerIds, resourcesByOwner);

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
