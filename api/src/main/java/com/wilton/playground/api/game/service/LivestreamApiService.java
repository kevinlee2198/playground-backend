package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

public interface LivestreamApiService {
    /**
     * Get a livestream
     *
     * @param gameId   the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the livestream
     */
    LivestreamDto.Response.Full getLivestream(Long gameId, String streamer);

    /**
     * Get all livestreams associated with certain games
     *
     * @param gameIds  the games to get livestreams for
     * @param pageable the page of data
     * @return page of livestream data
     */
    Page<LivestreamDto.Response.Full> getLivestreamsByGameIds(List<Long> gameIds, Pageable pageable);

    /**
     * Saves a livestream
     * The game that is being streamed must be in the LIVE status
     *
     * @param principal             the user saving the livestream
     * @param saveLivestreamRequest the livestream to be saved
     * @return the saved livestream
     */
    LivestreamDto.Response.Full saveLivestream(Jwt principal, LivestreamDto.Request.Save saveLivestreamRequest);

    /**
     * Ends a livestream
     *
     * @param principal the user ending the livestream
     * @param gameId    the ID of the game that is being streamed
     * @return the saved livestream
     */
    LivestreamDto.Response.Full endLivestream(Jwt principal, Long gameId);
}
