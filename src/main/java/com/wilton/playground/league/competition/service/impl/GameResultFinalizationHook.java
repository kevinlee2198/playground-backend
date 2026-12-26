package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameFinalizationHook;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameResultFinalizationHook implements GameFinalizationHook {

    private static final Logger log = LoggerFactory.getLogger(GameResultFinalizationHook.class);

    private final GameResultRepository gameResultRepository;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameScoreService gameScoreService;

    @Autowired
    GameResultFinalizationHook(
            GameResultRepository gameResultRepository,
            GameResultAuditRepository gameResultAuditRepository,
            GameScoreService gameScoreService) {
        this.gameResultRepository = gameResultRepository;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameScoreService = gameScoreService;
    }

    @Override
    public void beforeUnfinalize(Long gameId, Long actorId) {
        GameResult row = gameResultRepository.findWithLockById(gameId).orElse(null);
        if (row == null || row.getConfirmedAt() == null || row.getForfeitWinnerTeamInstanceId() != null) {
            return;
        }
        GameScoreResult result = gameScoreService.resultsOf(List.of(gameId)).get(gameId);
        Long winnerTeamInstanceId = result instanceof Winner(Long teamInstanceId) ? teamInstanceId : null;
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.UNFINALIZE,
                actorId,
                null,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(row, winnerTeamInstanceId)));
        row.setConfirmedById(null);
        row.setConfirmedAt(null);
        gameResultRepository.save(row);
        log.info("Game {} result confirmation cleared by unfinalize (actor {})", gameId, actorId);
    }
}
