package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.resource.service.CleanUpload;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface GameMediaService {

    UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal);

    GameMedia addGameMediaLink(UrlResolutionResult resolution, Long gameId, PlaygroundPrincipal principal);

    GameMedia confirmUploadedMedia(CleanUpload upload, PlaygroundPrincipal principal);

    Optional<GameMedia> findConfirmedMedia(Long resourceId, PlaygroundPrincipal principal);

    void deleteGameMedia(Long id, PlaygroundPrincipal principal);

    Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
