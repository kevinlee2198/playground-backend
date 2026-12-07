package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.LogGameRequest;
import java.util.Optional;
import java.util.UUID;

public interface GameRecordingService {

    Game logGame(LogGameRequest request, PlaygroundPrincipal principal);

    Optional<Game> findLoggedGame(Long recorderId, UUID requestId, PlaygroundPrincipal principal);
}
