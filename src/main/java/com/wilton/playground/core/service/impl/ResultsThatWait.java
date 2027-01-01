package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the score of a game {@code g} waits for from the person {@code :viewerUserId}. Who on a roster may send or
 * confirm a score repeats the rules {@code report} and {@code confirm} of {@code game_result.yaml}, because
 * {@code SqlQueryPlanAdapter} does not translate their {@code exists} over the teams.
 * {@code ResultsThatWaitIntegrationTest} compares the two.
 */
final class ResultsThatWait {

    private static final Duration REMINDED_FOR = Duration.ofDays(14);

    private static final String LATELY = GameQueryBuilder.PLAYED_AT + " >= :resultsSince";

    private static final String GAMES_PLAYED_LATELY = "SELECT g.id FROM game g WHERE " + LATELY;

    private static final String BEGUN = "g.game_status <> 'CANCELLED' AND NOT (" + ComingGames.SQL + ")";

    private static final String NOT_ARCHIVED =
            "NOT EXISTS (SELECT 1 FROM community c WHERE c.archived_at IS NOT NULL AND (c.id = g.group_id"
                    + " OR c.id = (SELECT s.league_id FROM season s WHERE s.id = g.season_id)))";

    private static final String ROSTERS = "(SELECT tp.team_id, tp.captain, p.user_id FROM league_team_player tp"
            + " JOIN league_team t ON t.id = tp.team_id AND t.archived_at IS NULL"
            + " JOIN person p ON p.id = tp.person_id"
            + " WHERE tp.ended_at IS NULL AND p.user_id IS NOT NULL)";

    private static final String IS_THE_VIEWER = " AND m.user_id = :viewerUserId";

    private static final String MAY_CONFIRM = " AND m.captain AND m.user_id IS DISTINCT FROM r.reported_by_id"
            + " AND NOT EXISTS (SELECT 1 FROM game_side rs JOIN " + ROSTERS + " o ON o.team_id = rs.league_team_id"
            + " WHERE rs.id = r.reported_side_id AND o.user_id = m.user_id)";

    private static final String VIEWER_MAY_SEND = somebodyOnARoster(IS_THE_VIEWER);

    private static final String A_PLAYER_MAY_SEND = somebodyOnARoster("");

    private static final String VIEWER_MAY_CONFIRM = somebodyOnARoster(IS_THE_VIEWER + MAY_CONFIRM);

    private static final String A_CAPTAIN_MAY_CONFIRM = somebodyOnARoster(MAY_CONFIRM);

    private ResultsThatWait() {}

    static SqlFragment forTheViewer(
            SqlFragment runByThem, CommunityAccess access, Set<Long> playsForTeamIds, Instant now) {
        SqlFragment step = stepOfTheViewer(runByThem, now);
        SqlFragment theirs = gamesTheyRunOrHaveATeamIn(access, playsForTeamIds);
        Map<String, Object> parameters = new HashMap<>(step.parameters());
        parameters.putAll(theirs.parameters());
        parameters.put("resultsSince", now.minus(REMINDED_FOR));
        return new SqlFragment(
                "g.id IN (" + theirs.sql() + ") AND " + LATELY + " AND " + step.sql() + " IS NOT NULL", parameters);
    }

    static SqlFragment stepOfTheViewer(SqlFragment runByThem, Instant now) {
        String step = "(SELECT CASE"
                + " WHEN g.season_id IS NULL THEN CASE WHEN g.game_status <> 'COMPLETE' AND v.runs THEN 'ENTER' END"
                + " WHEN r.confirmed_at IS NOT NULL THEN NULL"
                + " WHEN r.objected_at IS NOT NULL AND v.runs THEN 'DECIDE'"
                + " WHEN r.reported_at IS NOT NULL THEN CASE WHEN " + VIEWER_MAY_CONFIRM
                + " OR v.runs AND NOT " + A_CAPTAIN_MAY_CONFIRM + " THEN 'CONFIRM' END"
                + " WHEN " + VIEWER_MAY_SEND + " THEN CASE WHEN v.runs THEN 'ENTER' ELSE 'SEND' END"
                + " WHEN v.runs AND NOT " + A_PLAYER_MAY_SEND + " THEN 'ENTER' END"
                + " FROM (SELECT (" + runByThem.sql() + ") AS runs) v LEFT JOIN game_result r ON r.id = g.id"
                + " WHERE " + BEGUN + " AND " + NOT_ARCHIVED + ")";
        Map<String, Object> parameters = new HashMap<>(runByThem.parameters());
        parameters.put("now", now);
        return new SqlFragment(step, parameters);
    }

    // Changes no answer: without it PostgreSQL asks the rest of every game of the last two weeks, whoever plays in it.
    private static SqlFragment gamesTheyRunOrHaveATeamIn(CommunityAccess access, Set<Long> playsForTeamIds) {
        Map<String, Object> parameters = new HashMap<>();
        List<String> games = new ArrayList<>();
        games.add("SELECT gm.game_id FROM game_member gm WHERE gm.user_id = :viewerUserId");
        if (!playsForTeamIds.isEmpty()) {
            games.add("SELECT s.game_id FROM game_side s WHERE s.league_team_id IN (:viewerTeamIds)");
            parameters.put("viewerTeamIds", playsForTeamIds);
        }
        if (!access.adminLeagueIds().isEmpty()) {
            games.add(GAMES_PLAYED_LATELY + " AND g.season_id IN"
                    + " (SELECT s.id FROM season s WHERE s.league_id IN (:leagueIdsTheViewerRuns))");
            parameters.put("leagueIdsTheViewerRuns", access.adminLeagueIds());
        }
        if (!access.adminGroupIds().isEmpty()) {
            games.add(GAMES_PLAYED_LATELY + " AND g.group_id IN (:groupIdsTheViewerRuns)");
            parameters.put("groupIdsTheViewerRuns", access.adminGroupIds());
        }
        return new SqlFragment(String.join(" UNION ALL ", games), parameters);
    }

    private static String somebodyOnARoster(String condition) {
        return "EXISTS (SELECT 1 FROM game_side s JOIN " + ROSTERS + " m ON m.team_id = s.league_team_id"
                + " WHERE s.game_id = g.id" + condition + ")";
    }
}
