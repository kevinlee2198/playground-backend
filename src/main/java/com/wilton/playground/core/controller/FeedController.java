package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FeedController {

    private final FollowingActivityFeedService feedService;
    private final GameMetadataService gameMetadataService;
    private final ConversionService conversionService;

    @Autowired
    public FeedController(
            FollowingActivityFeedService feedService,
            GameMetadataService gameMetadataService,
            ConversionService conversionService) {
        this.feedService = feedService;
        this.gameMetadataService = gameMetadataService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<GameGraphQLDto> followingActivityFeed(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {

        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return feedService
                .getFollowingActivityFeed(new Scrollable(position, limit, Sort.unsorted()), principal)
                .map(game -> {
                    GameGraphQLDto dto = conversionService.convert(game, GameGraphQLDto.class);
                    dto.setParticipationType(
                            gameMetadataService.getGameMetadata(game).getParticipationType());
                    return dto;
                });
    }
}
