package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameResultScoreEditAuditHook implements GameScoreEditHook {

    private static final Logger log = LoggerFactory.getLogger(GameResultScoreEditAuditHook.class);

    private final GameResultRepository gameResultRepository;
    private final GameResultAuditRepository gameResultAuditRepository;

    @Autowired
    GameResultScoreEditAuditHook(
            GameResultRepository gameResultRepository, GameResultAuditRepository gameResultAuditRepository) {
        this.gameResultRepository = gameResultRepository;
        this.gameResultAuditRepository = gameResultAuditRepository;
    }

    @Override
    public void afterTeamScoreEdit(
            Long gameId, Long actorId, Map<Long, Integer> scoresBefore, Map<Long, Integer> scoresAfter) {
        GameResult row = gameResultRepository.findById(gameId).orElse(null);
        if (row == null || row.getConfirmedAt() == null || row.getForfeitWinnerTeamInstanceId() != null) {
            return;
        }
        Set<Long> teamIds = new HashSet<>(scoresBefore.keySet());
        teamIds.addAll(scoresAfter.keySet());
        Long winnerBefore = winnerIdOf(GameScoreResult.between(teamIds, scoresBefore));
        Long winnerAfter = winnerIdOf(GameScoreResult.between(teamIds, scoresAfter));
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("scoresBefore", byStringKey(scoresBefore));
        snapshot.put("scoresAfter", byStringKey(scoresAfter));
        if (winnerBefore != null) {
            snapshot.put("winnerBefore", winnerBefore);
        }
        if (winnerAfter != null) {
            snapshot.put("winnerAfter", winnerAfter);
        }
        gameResultAuditRepository.save(
                GameResultAudit.of(gameId, GameResultAuditAction.SCORE_EDIT, actorId, null, winnerAfter, snapshot));
        log.info("Game {} confirmed result score edited (actor {})", gameId, actorId);
    }

    private static Long winnerIdOf(GameScoreResult result) {
        return result instanceof Winner(Long teamId) ? teamId : null;
    }

    private static Map<String, Integer> byStringKey(Map<Long, Integer> scores) {
        Map<String, Integer> out = new HashMap<>();
        scores.forEach((teamInstanceId, score) -> out.put(String.valueOf(teamInstanceId), score));
        return out;
    }
}
