package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameFinalizationHook;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class GameResultFinalizationHook implements GameFinalizationHook {

    private static final Logger log = LoggerFactory.getLogger(GameResultFinalizationHook.class);

    private final GameResultRepository gameResultRepository;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameOutcomeService gameOutcomeService;

    @Autowired
    public GameResultFinalizationHook(
            GameResultRepository gameResultRepository,
            GameResultAuditRepository gameResultAuditRepository,
            GameOutcomeService gameOutcomeService) {
        this.gameResultRepository = gameResultRepository;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameOutcomeService = gameOutcomeService;
    }

    @Override
    public void beforeUnfinalize(Long gameId, Long actorId) {
        GameResult row = gameResultRepository.findWithLockById(gameId).orElse(null);
        if (row == null || row.getConfirmedAt() == null || row.getForfeitWinnerTeamInstanceId() != null) {
            return;
        }
        Long winnerTeamInstanceId = gameOutcomeService.getGameWinner(gameId).orElse(null);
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
