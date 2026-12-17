package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.controller.dto.error.RateLimitedError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.AddGameMediaLinkInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameMediaLinkResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ConfirmGameMediaUploadInputGraphQLDto;
import com.wilton.playground.core.controller.dto.ConfirmGameMediaUploadResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameMediaInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameMediaResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.EndLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.EndLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamHeartbeatInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamHeartbeatResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ResolveUrlInputGraphQLDto;
import com.wilton.playground.core.controller.dto.ResolveUrlResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.error.DuplicateMediaError;
import com.wilton.playground.core.controller.dto.error.GameMediaNotFoundError;
import com.wilton.playground.core.controller.dto.error.GameNotInProgressError;
import com.wilton.playground.core.controller.dto.error.UrlResolutionError;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.exception.DuplicateMediaException;
import com.wilton.playground.core.service.exception.GameNotInProgressException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import com.wilton.playground.resource.controller.dto.error.ResourceNotFoundError;
import com.wilton.playground.resource.controller.dto.error.UploadRejectedError;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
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
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameMediaController {

    private final GameMediaService gameMediaService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final ResourceService resourceService;

    @Autowired
    public GameMediaController(
            GameMediaService gameMediaService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            ResourceService resourceService) {
        this.gameMediaService = gameMediaService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.resourceService = resourceService;
    }

    @SchemaMapping(typeName = "Game", field = "media")
    public Window<GameMediaGraphQLDto> media(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();

        Window<GameMedia> gameMediaWindow = gameMediaService.getGameMedia(
                game.getId(), new Scrollable(position, limit, sort), principal, blockedUserContext);
        return gameMediaWindow.map(gm -> conversionService.convert(gm, GameMediaGraphQLDto.class));
    }

    @BatchMapping(typeName = "ImageMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> imageMediaAddedBy(
            List<GameMediaGraphQLDto> mediaItems, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveAddedBy(mediaItems, principal);
    }

    @BatchMapping(typeName = "VideoMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> videoMediaAddedBy(
            List<GameMediaGraphQLDto> mediaItems, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveAddedBy(mediaItems, principal);
    }

    @BatchMapping(typeName = "LivestreamMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> livestreamMediaAddedBy(
            List<GameMediaGraphQLDto> mediaItems, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveAddedBy(mediaItems, principal);
    }

    @BatchMapping(typeName = "LinkMedia", field = "addedBy")
    public Map<GameMediaGraphQLDto, UserGraphQLDto> linkMediaAddedBy(
            List<GameMediaGraphQLDto> mediaItems, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveAddedBy(mediaItems, principal);
    }

    @SchemaMapping(typeName = "ImageMedia", field = "url")
    public String imageMediaUrl(GameMediaGraphQLDto gameMedia) {
        return resolveMediaUrl(gameMedia);
    }

    @SchemaMapping(typeName = "VideoMedia", field = "url")
    public String videoMediaUrl(GameMediaGraphQLDto gameMedia) {
        return resolveMediaUrl(gameMedia);
    }

    @SchemaMapping(typeName = "LivestreamMedia", field = "url")
    public String livestreamMediaUrl(GameMediaGraphQLDto gameMedia) {
        return resolveMediaUrl(gameMedia);
    }

    @SchemaMapping(typeName = "LinkMedia", field = "url")
    public String linkMediaUrl(GameMediaGraphQLDto gameMedia) {
        return resolveMediaUrl(gameMedia);
    }

    @SchemaMapping(typeName = "ImageMedia", field = "thumbnailUrl")
    public String imageMediaThumbnailUrl(GameMediaGraphQLDto gameMedia) {
        return resolveThumbnailUrl(gameMedia);
    }

    @SchemaMapping(typeName = "VideoMedia", field = "thumbnailUrl")
    public String videoMediaThumbnailUrl(GameMediaGraphQLDto gameMedia) {
        return resolveThumbnailUrl(gameMedia);
    }

    @SchemaMapping(typeName = "LivestreamMedia", field = "thumbnailUrl")
    public String livestreamMediaThumbnailUrl(GameMediaGraphQLDto gameMedia) {
        return resolveThumbnailUrl(gameMedia);
    }

    @SchemaMapping(typeName = "LinkMedia", field = "thumbnailUrl")
    public String linkMediaThumbnailUrl(GameMediaGraphQLDto gameMedia) {
        return resolveThumbnailUrl(gameMedia);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Object resolveUrl(
            @Argument ResolveUrlInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            var result = gameMediaService.resolveUrl(input.url(), input.gameId(), principal);
            return ResolveUrlResponseGraphQLDto.from(result);
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (GameNotInProgressException e) {
            return new GameNotInProgressError(e.getMessage());
        } catch (DuplicateMediaException e) {
            return new DuplicateMediaError(e.getMessage(), e.getExistingGameMediaId());
        } catch (UrlResolutionException e) {
            return new UrlResolutionError(e.getMessage(), e.getErrorCode());
        } catch (RateLimitExceededException e) {
            return new RateLimitedError(e.getMessage(), e.getRetryAfterSeconds());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameMediaLink(
            @Argument AddGameMediaLinkInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            var resolution = gameMediaService.resolveUrl(input.url(), input.gameId(), principal);
            GameMedia gameMedia = gameMediaService.addGameMediaLink(resolution, input.gameId(), principal);
            return new AddGameMediaLinkResponseGraphQLDto(
                    conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (GameNotInProgressException e) {
            return new GameNotInProgressError(e.getMessage());
        } catch (DuplicateMediaException e) {
            return new DuplicateMediaError(e.getMessage(), e.getExistingGameMediaId());
        } catch (UrlResolutionException e) {
            return new UrlResolutionError(e.getMessage(), e.getErrorCode());
        } catch (RateLimitExceededException e) {
            return new RateLimitedError(e.getMessage(), e.getRetryAfterSeconds());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteGameMedia(
            @Argument DeleteGameMediaInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            gameMediaService.deleteGameMedia(input.id(), principal);
            return new DeleteGameMediaResponseGraphQLDto(input.id());
        } catch (ResourceNotFoundException e) {
            return new GameMediaNotFoundError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startLivestream(
            @Argument StartLivestreamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            StartLivestreamRequest request = conversionService.convert(input, StartLivestreamRequest.class);
            GameMedia gameMedia = gameMediaService.startLivestream(request, principal);
            return new StartLivestreamResponseGraphQLDto(
                    conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        } catch (GameNotInProgressException e) {
            return new GameNotInProgressError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endLivestream(
            @Argument EndLivestreamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMedia gameMedia = gameMediaService.endLivestream(input.id(), principal);
            return new EndLivestreamResponseGraphQLDto(conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameMediaNotFoundError(e.getMessage());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLivestream(
            @Argument UpdateLivestreamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpdateLivestreamRequest request = conversionService.convert(input, UpdateLivestreamRequest.class);
            GameMedia gameMedia = gameMediaService.updateLivestream(request, principal);
            return new UpdateLivestreamResponseGraphQLDto(
                    conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameMediaNotFoundError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object livestreamHeartbeat(
            @Argument LivestreamHeartbeatInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMedia gameMedia = gameMediaService.livestreamHeartbeat(input.id(), principal);
            return new LivestreamHeartbeatResponseGraphQLDto(
                    conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameMediaNotFoundError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object confirmGameMediaUpload(
            @Argument ConfirmGameMediaUploadInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameMedia gameMedia = gameMediaService.confirmUploadedMedia(input.resourceId(), principal);
            return new ConfirmGameMediaUploadResponseGraphQLDto(
                    conversionService.convert(gameMedia, GameMediaGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            return new ResourceNotFoundError(e.getMessage());
        } catch (GameNotInProgressException e) {
            return new GameNotInProgressError(e.getMessage());
        } catch (UploadRejectedException e) {
            return new UploadRejectedError(e.getMessage(), e.getReason());
        }
    }

    private Map<GameMediaGraphQLDto, UserGraphQLDto> resolveAddedBy(
            List<GameMediaGraphQLDto> mediaItems, PlaygroundPrincipal principal) {
        Set<Long> userIds = mediaItems.stream()
                .map(GameMediaGraphQLDto::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, UserGraphQLDto> userCache = new HashMap<>();
        if (!userIds.isEmpty()) {
            Scrollable scrollable = Scrollable.ofSize(userIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(userIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        // Use HashMap -- Collectors.toMap throws NPE on null values
        Map<GameMediaGraphQLDto, UserGraphQLDto> result = new HashMap<>();
        for (GameMediaGraphQLDto item : mediaItems) {
            result.put(item, userCache.get(item.getUserId()));
        }
        return result;
    }

    private String resolveMediaUrl(GameMediaGraphQLDto gameMedia) {
        if (MediaSource.UPLOAD == gameMedia.getSource() && gameMedia.getResourceId() != null) {
            return resourceService.generateDownloadUrl(gameMedia.getResourceId());
        }
        return gameMedia.getUrl();
    }

    private String resolveThumbnailUrl(GameMediaGraphQLDto gameMedia) {
        if (MediaSource.UPLOAD == gameMedia.getSource()
                && gameMedia.getThumbnailUrl() != null
                && gameMedia.getResourceId() != null) {
            return resourceService.generateDownloadUrl(gameMedia.getResourceId());
        }
        return gameMedia.getThumbnailUrl();
    }
}
