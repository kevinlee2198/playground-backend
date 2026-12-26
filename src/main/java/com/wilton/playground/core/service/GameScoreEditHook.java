package com.wilton.playground.core.service;

import java.util.Map;

/**
 * Extension point that lets another module record, or refuse, a manager's team-score edit on a FINALIZED
 * league game without core depending on that module.
 *
 * <p>Implementations run synchronously, inside the edit's transaction, after the new scores are written. A
 * thrown exception rolls the edit back. A typed hook is used instead of the {@code GameScoreUpdatedEvent}
 * listener because the event carries neither the actor nor the before/after scores, and an audit row must
 * commit or roll back together with the edit (same rationale as {@link GameFinalizationHook}).
 *
 * <p>Called with the game row lock held (taken before any score is written).
 */
public interface GameScoreEditHook {

    /**
     * Called once per game after a team-score edit on a FINALIZED league game changed at least one score.
     *
     * @param gameId the edited game
     * @param actorId the user who edited the score
     * @param scoresBefore team instance id to aggregate score before the edit, only for teams that had a score
     * @param scoresAfter team instance id to aggregate score after the edit, only for teams that have a score
     */
    void afterTeamScoreEdit(Long gameId, Long actorId, Map<Long, Integer> scoresBefore, Map<Long, Integer> scoresAfter);
}
