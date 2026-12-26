package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FeedController {

    private final FollowingActivityFeedService feedService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    FeedController(FollowingActivityFeedService feedService, GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.feedService = feedService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<GameGraphQLDto> followingActivityFeed(
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {

        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<Game> games = feedService.getFollowingActivityFeed(
                new Scrollable(position, limit, Sort.unsorted()), principal, blockedUserContext);
        Map<Long, GameGraphQLDto> dtosById = gameGraphQLDtoFactory.createMap(games.getContent());
        return games.map(game -> {
            GameGraphQLDto dto = dtosById.get(game.getId());
            dto.setLinkAuthorized(true);
            return dto;
        });
    }
}
