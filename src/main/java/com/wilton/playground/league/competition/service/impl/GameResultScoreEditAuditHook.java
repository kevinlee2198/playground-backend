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

/**
 * Records a {@code SCORE_EDIT} audit row when a manager edits the team scores of a FINALIZED league game whose
 * result is confirmed. Captains are not notified (PO decision Q4). Runs inside the edit's transaction, so the
 * audit row commits or rolls back with the score change.
 *
 * <p>Locking: the result row is read without a lock and never mutated. The audit INSERT does take Postgres
 * foreign-key {@code FOR KEY SHARE} locks on the game and winner team_instance rows, and it runs after the edit
 * already holds the team metadata row lock. A writer that holds the game lock and then writes team metadata
 * must not assume this path is lock-free.
 */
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
        // A forfeit row is confirmed by construction but its game is FORFEITED, not FINALIZED; the forfeit
        // winner marks it, so it is never audited here.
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

    /**
     * Same rule as {@code GameOutcomeServiceImpl.resolveWinner}: exactly two team instances and unequal scores;
     * otherwise there is no winner.
     */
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
