package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.BlockNotFoundError;
import com.wilton.playground.common.controller.dto.error.SelfActionError;
import com.wilton.playground.common.controller.dto.error.UserBlockedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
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
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final UserPreferencesRepository userPreferencesRepository;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    public FollowController(
            FollowService followService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            ChatRoomMemberRepository chatRoomMemberRepository,
            UserPreferencesRepository userPreferencesRepository,
            UserPreferencesService userPreferencesService) {
        this.followService = followService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.userPreferencesRepository = userPreferencesRepository;
        this.userPreferencesService = userPreferencesService;
    }

    @QueryMapping
    public Window<FollowGraphQLDto> followers(
            @Argument String userId,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return followService
                .getFollowers(
                        userId,
                        new Scrollable(position, limit, FOLLOW_DEFAULT_SORT),
                        BlockedUserContext.orEmpty(blockedUserContext))
                .map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
    }

    @QueryMapping
    public Window<FollowGraphQLDto> following(
            @Argument String userId,
            ScrollSubrange subrange,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return followService
                .getFollowing(
                        userId,
                        new Scrollable(position, limit, FOLLOW_DEFAULT_SORT),
                        BlockedUserContext.orEmpty(blockedUserContext))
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
            BiFunction<String, Set<String>, Set<String>> filterFn) {
        if (principal == null) {
            Map<UserGraphQLDto, Boolean> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Set<String> matchedIds = filterFn.apply(principal.id(), userIds);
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

    private Map<UserGraphQLDto, Integer> resolveCount(
            List<UserGraphQLDto> users, Function<Set<String>, Map<String, Long>> countFn) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Map<String, Long> counts = countFn.apply(userIds);
        Map<UserGraphQLDto, Integer> result = new HashMap<>();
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
            Function<FollowGraphQLDto, String> idExtractor,
            PlaygroundPrincipal principal) {
        Set<String> userIds =
                follows.stream().map(idExtractor).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<FollowGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        if (userIds.isEmpty()) {
            follows.forEach(f -> response.put(f, null));
            return response;
        }

        Scrollable scrollable = Scrollable.unbounded();

        Map<String, List<FollowGraphQLDto>> followsByUserId = new HashMap<>();
        for (FollowGraphQLDto follow : follows) {
            String userId = idExtractor.apply(follow);
            if (userId != null) {
                followsByUserId
                        .computeIfAbsent(userId, unused -> new ArrayList<>())
                        .add(follow);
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

        // Apply partial-user masking for PRIVATE profiles
        List<String> resolvedUserIds = response.values().stream()
                .filter(Objects::nonNull)
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (!resolvedUserIds.isEmpty()) {
            Map<String, UserPreferences> prefsById = new HashMap<>();
            for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUserIdIn(resolvedUserIds)) {
                prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
            }
            for (UserGraphQLDto dto : response.values()) {
                if (dto == null) {
                    continue;
                }
                UserPreferences prefs = prefsById.get(dto.getId());
                if (prefs != null && !userPreferencesService.isProfileVisibleTo(prefs, principal, dto.getId())) {
                    UserPreferencesService.applyPartialUserMasking(dto);
                }
            }
        }

        return response;
    }

    @BatchMapping(typeName = "DirectMessageChatRoom", field = "canMessage")
    public Map<DirectMessageChatRoomGraphQLDto, Boolean> canMessage(
            List<DirectMessageChatRoomGraphQLDto> chatRooms, @ContextValue PlaygroundPrincipal principal) {
        // Phase 1: Resolve the "other user" for each DM room
        Map<DirectMessageChatRoomGraphQLDto, String> roomToOtherUser = new HashMap<>();
        Set<Long> roomIdsNeedingMembers = new HashSet<>();

        for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
            Set<String> memberIds = room.getMemberUserIds();
            if (memberIds != null && !memberIds.isEmpty()) {
                String otherUserId = memberIds.stream()
                        .filter(id -> !id.equals(principal.id()))
                        .findFirst()
                        .orElse(null);
                roomToOtherUser.put(room, otherUserId);
            } else {
                roomIdsNeedingMembers.add(room.getId());
            }
        }

        // Phase 2: Batch-load members for rooms that didn't have them populated
        if (!roomIdsNeedingMembers.isEmpty()) {
            Map<Long, List<ChatRoomMember>> membersByRoom =
                    chatRoomMemberRepository.findByChatRoomIdIn(roomIdsNeedingMembers).stream()
                            .collect(Collectors.groupingBy(m -> m.getChatRoom().getId()));
            for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
                if (roomIdsNeedingMembers.contains(room.getId())) {
                    String otherUserId = membersByRoom.getOrDefault(room.getId(), List.of()).stream()
                            .map(m -> m.getUser().getId())
                            .filter(id -> !id.equals(principal.id()))
                            .findFirst()
                            .orElse(null);
                    roomToOtherUser.put(room, otherUserId);
                }
            }
        }

        // Phase 3: Batch-check mutual follow status
        Set<String> otherUserIds =
                roomToOtherUser.values().stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> viewerFollows = followService.filterFollowing(principal.id(), otherUserIds);
        Set<String> followViewer = followService.filterFollowers(principal.id(), otherUserIds);

        Map<DirectMessageChatRoomGraphQLDto, Boolean> result = new HashMap<>();
        for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
            String otherUserId = roomToOtherUser.get(room);
            boolean canMsg =
                    otherUserId != null && viewerFollows.contains(otherUserId) && followViewer.contains(otherUserId);
            result.put(room, canMsg);
        }
        return result;
    }
}
