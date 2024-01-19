package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.EndLivestreamInput;
import com.wilton.playground.api.graphql.game.dto.EndLivestreamResponse;
import com.wilton.playground.api.graphql.game.dto.SaveLivestreamInput;
import com.wilton.playground.api.graphql.game.dto.SaveLivestreamResponse;
import com.wilton.playground.api.graphql.game.service.LivestreamMutation;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.game.service.LivestreamService;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@DgsComponent
public class LivestreamMutationImpl implements LivestreamMutation {
    private final LivestreamService livestreamService;
    private final ConversionService conversionService;

    @Autowired
    public LivestreamMutationImpl(LivestreamService livestreamService, ConversionService conversionService) {
        this.livestreamService = livestreamService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public SaveLivestreamResponse saveLivestream(@AuthenticationPrincipal Jwt principal, @InputArgument SaveLivestreamInput input) {
        LivestreamSaveRequest livestreamSaveRequest = conversionService.convert(input, LivestreamSaveRequest.class);
        return conversionService.convert(livestreamService.saveLivestream(principal, livestreamSaveRequest), SaveLivestreamResponse.class);
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public EndLivestreamResponse endLivestream(Jwt principal, EndLivestreamInput input) {
        Livestream livestream = livestreamService.endLivestream(principal, input.gameId());
        return conversionService.convert(livestream, EndLivestreamResponse.class);
    }
}
