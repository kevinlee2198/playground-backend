package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import com.wilton.playground.api.game.service.LivestreamApiService;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.LivestreamService;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class LivestreamApiServiceImpl implements LivestreamApiService {
    private final LivestreamService livestreamService;
    private final ConversionService conversionService;

    @Autowired
    public LivestreamApiServiceImpl(LivestreamService livestreamService, ConversionService conversionService) {
        this.livestreamService = livestreamService;
        this.conversionService = conversionService;
    }

    @Override
    public LivestreamDto.Response.Full getLivestream(Long gameId, String streamer) {
        return livestreamService.getLivestream(gameId, streamer)
                .map(Livestream -> conversionService.convert(livestreamService, LivestreamDto.Response.Full.class))
                .orElseThrow(() -> new ResourceNotFoundException("livestream", "game_id, streamer", gameId + ", " + streamer));
    }

    @Override
    public Page<LivestreamDto.Response.Full> getLivestreamsByGameIds(List<Long> gameIds, Pageable pageable) {
        return livestreamService.getLivestreamsByGameIds(gameIds, pageable)
                .map(livestream -> conversionService.convert(livestream, LivestreamDto.Response.Full.class));
    }

    @Override
    public LivestreamDto.Response.Full saveLivestream(Jwt principal, LivestreamDto.Request.Save saveLivestreamRequest) {
        LivestreamSaveRequest saveRequest = conversionService.convert(saveLivestreamRequest, LivestreamSaveRequest.class);
        return conversionService.convert(livestreamService.saveLivestream(principal, saveRequest), LivestreamDto.Response.Full.class);
    }

    @Override
    public LivestreamDto.Response.Full endLivestream(Jwt principal, Long gameId) {
        return conversionService.convert(livestreamService.endLivestream(principal, gameId), LivestreamDto.Response.Full.class);
    }
}
