package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.FollowRequestNotFoundError;
import com.wilton.playground.common.controller.dto.error.NotFollowRequestTargetError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.ApproveFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.ApproveFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.FollowRequestDirection;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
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
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FollowRequestController {

    private static final Sort FOLLOW_REQUEST_DEFAULT_SORT =
            Sort.by("createdDate").descending().and(Sort.by("id").descending());

    private final FollowRequestService followRequestService;
    private final FollowRequestRepository followRequestRepository;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    public FollowRequestController(
            FollowRequestService followRequestService,
            FollowRequestRepository followRequestRepository,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            UserPreferencesService userPreferencesService) {
        this.followRequestService = followRequestService;
        this.followRequestRepository = followRequestRepository;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.userPreferencesService = userPreferencesService;
    }

    // =========================================================================
    // Query
    // =========================================================================

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<FollowRequestGraphQLDto> followRequests(
            @Argument FollowRequestDirection direction,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<FollowRequest> window =
                switch (direction) {
                    case INCOMING ->
                        followRequestRepository.findByTargetId(
                                principal.id(), position, limit, FOLLOW_REQUEST_DEFAULT_SORT);
                    case OUTGOING ->
                        followRequestRepository.findByRequesterId(
                                principal.id(), position, limit, FOLLOW_REQUEST_DEFAULT_SORT);
                };

        return window.map(req -> conversionService.convert(req, FollowRequestGraphQLDto.class));
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object approveFollowRequest(
            @Argument ApproveFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Follow follow = followRequestService.approve(input.requestId(), principal);
            FollowGraphQLDto followDto = conversionService.convert(follow, FollowGraphQLDto.class);
            return new ApproveFollowRequestResponseGraphQLDto(followDto);
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        } catch (AccessDeniedException e) {
            return new NotFollowRequestTargetError(e.getMessage(), input.requestId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object declineFollowRequest(
            @Argument DeclineFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followRequestService.decline(input.requestId(), principal);
            return new DeclineFollowRequestResponseGraphQLDto(input.requestId());
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelFollowRequest(
            @Argument CancelFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followRequestService.cancel(input.requestId(), principal);
            return new CancelFollowRequestResponseGraphQLDto(input.requestId());
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        }
    }

    // =========================================================================
    // Batch Mappings — FollowRequest fields
    // =========================================================================

    @BatchMapping(typeName = "FollowRequest", field = "requester")
    public Map<FollowRequestGraphQLDto, UserGraphQLDto> requester(
            List<FollowRequestGraphQLDto> requests, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForRequests(requests, FollowRequestGraphQLDto::getRequesterId, principal);
    }

    @BatchMapping(typeName = "FollowRequest", field = "target")
    public Map<FollowRequestGraphQLDto, UserGraphQLDto> target(
            List<FollowRequestGraphQLDto> requests, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForRequests(requests, FollowRequestGraphQLDto::getTargetId, principal);
    }

    private Map<FollowRequestGraphQLDto, UserGraphQLDto> resolveUsersForRequests(
            List<FollowRequestGraphQLDto> requests,
            Function<FollowRequestGraphQLDto, String> idExtractor,
            PlaygroundPrincipal principal) {
        Set<String> userIds =
                requests.stream().map(idExtractor).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!userIds.isEmpty()) {
            Scrollable scrollable = Scrollable.ofSize(userIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(userIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestGraphQLDto request : requests) {
            response.put(request, userCache.get(idExtractor.apply(request)));
        }
        return response;
    }

    // =========================================================================
    // Batch Mappings — User fields
    // =========================================================================

    @BatchMapping(typeName = "User", field = "viewerSentFollowRequest")
    public Map<UserGraphQLDto, FollowRequestGraphQLDto> viewerSentFollowRequest(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }

        Set<String> targetIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<FollowRequest> requests =
                followRequestRepository.findByRequesterIdAndTargetIdIn(principal.id(), targetIds);

        Map<String, FollowRequestGraphQLDto> requestByTargetId = new HashMap<>();
        for (FollowRequest req : requests) {
            requestByTargetId.put(
                    req.getTarget().getId(), conversionService.convert(req, FollowRequestGraphQLDto.class));
        }

        Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, requestByTargetId.get(user.getId()));
        }
        return result;
    }

    @BatchMapping(typeName = "User", field = "viewerReceivedFollowRequest")
    public Map<UserGraphQLDto, FollowRequestGraphQLDto> viewerReceivedFollowRequest(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }

        Set<String> requesterIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<FollowRequest> requests =
                followRequestRepository.findByTargetIdAndRequesterIdIn(principal.id(), requesterIds);

        Map<String, FollowRequestGraphQLDto> requestByRequesterId = new HashMap<>();
        for (FollowRequest req : requests) {
            requestByRequesterId.put(
                    req.getRequester().getId(), conversionService.convert(req, FollowRequestGraphQLDto.class));
        }

        Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, requestByRequesterId.get(user.getId()));
        }
        return result;
    }
}
