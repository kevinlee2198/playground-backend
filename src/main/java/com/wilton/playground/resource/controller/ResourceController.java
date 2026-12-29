package com.wilton.playground.resource.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.controller.dto.ConfirmUploadInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.ConfirmUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.DeleteResourceInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.DeleteResourceResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.RequestUploadInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.RequestUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.RequestVideoUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.SignVideoPartInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.SignVideoUploadInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.SignVideoUploadResponseGraphQLDto;
import com.wilton.playground.resource.controller.dto.UploadContextInputGraphQLDto;
import com.wilton.playground.resource.controller.dto.UploadHeaderGraphQLDto;
import com.wilton.playground.resource.controller.dto.VideoUploadGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import jakarta.validation.Valid;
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
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ResourceController {
    private static final Logger log = LoggerFactory.getLogger(ResourceController.class);

    private final ResourceService resourceService;
    private final ConversionService conversionService;

    @Autowired
    ResourceController(ResourceService resourceService, ConversionService conversionService) {
        this.resourceService = resourceService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object requestUpload(
            @Argument @Valid RequestUploadInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        RequestUploadRequest request = toRequest(input, principal);
        if (input.inParts()) {
            return new RequestVideoUploadResponseGraphQLDto(
                    VideoUploadGraphQLDto.from(resourceService.requestVideoUpload(request, principal)));
        }
        PresignedUrlResponse response = resourceService.requestUpload(request, principal);
        List<UploadHeaderGraphQLDto> headers = response.headers().stream()
                .map(header -> new UploadHeaderGraphQLDto(header.name(), header.value()))
                .toList();
        return new RequestUploadResponseGraphQLDto(response.url(), headers, response.resourceId());
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public VideoUploadGraphQLDto videoUpload(
            @Argument Long resourceId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return resourceService
                .findVideoUpload(resourceId, principal)
                .map(VideoUploadGraphQLDto::from)
                .orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object signVideoUpload(
            @Argument SignVideoUploadInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        SignVideoPartInputGraphQLDto part = input.part();
        return new SignVideoUploadResponseGraphQLDto(
                part != null
                        ? resourceService.signVideoPart(part.resourceId(), part.partNumber(), principal)
                        : resourceService.signVideoCompletion(input.completion().resourceId(), principal));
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
        } else if (context.leagueLogo() != null) {
            purpose = UploadPurpose.LEAGUE_LOGO;
            targetId = context.leagueLogo().leagueId();
        } else if (context.groupLogo() != null) {
            purpose = UploadPurpose.GROUP_LOGO;
            targetId = context.groupLogo().groupId();
        } else if (context.organizationLogo() != null) {
            purpose = UploadPurpose.ORGANIZATION_LOGO;
            targetId = context.organizationLogo().organizationId();
        } else {
            purpose = UploadPurpose.CHAT_MEDIA;
            targetId = context.chatMedia().chatRoomId();
        }

        return new RequestUploadRequest(purpose, targetId, input.mimeType(), input.size());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object confirmUpload(
            @Argument ConfirmUploadInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ResourceMetadata resourceMetadata = resourceService
                .findConfirmedUpload(input.resourceId(), principal)
                .orElseGet(() -> confirm(input.resourceId(), principal));
        return new ConfirmUploadResponseGraphQLDto(
                conversionService.convert(resourceMetadata, ResourceGraphQLDto.class));
    }

    private ResourceMetadata confirm(Long resourceId, PlaygroundPrincipal principal) {
        try {
            CleanUpload upload = resourceService.cleanUpload(resourceId, principal);
            return resourceService.confirmUpload(upload, principal);
        } catch (RuntimeException e) {
            return resourceService.findConfirmedUpload(resourceId, principal).orElseThrow(() -> e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteResource(
            @Argument DeleteResourceInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        resourceService.deleteResource(input.resourceId(), principal);
        return new DeleteResourceResponseGraphQLDto(input.resourceId());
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
        Map<Long, ResourceMetadata> current =
                resourceService.getCurrentByOwners(UploadPurpose.USER_PROFILE_PICTURE, ownerIds);

        Map<T, ResourceGraphQLDto> result = new HashMap<>();
        for (T dto : dtos) {
            ResourceMetadata resource = current.get(idExtractor.apply(dto));
            result.put(dto, resource != null ? conversionService.convert(resource, ResourceGraphQLDto.class) : null);
        }
        return result;
    }

    @SchemaMapping(typeName = "ImageResource", field = "downloadUrl")
    public String imageResourceDownloadUrl(ResourceGraphQLDto resource) {
        return resourceService.generateDownloadUrl(resource.getId());
    }

    @SchemaMapping(typeName = "VideoResource", field = "downloadUrl")
    public String videoResourceDownloadUrl(ResourceGraphQLDto resource) {
        return resourceService.generateDownloadUrl(resource.getId());
    }
}
