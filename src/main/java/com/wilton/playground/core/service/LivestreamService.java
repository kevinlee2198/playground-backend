package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.data.domain.Window;

public interface LivestreamService {
    Window<Livestream> getLivestreamsForGame(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    Livestream startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal);

    Livestream endLivestream(EndLivestreamRequest request, PlaygroundPrincipal principal);

    Livestream updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal);

    /**
     * Ends all active livestreams for the given game.
     * This is a system-initiated side effect; no authorization check is performed.
     */
    void endLivestreamsByGame(Long gameId);

    /**
     * Ends the active livestream (if any) for a specific user in a specific game.
     * This is a system-initiated side effect; no authorization check is performed.
     */
    void endLivestreamByUserAndGame(String userId, Long gameId);
}
