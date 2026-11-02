package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class GameMediaUploadGuard implements UploadTargetGuard {
    private static final Logger log = LoggerFactory.getLogger(GameMediaUploadGuard.class);

    private static final String GAME_ENTITY_NAME = "game";
    private static final String TARGET_NOT_ACCEPTING_MEDIA = "TARGET_NOT_ACCEPTING_MEDIA";

    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameMediaCreateCheck gameMediaCreateCheck;

    @Autowired
    public GameMediaUploadGuard(
            GameRepository gameRepository, GameService gameService, GameMediaCreateCheck gameMediaCreateCheck) {
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameMediaCreateCheck = gameMediaCreateCheck;
    }

    @Override
    public Set<UploadPurpose> purposes() {
        return Set.of(UploadPurpose.GAME_MEDIA);
    }

    @Override
    public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        Optional<Game> found = gameRepository.findById(targetId);
        if (found.isEmpty()) {
            return new UploadTargetDecision.NotFound();
        }
        Game game = found.get();

        if (!gameService.isReadable(game, principal)) {
            logDenied(principal, targetId, PlaygroundResourceAction.READ, "NOT_FOUND");
            return new UploadTargetDecision.NotFound();
        }
        if (!gameMediaCreateCheck.allows(game, principal)) {
            logDenied(principal, targetId, PlaygroundResourceAction.CREATE, "DENIED");
            return new UploadTargetDecision.Denied();
        }
        if (!GameMediaService.MEDIA_ADD_STATUSES.contains(game.getGameStatus())) {
            return new UploadTargetDecision.Unavailable(TARGET_NOT_ACCEPTING_MEDIA);
        }
        return new UploadTargetDecision.Allowed();
    }

    private static void logDenied(
            PlaygroundPrincipal principal, Long gameId, PlaygroundResourceAction action, String outcome) {
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                GAME_ENTITY_NAME,
                gameId,
                action,
                outcome);
    }
}
