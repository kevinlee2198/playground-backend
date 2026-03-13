package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.LivestreamNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.EndLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.EndLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartLivestreamResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateLivestreamInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateLivestreamResponseGraphQLDto;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LivestreamController {
    private final LivestreamService livestreamService;
    private final ConversionService conversionService;

    @Autowired
    public LivestreamController(LivestreamService livestreamService, ConversionService conversionService) {
        this.livestreamService = livestreamService;
        this.conversionService = conversionService;
    }

    @SchemaMapping(typeName = "Game", field = "livestreams")
    public Window<LivestreamGraphQLDto> livestreams(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();

        Window<Livestream> livestreams = livestreamService.getLivestreamsForGame(
                game.getId(), new Scrollable(position, limit, sort), principal, blockedUserContext);
        return livestreams.map(livestream -> conversionService.convert(livestream, LivestreamGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startLivestream(
            @Argument StartLivestreamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Livestream livestream = livestreamService.startLivestream(
                    conversionService.convert(input, StartLivestreamRequest.class), playgroundPrincipal);
            StartLivestreamResponseGraphQLDto response = new StartLivestreamResponseGraphQLDto();
            response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            if ("game".equals(e.getResourceName())) {
                return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
            }
            throw e;
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endLivestream(
            @Argument EndLivestreamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Livestream livestream = livestreamService.endLivestream(
                    conversionService.convert(input, EndLivestreamRequest.class), playgroundPrincipal);
            EndLivestreamResponseGraphQLDto response = new EndLivestreamResponseGraphQLDto();
            response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new LivestreamNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLivestream(
            @Argument UpdateLivestreamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Livestream livestream = livestreamService.updateLivestream(
                    conversionService.convert(input, UpdateLivestreamRequest.class), playgroundPrincipal);
            UpdateLivestreamResponseGraphQLDto response = new UpdateLivestreamResponseGraphQLDto();
            response.setLivestream(conversionService.convert(livestream, LivestreamGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new LivestreamNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }
}
