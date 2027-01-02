package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.util.Optional;
import java.util.UUID;

public interface GameRecordingService {

    String REQUEST_INDEX = "game_record_request_uidx";

    Game logGame(LogGameRequest request, PlaygroundPrincipal principal);

    /**
     * Saves a league game that was played without being planned, and sends its result as {@link GameResults} does for
     * this person. The caller holds the locks of the league and the season, and has checked that the person may add the
     * game and that the two teams are the season's.
     */
    Game logLeagueGame(
            LogLeagueGameRequest request,
            GameMetadataRequest format,
            String leagueTimeZone,
            PlaygroundPrincipal principal);

    /**
     * Refuses somebody who saved too many played games in the last hour, with {@code logGame} or to a league. A league
     * game does not count while its result is the one this person settled, as an admin's is at once.
     */
    void requireUnderTheHourlyLimit(Long recorderId);

    Optional<Game> findLoggedGame(Long recorderId, UUID requestId, PlaygroundPrincipal principal);
}
