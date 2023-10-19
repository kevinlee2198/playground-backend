package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;

public interface LivestreamApiService {
    /**
     * Get a livestream
     * @param gameId the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the livestream
     */
    LivestreamDto.Response.Full getLivestream(Long gameId, String streamer);

    /**
     * Saves a livestream
     * The game that is being streamed must be in the LIVE status
     * @param saveLivestreamRequest the livestream to be saved
     * @return the saved livestream
     */
    LivestreamDto.Response.Full saveLivestream(String streamer, LivestreamDto.Request.Save saveLivestreamRequest);

    /**
     * Ends a livestream
     * @param gameId the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the saved livestream
     */
    LivestreamDto.Response.Full endLivestream(Long gameId, String streamer);
}
