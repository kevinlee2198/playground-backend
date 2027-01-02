package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.GameAudience;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.util.CollectionUtils;

final class GameQueryBuilder {

    public record Result(String sql, Map<String, Object> parameters) {}

    static final String PLAYED_AT = "COALESCE(g.started_at, g.start_date)";

    static final String PLANNED_OR_OF_A_LEAGUE = "(g.origin = 'PLANNED' OR g.season_id IS NOT NULL)";

    // Asks the column too, which changes no answer: PostgreSQL has no statistics on the CASE, takes "it IN (...)"
    // for one game in a hundred and then joins row by row.
    private static final String FOR_EVERYBODY =
            "g.visibility IN ('PUBLIC', 'PROTECTED') AND " + GameAudience.SQL + " <> 'PRIVATE'";

    private static final String LAST_PLAYED_AT = "COALESCE(g.ended_at, g.started_at, g.start_date)";

    private static final String NOT_OVER_OR_CANCELLED_TODAY =
            "(g.game_status IN ('SCHEDULED', 'IN_PROGRESS') AND " + PLAYED_AT + " > :aDayAgo"
                    + " OR g.game_status = 'CANCELLED' AND CAST(g.start_date AT TIME ZONE g.time_zone AS date)"
                    + " >= CAST(CAST(:now AS timestamptz) AT TIME ZONE g.time_zone AS date))";

    private static final String UNLESS_THEY_CANNOT_COME = " AND gp.answer IS DISTINCT FROM 'OUT'";

    private static final String UNLESS_THE_VIEWER_PLAYS_OR_ANSWERED =
            " AND NOT " + hasAPlace("viewerUserId", " AND (gp.plays OR gp.answer IS NOT NULL)");

    private static final String UNLESS_IN_A_GROUP_OF_THE_VIEWER =
            " AND (g.group_id IS NULL OR g.group_id NOT IN (:viewerGroupIds))";

    private static final String ASKED_AS_A_MEMBER =
            "g.group_id IN (:viewerGroupIds) AND NOT " + hasAPlace("viewerUserId");

    private GameQueryBuilder() {}

    static String playedBy(String userIdParameter) {
        return hasAPlace(userIdParameter, " AND gp.plays");
    }

    static String hasAPlace(String userIdParameter) {
        return hasAPlace(userIdParameter, "");
    }

    private static String hasAPlace(String userIdParameter, String condition) {
        return "EXISTS (SELECT 1 FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                + " WHERE gp.game_id = g.id AND p.user_id = :" + userIdParameter + condition + ")";
    }

    private static SqlFragment orAskedAsAMember(String inPerson, Set<Long> viewerGroupIds) {
        if (CollectionUtils.isEmpty(viewerGroupIds)) {
            return new SqlFragment(inPerson, Map.of());
        }
        return new SqlFragment(
                "(" + inPerson + " OR (" + ASKED_AS_A_MEMBER + "))", Map.of("viewerGroupIds", viewerGroupIds));
    }

    static SqlFragment ownerNotInABlock(
            String unlessTheViewerIsPartOfIt, Set<Long> viewerGroupIds, Set<Long> blockedUserIds) {
        Map<String, Object> parameters = new HashMap<>(Map.of("blockedUserIds", blockedUserIds));
        String exceptions = unlessTheViewerIsPartOfIt;
        if (!CollectionUtils.isEmpty(viewerGroupIds)) {
            exceptions += UNLESS_IN_A_GROUP_OF_THE_VIEWER;
            parameters.put("viewerGroupIds", viewerGroupIds);
        }
        return new SqlFragment(
                "NOT EXISTS (SELECT 1 FROM game_member gm"
                        + " WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds)"
                        + exceptions + ")",
                parameters);
    }

    static SqlFragment outsideBlocks(Long viewerUserId, Set<Long> viewerGroupIds, Set<Long> blockedUserIds) {
        if (CollectionUtils.isEmpty(blockedUserIds)) {
            return new SqlFragment("TRUE", Map.of());
        }
        if (viewerUserId == null) {
            return ownerNotInABlock("", viewerGroupIds, blockedUserIds);
        }
        SqlFragment outsideBlocks =
                ownerNotInABlock(UNLESS_THE_VIEWER_PLAYS_OR_ANSWERED, viewerGroupIds, blockedUserIds);
        Map<String, Object> parameters = new HashMap<>(outsideBlocks.parameters());
        parameters.put("viewerUserId", viewerUserId);
        return new SqlFragment(outsideBlocks.sql(), parameters);
    }

    public static Optional<Result> build(
            QueryGameRequest request,
            SqlQueryPlanResult cerbosResult,
            SqlFragment nearby,
            SqlFragment resultWaits,
            Set<Long> blockedUserIds) {

        if (cerbosResult instanceof SqlQueryPlanResult.AlwaysDenied) {
            return Optional.empty();
        }

        boolean hasNearLocation = nearby != null;
        boolean hasBlockedUsers = !CollectionUtils.isEmpty(blockedUserIds);

        Map<String, Object> parameters = new HashMap<>();
        List<String> whereClauses = new ArrayList<>();

        boolean needsViewer = (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || Boolean.TRUE.equals(request.getNotAnsweredByMe())
                        || Boolean.TRUE.equals(request.getMyGames())
                        || Boolean.TRUE.equals(request.getExpectsMe())
                        || resultWaits != null)
                && request.getViewerUserId() != null;
        if (needsViewer) {
            parameters.put("viewerUserId", request.getViewerUserId());
        }

        if (request.getSportType() != null) {
            whereClauses.add("g.sport_type = :sportType");
            parameters.put("sportType", request.getSportType().name());
        }

        if (request.getStartAfter() != null) {
            whereClauses.add(PLAYED_AT + " >= :startAfter");
            parameters.put("startAfter", request.getStartAfter());
        }
        if (request.getStartBefore() != null) {
            whereClauses.add(PLAYED_AT + " <= :startBefore");
            parameters.put("startBefore", request.getStartBefore());
        }

        if (request.getActiveAfter() != null) {
            whereClauses.add("(g.game_status = 'IN_PROGRESS' OR " + LAST_PLAYED_AT + " >= :activeAfter)");
            parameters.put("activeAfter", request.getActiveAfter());
        }

        if (!CollectionUtils.isEmpty(request.getGameStatuses())) {
            whereClauses.add("g.game_status IN (:gameStatuses)");
            parameters.put(
                    "gameStatuses",
                    request.getGameStatuses().stream().map(GameStatus::name).toList());
        }

        if (Boolean.TRUE.equals(request.getOrganizedByMe()) && request.getViewerUserId() != null) {
            whereClauses.add(
                    "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
        }

        if (request.getUserId() != null) {
            whereClauses.add(playedBy("userId"));
            parameters.put("userId", request.getUserId());
        }

        if (Boolean.TRUE.equals(request.getNotAnsweredByMe()) && request.getViewerUserId() != null) {
            whereClauses.add(ComingGames.SQL);
            parameters.put("now", Instant.now());
            SqlFragment notAnswered = orAskedAsAMember(
                    hasAPlace("viewerUserId", " AND gp.answer IS NULL AND NOT gp.plays"), request.getViewerGroupIds());
            whereClauses.add(notAnswered.sql());
            parameters.putAll(notAnswered.parameters());
        }

        if (Boolean.TRUE.equals(request.getExpectsMe()) && request.getViewerUserId() != null) {
            Instant now = Instant.now();
            whereClauses.add(NOT_OVER_OR_CANCELLED_TODAY);
            parameters.put("now", now);
            parameters.put("aDayAgo", now.minus(Duration.ofDays(1)));
            SqlFragment expected =
                    orAskedAsAMember(hasAPlace("viewerUserId", UNLESS_THEY_CANNOT_COME), request.getViewerGroupIds());
            whereClauses.add(expected.sql());
            parameters.putAll(expected.parameters());
        }

        if (Boolean.TRUE.equals(request.getMyGames()) && request.getViewerUserId() != null) {
            String theirs = hasAPlace("viewerUserId", UNLESS_THEY_CANNOT_COME)
                    + " OR EXISTS (SELECT 1 FROM game_member gm"
                    + " WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)";
            if (!CollectionUtils.isEmpty(request.getViewerGroupIds())) {
                Instant now = Instant.now();
                theirs += " OR (" + NOT_OVER_OR_CANCELLED_TODAY + " AND " + ASKED_AS_A_MEMBER + ")";
                parameters.put("now", now);
                parameters.put("aDayAgo", now.minus(Duration.ofDays(1)));
                parameters.put("viewerGroupIds", request.getViewerGroupIds());
            }
            whereClauses.add("(" + theirs + ")");
        }

        if (resultWaits != null) {
            whereClauses.add(resultWaits.sql());
            parameters.putAll(resultWaits.parameters());
        }

        if (request.getVenueId() != null) {
            SqlFragment atVenue = GamesAtVenues.isAt(request.getVenueId());
            whereClauses.add(atVenue.sql());
            parameters.putAll(atVenue.parameters());
        }

        if (hasNearLocation) {
            whereClauses.add(nearby.sql());
            parameters.putAll(nearby.parameters());
        }

        if (cerbosResult instanceof SqlQueryPlanResult.Conditional conditional) {
            whereClauses.add(conditional.sql());
            parameters.putAll(conditional.parameters());
        }

        if (hasBlockedUsers && resultWaits == null) {
            SqlFragment outsideBlocks =
                    outsideBlocks(request.getViewerUserId(), request.getViewerGroupIds(), blockedUserIds);
            whereClauses.add(outsideBlocks.sql());
            parameters.putAll(outsideBlocks.parameters());
        }

        boolean personScoped = needsViewer || (request.getViewerUserId() != null && request.getUserId() != null);
        if (!personScoped) {
            whereClauses.add(request.getVenueId() == null ? FOR_EVERYBODY : PLANNED_OR_OF_A_LEAGUE);
        }

        // No DISTINCT: PostgreSQL would then refuse to ORDER BY an expression that is not in the select list, which
        // keyset pagination on the distance needs.
        String select = """
                SELECT g.id, %s AS playedAt,
                       %s AS distance,
                       g.origin = 'LOGGED' AS logged
                FROM %s g
                """.formatted(
                        PLAYED_AT,
                        hasNearLocation ? NearbyGames.distance() : "CAST(NULL AS double precision)",
                        hasNearLocation ? NearbyGames.gamesWithTheirPoint() : "game");

        String sql;
        if (whereClauses.isEmpty()) {
            sql = select.stripTrailing();
        } else {
            sql = select.stripTrailing() + "\nWHERE " + String.join("\nAND ", whereClauses);
        }

        return Optional.of(new Result(sql, parameters));
    }
}
