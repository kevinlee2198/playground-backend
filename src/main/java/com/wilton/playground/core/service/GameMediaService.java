package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameMediaService {

    Set<GameStatus> MEDIA_ADD_STATUSES =
            Collections.unmodifiableSet(EnumSet.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE, GameStatus.FINALIZED));

    UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal);

    GameMedia addGameMediaLink(UrlResolutionResult resolution, Long gameId, PlaygroundPrincipal principal);

    GameMedia confirmUploadedMedia(Long resourceId, PlaygroundPrincipal principal);

    void deleteGameMedia(Long id, PlaygroundPrincipal principal);

    Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
