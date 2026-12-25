package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameResultScoreEditAuditHook implements GameScoreEditHook {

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
        if (!(resultOf(scoresAfter) instanceof Winner(Long winnerAfter))) {
            throw new InputNotAcceptedException();
        }
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("scoresBefore", byStringKey(scoresBefore));
        snapshot.put("scoresAfter", byStringKey(scoresAfter));
        if (resultOf(scoresBefore) instanceof Winner(Long winnerBefore)) {
            snapshot.put("winnerBefore", winnerBefore);
        }
        snapshot.put("winnerAfter", winnerAfter);
        gameResultAuditRepository.save(
                GameResultAudit.of(gameId, GameResultAuditAction.SCORE_EDIT, actorId, null, winnerAfter, snapshot));
    }

    private static GameScoreResult resultOf(Map<Long, Integer> scores) {
        return GameScoreResult.between(scores.keySet(), scores);
    }

    private static Map<String, Integer> byStringKey(Map<Long, Integer> scores) {
        Map<String, Integer> out = new HashMap<>();
        scores.forEach((teamInstanceId, score) -> out.put(String.valueOf(teamInstanceId), score));
        return out;
    }
}
