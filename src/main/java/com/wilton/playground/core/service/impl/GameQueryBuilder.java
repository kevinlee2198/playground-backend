package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GameQueryBuilder {

    public record Result(String sql, Map<String, Object> parameters) {}

    private GameQueryBuilder() {}

    public static Result build(QueryGameRequest request, SqlQueryPlanResult cerbosResult, Set<String> blockedUserIds) {

        if (cerbosResult instanceof SqlQueryPlanResult.AlwaysDenied) {
            return null;
        }

        boolean hasNearLocation = request.getNearLocationLatitude() != null
                && request.getNearLocationLongitude() != null
                && request.getNearLocationRadiusMeters() != null;

        Map<String, Object> parameters = new HashMap<>();
        List<String> whereClauses = new ArrayList<>();

        // Hoist viewerUserId binding to avoid silent parameter collision
        boolean needsViewer = (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || Boolean.TRUE.equals(request.getInvitedToMe())
                        || Boolean.TRUE.equals(request.getMyGames()))
                && request.getViewerUserId() != null;
        if (needsViewer) {
            parameters.put("viewerUserId", request.getViewerUserId());
        }

        // 1. Sport type filter
        if (request.getSportType() != null) {
            whereClauses.add("g.sport_type = :sportType");
            parameters.put("sportType", request.getSportType().name());
        }

        // 2. Date range filters
        if (request.getStartAfter() != null) {
            whereClauses.add("g.start_date >= :startAfter");
            parameters.put("startAfter", request.getStartAfter());
        }
        if (request.getStartBefore() != null) {
            whereClauses.add("g.start_date <= :startBefore");
            parameters.put("startBefore", request.getStartBefore());
        }

        // 3. Game status filter
        if (request.getGameStatus() != null) {
            whereClauses.add("g.game_status = :gameStatus");
            parameters.put("gameStatus", request.getGameStatus().name());
        }

        // 4. Organized by me filter
        if (Boolean.TRUE.equals(request.getOrganizedByMe()) && request.getViewerUserId() != null) {
            whereClauses.add(
                    "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
        }

        // 5. Player ID filter — both team and individual paths
        if (request.getPlayerId() != null) {
            whereClauses.add("(EXISTS (SELECT 1 FROM team_player tp JOIN team_instance ti ON ti.id = tp.team_id"
                    + " WHERE ti.game_id = g.id AND tp.player_id = :playerId)"
                    + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                    + " WHERE ip.game_id = g.id AND ip.player_id = :playerId))");
            parameters.put("playerId", request.getPlayerId());
        }

        // 6. Invited to me filter — PENDING only
        if (Boolean.TRUE.equals(request.getInvitedToMe()) && request.getViewerUserId() != null) {
            whereClauses.add("EXISTS (SELECT 1 FROM game_invitation gi"
                    + " WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId AND gi.status = 'PENDING')");
        }

        // 7. My games filter — OR of four subqueries
        if (Boolean.TRUE.equals(request.getMyGames()) && request.getViewerUserId() != null) {
            whereClauses.add("("
                    // Subquery A: viewer is a team player (via player.user_id)
                    + "EXISTS (SELECT 1 FROM team_instance ti"
                    + " JOIN team_player tp ON tp.team_id = ti.id"
                    + " JOIN player p ON p.id = tp.player_id"
                    + " WHERE ti.game_id = g.id AND p.user_id = :viewerUserId)"
                    // Subquery B: viewer is an individual participant (via player.user_id)
                    + " OR EXISTS (SELECT 1 FROM individual_participant ip"
                    + " JOIN player p2 ON p2.id = ip.player_id"
                    + " WHERE ip.game_id = g.id AND p2.user_id = :viewerUserId)"
                    // Subquery C: viewer is a game member
                    + " OR EXISTS (SELECT 1 FROM game_member gm"
                    + " WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)"
                    // Subquery D: viewer has PENDING or ACCEPTED invitation
                    + " OR EXISTS (SELECT 1 FROM game_invitation gi"
                    + " WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId"
                    + " AND gi.status IN ('PENDING', 'ACCEPTED'))"
                    + ")");
        }

        // 8. Near location filter
        if (hasNearLocation) {
            whereClauses.add("ST_DWithin(l.geo, ST_MakePoint(:lng, :lat)::geography, :radiusMeters)");
            parameters.put("lng", request.getNearLocationLongitude());
            parameters.put("lat", request.getNearLocationLatitude());
            parameters.put("radiusMeters", request.getNearLocationRadiusMeters());
        }

        // 9. Cerbos conditional
        if (cerbosResult instanceof SqlQueryPlanResult.Conditional conditional) {
            whereClauses.add(conditional.sql());
            parameters.putAll(conditional.parameters());
        }

        // 10. Blocked users filter
        if (blockedUserIds != null && !blockedUserIds.isEmpty()) {
            whereClauses.add("NOT EXISTS (SELECT 1 FROM game_member gm"
                    + " WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))");
            parameters.put("blockedUserIds", blockedUserIds);
        }

        // Assemble the SELECT
        String select;
        if (hasNearLocation) {
            select = """
                    SELECT DISTINCT g.id, g.start_date AS startDate,
                           ST_Distance(l.geo, ST_MakePoint(:lng, :lat)::geography) AS distance
                    FROM game g
                    INNER JOIN location l ON l.id = g.location_id AND l.geo IS NOT NULL
                    """;
        } else {
            select = """
                    SELECT DISTINCT g.id, g.start_date AS startDate
                    FROM game g
                    """;
        }

        // Assemble the WHERE clause
        String sql;
        if (whereClauses.isEmpty()) {
            sql = select.stripTrailing();
        } else {
            sql = select.stripTrailing() + "\nWHERE " + String.join("\nAND ", whereClauses);
        }

        return new Result(sql, parameters);
    }
}
