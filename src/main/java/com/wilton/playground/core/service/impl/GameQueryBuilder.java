package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class GameQueryBuilder {

    public record Result(String sql, Map<String, Object> parameters) {}

    static final String OWNER_NOT_IN_A_BLOCK_UNLESS_THE_VIEWER_PLAYS =
            ownerNotInABlock(" AND " + viewerDoesNotPlayIn("gm.game_id"));

    private GameQueryBuilder() {}

    static String viewerDoesNotPlayIn(String gameId) {
        return "NOT EXISTS (SELECT 1 FROM team_instance ti"
                + " JOIN team_instance_members tim ON tim.team_instance_id = ti.id"
                + " WHERE ti.game_id = " + gameId + " AND tim.user_id = :viewerUserId)"
                + " AND NOT EXISTS (SELECT 1 FROM individual_participant ip"
                + " WHERE ip.game_id = " + gameId + " AND ip.user_id = :viewerUserId)";
    }

    private static String ownerNotInABlock(String unlessTheViewerPlays) {
        return "NOT EXISTS (SELECT 1 FROM game_member gm"
                + " WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds)"
                + unlessTheViewerPlays + ")";
    }

    public static Optional<Result> build(
            QueryGameRequest request, SqlQueryPlanResult cerbosResult, Set<Long> blockedUserIds) {

        if (cerbosResult instanceof SqlQueryPlanResult.AlwaysDenied) {
            return Optional.empty();
        }

        boolean hasNearLocation = request.getNearLocation() != null;
        boolean hasBlockedUsers = blockedUserIds != null && !blockedUserIds.isEmpty();

        Map<String, Object> parameters = new HashMap<>();
        List<String> whereClauses = new ArrayList<>();

        boolean needsViewer = (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || Boolean.TRUE.equals(request.getInvitedToMe())
                        || Boolean.TRUE.equals(request.getMyGames())
                        || hasBlockedUsers)
                && request.getViewerUserId() != null;
        if (needsViewer) {
            parameters.put("viewerUserId", request.getViewerUserId());
        }

        if (request.getSportType() != null) {
            whereClauses.add("g.sport_type = :sportType");
            parameters.put("sportType", request.getSportType().name());
        }

        if (request.getStartAfter() != null) {
            whereClauses.add("g.start_date >= :startAfter");
            parameters.put("startAfter", request.getStartAfter());
        }
        if (request.getStartBefore() != null) {
            whereClauses.add("g.start_date <= :startBefore");
            parameters.put("startBefore", request.getStartBefore());
        }

        if (request.getGameStatuses() != null && !request.getGameStatuses().isEmpty()) {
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
            whereClauses.add(
                    "(EXISTS (SELECT 1 FROM team_instance_members tim JOIN team_instance ti ON ti.id = tim.team_instance_id"
                            + " WHERE ti.game_id = g.id AND tim.user_id = :userId)"
                            + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                            + " WHERE ip.game_id = g.id AND ip.user_id = :userId))");
            parameters.put("userId", request.getUserId());
        }

        if (Boolean.TRUE.equals(request.getInvitedToMe()) && request.getViewerUserId() != null) {
            whereClauses.add("EXISTS (SELECT 1 FROM game_invitation gi"
                    + " WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId AND gi.status = 'PENDING')");
        }

        if (Boolean.TRUE.equals(request.getMyGames()) && request.getViewerUserId() != null) {
            whereClauses.add("("
                    + "EXISTS (SELECT 1 FROM team_instance_members tim"
                    + " JOIN team_instance ti ON ti.id = tim.team_instance_id"
                    + " WHERE ti.game_id = g.id AND tim.user_id = :viewerUserId)"
                    + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                    + " WHERE ip.game_id = g.id AND ip.user_id = :viewerUserId)"
                    + " OR EXISTS (SELECT 1 FROM game_member gm"
                    + " WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)"
                    + " OR EXISTS (SELECT 1 FROM game_invitation gi"
                    + " WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId"
                    + " AND gi.status IN ('PENDING', 'ACCEPTED'))"
                    + ")");
        }

        if (hasNearLocation) {
            whereClauses.add("ST_DWithin(l.geo, ST_MakePoint(:lng, :lat)::geography, :radiusMeters)");
            parameters.put("lng", request.getNearLocation().longitude());
            parameters.put("lat", request.getNearLocation().latitude());
            parameters.put("radiusMeters", request.getNearLocation().radiusMeters());
        }

        if (cerbosResult instanceof SqlQueryPlanResult.Conditional conditional) {
            whereClauses.add(conditional.sql());
            parameters.putAll(conditional.parameters());
        }

        if (hasBlockedUsers) {
            whereClauses.add(
                    request.getViewerUserId() == null
                            ? ownerNotInABlock("")
                            : OWNER_NOT_IN_A_BLOCK_UNLESS_THE_VIEWER_PLAYS);
            parameters.put("blockedUserIds", blockedUserIds);
        }

        boolean personScoped = request.getViewerUserId() != null
                && (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || request.getUserId() != null
                        || Boolean.TRUE.equals(request.getInvitedToMe())
                        || Boolean.TRUE.equals(request.getMyGames()));
        if (!personScoped) {
            whereClauses.add("g.origin = 'PLANNED'");
        }

        // No DISTINCT: the location join is 1-to-1 and all subquery filters use EXISTS,
        // so duplicate rows cannot occur. Removing DISTINCT also lets PostgreSQL ORDER BY
        // expressions that are not in the select list (needed for keyset pagination on
        // computed distance).
        String select;
        if (hasNearLocation) {
            select = """
                    SELECT g.id, g.start_date AS startDate,
                           ST_Distance(l.geo, ST_MakePoint(:lng, :lat)::geography) AS distance
                    FROM game g
                    INNER JOIN location l ON l.id = g.location_id AND l.geo IS NOT NULL
                    """;
        } else {
            select = """
                    SELECT g.id, g.start_date AS startDate,
                           CAST(NULL AS double precision) AS distance
                    FROM game g
                    """;
        }

        String sql;
        if (whereClauses.isEmpty()) {
            sql = select.stripTrailing();
        } else {
            sql = select.stripTrailing() + "\nWHERE " + String.join("\nAND ", whereClauses);
        }

        return Optional.of(new Result(sql, parameters));
    }
}
