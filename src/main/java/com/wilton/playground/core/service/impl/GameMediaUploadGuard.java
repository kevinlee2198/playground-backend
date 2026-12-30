package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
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
class GameMediaUploadGuard implements UploadTargetGuard {
    private static final Logger log = LoggerFactory.getLogger(GameMediaUploadGuard.class);

    private static final String GAME_ENTITY_NAME = "game";

    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameActions gameActions;

    @Autowired
    GameMediaUploadGuard(GameRepository gameRepository, GameService gameService, GameActions gameActions) {
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameActions = gameActions;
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
            SecurityUtil.logDenied(
                    log, principal, GAME_ENTITY_NAME, targetId, PlaygroundResourceAction.READ, "NOT_FOUND");
            return new UploadTargetDecision.NotFound();
        }
        GameQuestion addMedia = GameQuestion.ofGame(targetId, GameAction.ADD_MEDIA);
        if (!gameActions.can(Set.of(addMedia), principal).get(addMedia)) {
            SecurityUtil.logDenied(
                    log, principal, GAME_ENTITY_NAME, targetId, PlaygroundResourceAction.CREATE, "DENIED");
            return new UploadTargetDecision.Denied();
        }
        return new UploadTargetDecision.Allowed();
    }
}
