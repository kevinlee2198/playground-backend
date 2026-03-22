package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.BlockNotFoundError;
import com.wilton.playground.common.controller.dto.error.SelfActionError;
import com.wilton.playground.common.controller.dto.error.UserBlockedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.BlockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.RemoveFollowerInputGraphQLDto;
import com.wilton.playground.user.controller.dto.RemoveFollowerResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfollowUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfollowUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FollowController {
    private final FollowService followService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public FollowController(
            FollowService followService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.followService = followService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public Window<FollowGraphQLDto> followers(
            @Argument String userId,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());

        return followService
                .getFollowers(
                        userId, new Scrollable(position, limit, sort), BlockedUserContext.orEmpty(blockedUserContext))
                .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
    }

    @QueryMapping
    public Window<FollowGraphQLDto> following(
            @Argument String userId,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());

        return followService
                .getFollowing(
                        userId, new Scrollable(position, limit, sort), BlockedUserContext.orEmpty(blockedUserContext))
                .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<UserGraphQLDto> mutualFollows(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id");

        return followService
                .getMutualFollows(new Scrollable(position, limit, sort), principal)
                .map(user -> conversionService.convert(user, UserGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<UserGraphQLDto> blockedUsers(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id");

        return followService
                .getBlockedUsers(new Scrollable(position, limit, sort), principal)
                .map(block -> conversionService.convert(block.getBlocked(), UserGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object followUser(
            @Argument FollowUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Follow follow = followService.followUser(input.userId(), principal);
            UserGraphQLDto userDto = conversionService.convert(follow.getFollowing(), UserGraphQLDto.class);
            return new FollowUserResponseGraphQLDto(userDto);
        } catch (SelfActionException e) {
            return new SelfActionError(e.getMessage());
        } catch (ResourceNotFoundException e) {
            return new UserNotFoundError(e.getMessage(), input.userId());
        } catch (AccessDeniedException e) {
            return new UserBlockedError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unfollowUser(
            @Argument UnfollowUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Optional<UnfollowResult> result = followService.unfollowUser(input.userId(), principal);
            if (result.isEmpty()) {
                // Not following -- return success with current state (idempotent)
                PlaygroundUser targetUser = playgroundUserService.getUserStrict(input.userId(), principal);
                UserGraphQLDto userDto = conversionService.convert(targetUser, UserGraphQLDto.class);
                return new UnfollowUserResponseGraphQLDto(userDto, false);
            }
            UnfollowResult unfollowResult = result.get();
            UserGraphQLDto userDto =
                    conversionService.convert(unfollowResult.deletedFollow().getFollowing(), UserGraphQLDto.class);
            return new UnfollowUserResponseGraphQLDto(userDto, unfollowResult.wasMutualFollow());
        } catch (SelfActionException e) {
            return new SelfActionError(e.getMessage());
        } catch (ResourceNotFoundException e) {
            return new UserNotFoundError(e.getMessage(), input.userId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeFollower(
            @Argument RemoveFollowerInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followService.removeFollower(input.userId(), principal);
            return new RemoveFollowerResponseGraphQLDto(input.userId());
        } catch (SelfActionException e) {
            return new SelfActionError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object blockUser(
            @Argument BlockUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followService.blockUser(input.userId(), principal);
            return new BlockUserResponseGraphQLDto(input.userId());
        } catch (SelfActionException e) {
            return new SelfActionError(e.getMessage());
        } catch (ResourceNotFoundException e) {
            return new UserNotFoundError(e.getMessage(), input.userId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unblockUser(
            @Argument UnblockUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followService.unblockUser(input.userId(), principal);
            return new UnblockUserResponseGraphQLDto(input.userId());
        } catch (ResourceNotFoundException e) {
            return new BlockNotFoundError(e.getMessage());
        }
    }
}
