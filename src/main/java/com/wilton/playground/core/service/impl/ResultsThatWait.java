package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.domain.ComingGames;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * The games {@code g} whose result waits for the person {@code :viewerUserId}. Who on a roster may send or confirm a
 * score repeats the rules {@code report} and {@code confirm} of {@code game_result.yaml}, because
 * {@code SqlQueryPlanAdapter} does not translate their {@code exists} over the teams.
 * {@code ResultsThatWaitIntegrationTest} compares the two.
 */
final class ResultsThatWait {

    private static final Duration REMINDED_FOR = Duration.ofDays(14);

    private static final String BEGUN_LATELY = "g.game_status IN ('SCHEDULED', 'IN_PROGRESS', 'COMPLETE') AND NOT ("
            + ComingGames.SQL + ") AND " + GameQueryBuilder.PLAYED_AT + " >= :resultsSince";

    private static final String NOT_ARCHIVED =
            "NOT EXISTS (SELECT 1 FROM community c WHERE c.archived_at IS NOT NULL AND (c.id = g.group_id"
                    + " OR c.id = (SELECT s.league_id FROM season s WHERE s.id = g.season_id)))";

    private static final String ROSTERS = "(SELECT tp.team_id, tp.captain, p.user_id FROM league_team_player tp"
            + " JOIN league_team t ON t.id = tp.team_id AND t.archived_at IS NULL"
            + " JOIN person p ON p.id = tp.person_id"
            + " WHERE tp.ended_at IS NULL AND p.user_id IS NOT NULL)";

    private static final String VIEWER = " AND m.user_id = :viewerUserId";

    private static final String VIEWER_IS_ON_A_ROSTER = onARosterOfTheGame(VIEWER);

    private static final String NO_PLAYER_MAY_SEND = "NOT " + onARosterOfTheGame("");

    private static final String MAY_CONFIRM = " AND m.captain AND m.user_id IS DISTINCT FROM r.reported_by_id"
            + " AND NOT EXISTS (SELECT 1 FROM game_side rs JOIN " + ROSTERS + " o ON o.team_id = rs.league_team_id"
            + " WHERE rs.id = r.reported_side_id AND o.user_id = m.user_id)";

    private static final String VIEWER_MAY_CONFIRM_AS_A_CAPTAIN = onARosterOfTheGame(VIEWER + MAY_CONFIRM);

    private static final String NO_CAPTAIN_MAY_CONFIRM = "NOT " + onARosterOfTheGame(MAY_CONFIRM);

    private static final String NOTHING_SENT = "NOT EXISTS (SELECT 1 FROM game_result r WHERE r.id = g.id"
            + " AND (r.reported_at IS NOT NULL OR r.confirmed_at IS NOT NULL))";

    private ResultsThatWait() {}

    static SqlFragment forTheViewer(SqlFragment runByThem, Instant now) {
        String runs = "(" + runByThem.sql() + ")";
        String elsewhere = "g.season_id IS NULL AND g.game_status <> 'COMPLETE' AND " + runs;
        String toSend =
                NOTHING_SENT + " AND (" + VIEWER_IS_ON_A_ROSTER + " OR " + runs + " AND " + NO_PLAYER_MAY_SEND + ")";
        String toConfirm = "r.reported_at IS NOT NULL AND (" + VIEWER_MAY_CONFIRM_AS_A_CAPTAIN + " OR " + runs + " AND "
                + NO_CAPTAIN_MAY_CONFIRM + ")";
        String toSettle = "r.objected_at IS NOT NULL AND " + runs;
        String toConfirmOrSettle = "EXISTS (SELECT 1 FROM game_result r WHERE r.id = g.id AND r.confirmed_at IS NULL"
                + " AND (" + toConfirm + " OR " + toSettle + "))";
        Map<String, Object> parameters = new HashMap<>(runByThem.parameters());
        parameters.put("now", now);
        parameters.put("resultsSince", now.minus(REMINDED_FOR));
        return new SqlFragment(
                "(" + BEGUN_LATELY + " AND " + NOT_ARCHIVED + " AND (" + elsewhere + " OR g.season_id IS NOT NULL AND ("
                        + toSend + " OR " + toConfirmOrSettle + ")))",
                parameters);
    }

    private static String onARosterOfTheGame(String condition) {
        return "EXISTS (SELECT 1 FROM game_side s JOIN " + ROSTERS + " m ON m.team_id = s.league_team_id"
                + " WHERE s.game_id = g.id" + condition + ")";
    }
}
