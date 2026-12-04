package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class GameResultScoreEditAuditHook implements GameScoreEditHook {

    private static final Logger log = LoggerFactory.getLogger(GameResultScoreEditAuditHook.class);

    private final GameResultRepository gameResultRepository;
    private final GameResultAuditRepository gameResultAuditRepository;

    @Autowired
    public GameResultScoreEditAuditHook(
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
        Long winnerBefore = winnerOf(scoresBefore);
        Long winnerAfter = winnerOf(scoresAfter);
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

    private static @Nullable Long winnerOf(Map<Long, Integer> scores) {
        if (scores.size() != 2) {
            return null;
        }
        List<Map.Entry<Long, Integer>> entries = List.copyOf(scores.entrySet());
        int first = entries.get(0).getValue();
        int second = entries.get(1).getValue();
        if (first == second) {
            return null;
        }
        return first > second ? entries.get(0).getKey() : entries.get(1).getKey();
    }

    private static Map<String, Integer> byStringKey(Map<Long, Integer> scores) {
        Map<String, Integer> out = new HashMap<>();
        scores.forEach((teamInstanceId, score) -> out.put(String.valueOf(teamInstanceId), score));
        return out;
    }
}
