package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Livestream;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;

import java.util.Optional;

public interface LivestreamService {
    Optional<Livestream> getLivestream(Long gameId, String streamer);

    Livestream saveLivestream(LivestreamSaveRequest livestreamSaveRequest);
}
