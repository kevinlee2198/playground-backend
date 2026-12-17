package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.UserBlockedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.BlockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestSentResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.RemoveFollowerInputGraphQLDto;
import com.wilton.playground.user.controller.dto.RemoveFollowerResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfollowUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfollowUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.controller.dto.error.BlockNotFoundError;
import com.wilton.playground.user.controller.dto.error.FollowRequestAlreadyExistsError;
import com.wilton.playground.user.controller.dto.error.SelfActionError;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import graphql.schema.DataFetchingEnvironment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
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
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FollowController {
    private static final Sort FOLLOW_DEFAULT_SORT =
            Sort.by("createdDate").descending().and(Sort.by("id").descending());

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

    @SchemaMapping(typeName = "User", field = "followers")
    public CompletableFuture<Window<FollowGraphQLDto>> followers(
            UserGraphQLDto source,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext,
            DataFetchingEnvironment environment) {
        return UserPreferencesController.ifProfileVisible(
                source,
                environment,
                user -> followService
                        .getFollowers(
                                user.getId(),
                                followScrollable(subrange),
                                BlockedUserContext.orEmpty(blockedUserContext))
                        .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class)));
    }

    @SchemaMapping(typeName = "User", field = "following")
    public CompletableFuture<Window<FollowGraphQLDto>> following(
            UserGraphQLDto source,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext,
            DataFetchingEnvironment environment) {
        return UserPreferencesController.ifProfileVisible(
                source,
                environment,
                user -> followService
                        .getFollowing(
                                user.getId(),
                                followScrollable(subrange),
                                BlockedUserContext.orEmpty(blockedUserContext))
                        .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class)));
    }

    private static Scrollable followScrollable(ScrollSubrange subrange) {
        return new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                FOLLOW_DEFAULT_SORT);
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
            FollowUserResult result = followService.followUser(input.userId(), principal);
            return switch (result) {
                case FollowUserResult.InstantFollow(Follow follow) -> {
                    UserGraphQLDto userDto = conversionService.convert(follow.getFollowing(), UserGraphQLDto.class);
                    yield new FollowUserResponseGraphQLDto(userDto);
                }
                case FollowUserResult.RequestSent(FollowRequest request) -> {
                    FollowRequestGraphQLDto dto = conversionService.convert(request, FollowRequestGraphQLDto.class);
                    yield new FollowRequestSentResponseGraphQLDto(dto);
                }
                case FollowUserResult.RequestAlreadyExists(FollowRequest request) ->
                    new FollowRequestAlreadyExistsError("Follow request already pending", request.getId());
            };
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

    @BatchMapping(typeName = "User", field = "viewerFollowsUser")
    public Map<UserGraphQLDto, Boolean> viewerFollowsUser(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveFollowState(users, principal, followService::filterFollowing);
    }

    @BatchMapping(typeName = "User", field = "userFollowsViewer")
    public Map<UserGraphQLDto, Boolean> userFollowsViewer(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveFollowState(users, principal, followService::filterFollowers);
    }

    private Map<UserGraphQLDto, Boolean> resolveFollowState(
            List<UserGraphQLDto> users,
            PlaygroundPrincipal principal,
            BiFunction<Long, Set<Long>, Set<Long>> filterFn) {
        if (principal == null) {
            Map<UserGraphQLDto, Boolean> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }
        Set<Long> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Set<Long> matchedIds = filterFn.apply(principal.id(), userIds);
        Map<UserGraphQLDto, Boolean> result = new HashMap<>();
        users.forEach(u -> result.put(u, matchedIds.contains(u.getId())));
        return result;
    }

    @BatchMapping(typeName = "User", field = "followerCount")
    public Map<UserGraphQLDto, Integer> followerCount(List<UserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowers);
    }

    @BatchMapping(typeName = "User", field = "followingCount")
    public Map<UserGraphQLDto, Integer> followingCount(List<UserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowing);
    }

    @BatchMapping(typeName = "CurrentUser", field = "followerCount")
    public Map<CurrentUserGraphQLDto, Integer> currentUserFollowerCount(List<CurrentUserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowers);
    }

    @BatchMapping(typeName = "CurrentUser", field = "followingCount")
    public Map<CurrentUserGraphQLDto, Integer> currentUserFollowingCount(List<CurrentUserGraphQLDto> users) {
        return resolveCount(users, followService::batchCountFollowing);
    }

    private <T extends UserGraphQLDto> Map<T, Integer> resolveCount(
            List<T> users, Function<Set<Long>, Map<Long, Long>> countFn) {
        Set<Long> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, Long> counts = countFn.apply(userIds);
        Map<T, Integer> result = new HashMap<>();
        users.forEach(u -> result.put(u, counts.getOrDefault(u.getId(), 0L).intValue()));
        return result;
    }

    @BatchMapping(typeName = "Follow", field = "follower")
    public Map<FollowGraphQLDto, UserGraphQLDto> follower(
            List<FollowGraphQLDto> follows, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForFollows(follows, FollowGraphQLDto::getFollowerId, principal);
    }

    @BatchMapping(typeName = "Follow", field = "following")
    public Map<FollowGraphQLDto, UserGraphQLDto> following(
            List<FollowGraphQLDto> follows, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForFollows(follows, FollowGraphQLDto::getFollowingId, principal);
    }

    private Map<FollowGraphQLDto, UserGraphQLDto> resolveUsersForFollows(
            List<FollowGraphQLDto> follows,
            Function<FollowGraphQLDto, Long> idExtractor,
            PlaygroundPrincipal principal) {
        Set<Long> userIds =
                follows.stream().map(idExtractor).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<FollowGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        if (userIds.isEmpty()) {
            follows.forEach(f -> response.put(f, null));
            return response;
        }

        Scrollable scrollable = Scrollable.unbounded();

        Map<Long, List<FollowGraphQLDto>> followsByUserId = new HashMap<>();
        for (FollowGraphQLDto follow : follows) {
            Long userId = idExtractor.apply(follow);
            if (userId != null) {
                followsByUserId.computeIfAbsent(userId, _ -> new ArrayList<>()).add(follow);
            } else {
                response.put(follow, null);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserService.getUsers(userIds, scrollable, principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<FollowGraphQLDto> sources = followsByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(f -> response.put(f, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
