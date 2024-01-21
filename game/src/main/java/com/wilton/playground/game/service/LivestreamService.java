package com.wilton.playground.game.service;

import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface LivestreamService {
    /**
     * Get a livestream
     * @param gameId the ID of the game that is being streamed
     * @param streamer the email of the user streaming the game
     * @return the livestream
     */
    Optional<Livestream> getLivestream(Long gameId, String streamer);

    /**
     * Get all livestreams associated with certain games
     * @param gameIds the games to get livestreams for
     * @return livestreams for the games
     */
    Map<Long, List<Livestream>> getLivestreamsByGameIds(Set<Long> gameIds);

    /**
     * Get all livestreams associated with certain games
     * @param gameIds the games to get livestreams for
     * @param pageable the page of data
     * @return page of livestream data
     */
    Page<Livestream> getLivestreamsByGameIds(List<Long> gameIds, Pageable pageable);

    /**
     * Saves a livestream
     * The game that is being streamed must be in the LIVE status
     *
     * @param principal the user who is saving the livestream
     * @param livestreamSaveRequest the livestream to be saved
     * @return the saved livestream
     */
    Livestream saveLivestream(Jwt principal, LivestreamSaveRequest livestreamSaveRequest);

    /**
     * Ends a livestream
     *
     * @param principal the user who is ending the livestream
     * @param gameId the ID of the game that is being streamed
     * @return the saved livestream
     */
    Livestream endLivestream(Jwt principal, Long gameId);
}
