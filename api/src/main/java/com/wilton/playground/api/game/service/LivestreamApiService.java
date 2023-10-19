package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;

public interface LivestreamApiService {
    LivestreamDto.Response.Full getLivestream(Long gameId, String streamer);

    LivestreamDto.Response.Full saveLivestream(String streamer, LivestreamDto.Request.Save saveLivestreamRequest);
}
