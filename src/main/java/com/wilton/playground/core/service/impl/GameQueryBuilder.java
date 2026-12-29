package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.service.dto.QueryGameRequest;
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

    static final String PLANNED = "g.origin = 'PLANNED'";

    private static final String LAST_PLAYED_AT = "COALESCE(g.ended_at, g.started_at, g.start_date)";

    static final String OWNER_NOT_IN_A_BLOCK = ownerNotInABlock("");

    private static final String OWNER_NOT_IN_A_BLOCK_UNLESS_THE_VIEWER_PLAYS =
            ownerNotInABlock(" AND NOT EXISTS (SELECT 1 FROM team_instance ti"
                    + " JOIN team_instance_members tim ON tim.team_instance_id = ti.id"
                    + " WHERE ti.game_id = gm.game_id AND tim.user_id = :viewerUserId)"
                    + " AND NOT EXISTS (SELECT 1 FROM individual_participant ip"
                    + " WHERE ip.game_id = gm.game_id AND ip.user_id = :viewerUserId)");

    private GameQueryBuilder() {}

    private static String ownerNotInABlock(String unlessTheViewerPlays) {
        return "NOT EXISTS (SELECT 1 FROM game_member gm"
                + " WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds)"
                + unlessTheViewerPlays + ")";
    }

    /** Leaves out games whose owner is in a block with the viewer, except those the viewer plays in. */
    static SqlFragment outsideBlocks(Long viewerUserId, Set<Long> blockedUserIds) {
        if (CollectionUtils.isEmpty(blockedUserIds)) {
            return new SqlFragment("TRUE", Map.of());
        }
        return viewerUserId == null
                ? new SqlFragment(OWNER_NOT_IN_A_BLOCK, Map.of("blockedUserIds", blockedUserIds))
                : new SqlFragment(
                        OWNER_NOT_IN_A_BLOCK_UNLESS_THE_VIEWER_PLAYS,
                        Map.of("blockedUserIds", blockedUserIds, "viewerUserId", viewerUserId));
    }

    public static Optional<Result> build(
            QueryGameRequest request, SqlQueryPlanResult cerbosResult, SqlFragment nearby, Set<Long> blockedUserIds) {

        if (cerbosResult instanceof SqlQueryPlanResult.AlwaysDenied) {
            return Optional.empty();
        }

        boolean hasNearLocation = nearby != null;
        boolean hasBlockedUsers = !CollectionUtils.isEmpty(blockedUserIds);

        Map<String, Object> parameters = new HashMap<>();
        List<String> whereClauses = new ArrayList<>();

        boolean needsViewer = (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || Boolean.TRUE.equals(request.getInvitedToMe())
                        || Boolean.TRUE.equals(request.getMyGames()))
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

        if (hasBlockedUsers) {
            SqlFragment outsideBlocks = outsideBlocks(request.getViewerUserId(), blockedUserIds);
            whereClauses.add(outsideBlocks.sql());
            parameters.putAll(outsideBlocks.parameters());
        }

        boolean personScoped = request.getViewerUserId() != null
                && (Boolean.TRUE.equals(request.getOrganizedByMe())
                        || request.getUserId() != null
                        || Boolean.TRUE.equals(request.getInvitedToMe())
                        || Boolean.TRUE.equals(request.getMyGames()));
        if (!personScoped) {
            whereClauses.add(PLANNED);
        }

        // No DISTINCT: PostgreSQL would then refuse to ORDER BY an expression that is not in the select list, which
        // keyset pagination on the distance needs.
        String select = """
                SELECT g.id, %s AS playedAt,
                       %s AS distance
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
