package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.resource.domain.ResourceMetadata;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameMediaService {

    /**
     * Statuses in which game media (links and uploads) may be added. {@code Game.viewerCan.addMedia} reads the same
     * set, so flag and mutation cannot drift.
     */
    Set<GameStatus> MEDIA_ADD_STATUSES =
            Collections.unmodifiableSet(EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED));

    UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal);

    GameMedia addGameMediaLink(UrlResolutionResult resolution, Long gameId, PlaygroundPrincipal principal);

    GameMedia createGameMediaForUpload(ResourceMetadata resource, Long gameId, PlaygroundPrincipal principal);

    void deleteGameMedia(Long id, PlaygroundPrincipal principal);

    GameMedia startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal);

    GameMedia endLivestream(Long id, PlaygroundPrincipal principal);

    GameMedia updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal);

    GameMedia livestreamHeartbeat(Long id, PlaygroundPrincipal principal);

    void endLivestreamsByGame(Long gameId);

    void endLivestreamByUserAndGame(Long userId, Long gameId);

    Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
