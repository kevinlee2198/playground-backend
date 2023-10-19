package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Livestream;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;

import java.util.Optional;

public interface LivestreamService {
    /**
     * Get a livestream
     * @param gameId the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the livestream
     */
    Optional<Livestream> getLivestream(Long gameId, String streamer);

    /**
     * Saves a livestream
     * The game that is being streamed must be in the LIVE status
     * @param livestreamSaveRequest the livestream to be saved
     * @return the saved livestream
     */
    Livestream saveLivestream(LivestreamSaveRequest livestreamSaveRequest);

    /**
     * Ends a livestream
     * @param gameId the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the saved livestream
     */
    Livestream endLivestream(Long gameId, String streamer);
}
