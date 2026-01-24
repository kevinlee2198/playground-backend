package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.AcceptFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.AcceptFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.controller.dto.FriendshipGraphQLDto;
import com.wilton.playground.user.controller.dto.SendFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.SendFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfriendResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.service.FriendshipService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FriendController {
    private final FriendshipService friendshipService;
    private final ConversionService conversionService;

    @Autowired
    public FriendController(FriendshipService friendshipService, ConversionService conversionService) {
        this.friendshipService = friendshipService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<FriendshipGraphQLDto> friendships(
            @Argument FriendshipFilterInput input,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());
        Limit limit = Limit.of(subrange.count().orElse(20));
        Sort sort = Sort.by("id");

        return friendshipService
                .getFriendships(input, new Scrollable(position, limit, sort), principal)
                .map(friendship -> conversionService.convert(friendship, FriendshipGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public SendFriendRequestResponseGraphQLDto sendFriendRequest(
            @Argument SendFriendRequestInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Friendship friendship = friendshipService.friend(input.userId(), principal);
        SendFriendRequestResponseGraphQLDto response = new SendFriendRequestResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AcceptFriendRequestResponseGraphQLDto acceptFriendRequest(
            @Argument AcceptFriendRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Friendship friendship = friendshipService.acceptFriendRequest(input.requesterId(), principal);
        AcceptFriendRequestResponseGraphQLDto response = new AcceptFriendRequestResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeclineFriendRequestResponseGraphQLDto declineFriendRequest(
            @Argument DeclineFriendRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Friendship friendship = friendshipService.declineFriendRequest(input.requesterId(), principal);
        DeclineFriendRequestResponseGraphQLDto response = new DeclineFriendRequestResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UnfriendResponseGraphQLDto unfriend(
            @Argument UnfriendRequestInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Optional<Friendship> deletedFriendship = friendshipService.unfriend(input.userId(), principal);
        UnfriendResponseGraphQLDto response = new UnfriendResponseGraphQLDto();
        deletedFriendship.ifPresent(friendship ->
                response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class)));
        return response;
    }

    @BatchMapping(typeName = "PlaygroundUser")
    public Map<UserGraphQLDto, FriendshipGraphQLDto> friendship(
            List<UserGraphQLDto> users, @ContextValue PlaygroundPrincipal principal) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<String, Friendship> friendshipByUserId = new HashMap<>();

        boolean hasNext;
        do {
            Window<Friendship> friendships =
                    friendshipService.getFriendships(userIds, new Scrollable(position, limit, sort), principal);
            hasNext = friendships.hasNext();
            if (hasNext) {
                position = friendships.positionAt(friendships.size() - 1);
            }
            friendships.stream().forEach(friendship -> {
                if (!friendship.getRequester().getId().equals(principal.id())) {
                    friendshipByUserId.put(friendship.getAddressee().getId(), friendship);
                } else {
                    friendshipByUserId.put(friendship.getRequester().getId(), friendship);
                }
            });
        } while (hasNext);

        Map<UserGraphQLDto, FriendshipGraphQLDto> mapping = new HashMap<>();
        for (UserGraphQLDto source : users) {
            Friendship friendship = friendshipByUserId.get(source.getId());
            if (friendship != null) {
                mapping.put(source, conversionService.convert(friendship, FriendshipGraphQLDto.class));
            }
        }

        return mapping;
    }
}
