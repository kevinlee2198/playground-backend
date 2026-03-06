package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.AcceptFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.AcceptFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.controller.dto.FriendshipGraphQLDto;
import com.wilton.playground.user.controller.dto.SendFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.SendFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnfriendResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.service.FriendshipService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CancelFriendRequestResponseGraphQLDto cancelFriendRequest(
            @Argument CancelFriendRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Friendship friendship = friendshipService.cancelFriendRequest(input.addresseeId(), principal);
        CancelFriendRequestResponseGraphQLDto response = new CancelFriendRequestResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public BlockUserResponseGraphQLDto blockUser(
            @Argument BlockUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Friendship friendship = friendshipService.blockUser(input.userId(), principal);
        BlockUserResponseGraphQLDto response = new BlockUserResponseGraphQLDto();
        response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UnblockUserResponseGraphQLDto unblockUser(
            @Argument UnblockUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Optional<Friendship> deletedFriendship = friendshipService.unblockUser(input.userId(), principal);
        UnblockUserResponseGraphQLDto response = new UnblockUserResponseGraphQLDto();
        deletedFriendship.ifPresent(friendship ->
                response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class)));
        return response;
    }

    @BatchMapping(typeName = "User")
    public Map<UserGraphQLDto, FriendshipGraphQLDto> friendship(
            List<UserGraphQLDto> users, @ContextValue PlaygroundPrincipal principal) {
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<UserGraphQLDto, FriendshipGraphQLDto> response = new HashMap<>();
        Map<String, UserGraphQLDto> usersById =
                users.stream().collect(Collectors.toMap(UserGraphQLDto::getId, Function.identity()));

        boolean hasNext;
        do {
            Window<Friendship> window = friendshipService.getFriendships(
                    usersById.keySet(), new Scrollable(position, limit, sort), principal);

            for (Friendship friendship : window) {
                String nonPrincipalUserId;
                if (!friendship.getRequester().getId().equals(principal.id())) {
                    nonPrincipalUserId = friendship.getRequester().getId();
                } else {
                    nonPrincipalUserId = friendship.getAddressee().getId();
                }
                response.put(
                        usersById.get(nonPrincipalUserId),
                        conversionService.convert(friendship, FriendshipGraphQLDto.class));
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }
}
