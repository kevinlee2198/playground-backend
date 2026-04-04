package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest.NearLocation;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameQueryBuilderTest {

    private QueryGameRequest emptyRequest() {
        return new QueryGameRequest();
    }

    @Nested
    class BaseSql {

        @Test
        void noFilters_producesBaseSelect() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).contains("SELECT g.id, g.start_date AS startDate");
            assertThat(result.sql()).contains("FROM game g");
            assertThat(result.sql()).doesNotContain("ST_Distance");
            assertThat(result.sql()).doesNotContain("INNER JOIN location");
        }

        @Test
        void withNearLocation_producesJoinAndDistanceSelect() {
            QueryGameRequest request = emptyRequest();
            request.setNearLocation(new NearLocation(34.0, -118.0, 5000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).contains("ST_Distance(l.geo, ST_MakePoint(:lng, :lat)::geography) AS distance");
            assertThat(result.sql()).contains("INNER JOIN location l ON l.id = g.location_id AND l.geo IS NOT NULL");
        }
    }

    @Nested
    class SimpleFilters {

        @Test
        void sportType_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            request.setSportType(SportType.BASKETBALL);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("g.sport_type = :sportType");
            assertThat(result.parameters()).containsEntry("sportType", "BASKETBALL");
        }

        @Test
        void startAfter_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            Instant after = Instant.parse("2024-01-01T00:00:00Z");
            request.setStartAfter(after);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("g.start_date >= :startAfter");
            assertThat(result.parameters()).containsEntry("startAfter", after);
        }

        @Test
        void startBefore_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            Instant before = Instant.parse("2024-12-31T00:00:00Z");
            request.setStartBefore(before);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("g.start_date <= :startBefore");
            assertThat(result.parameters()).containsEntry("startBefore", before);
        }

        @Test
        void gameStatus_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            request.setGameStatus(GameStatus.SCHEDULED);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("g.game_status = :gameStatus");
            assertThat(result.parameters()).containsEntry("gameStatus", "SCHEDULED");
        }

        @Test
        void multipleSimpleFilters_allAnded() {
            QueryGameRequest request = emptyRequest();
            request.setSportType(SportType.BASKETBALL);
            request.setGameStatus(GameStatus.SCHEDULED);
            Instant after = Instant.parse("2024-01-01T00:00:00Z");
            request.setStartAfter(after);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("g.sport_type = :sportType");
            assertThat(result.sql()).contains("g.game_status = :gameStatus");
            assertThat(result.sql()).contains("g.start_date >= :startAfter");
            // All fragments should be AND-ed
            assertThat(result.sql()).contains("WHERE");
            assertThat(result.sql()).contains("AND");
        }
    }

    @Nested
    class NearLocationFilter {

        @Test
        void nearLocation_addsStDWithin() {
            QueryGameRequest request = emptyRequest();
            request.setNearLocation(new NearLocation(34.0, -118.0, 5000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).contains("ST_DWithin(l.geo, ST_MakePoint(:lng, :lat)::geography, :radiusMeters)");
        }

        @Test
        void nearLocation_setsLngLatCorrectly() {
            QueryGameRequest request = emptyRequest();
            double lat = 34.052235;
            double lng = -118.243683;
            request.setNearLocation(new NearLocation(lat, lng, 1000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            // lng parameter should be the longitude value
            assertThat(result.parameters()).containsEntry("lng", lng);
            // lat parameter should be the latitude value
            assertThat(result.parameters()).containsEntry("lat", lat);
        }

        @Test
        void nearLocation_setsRadiusMeters() {
            QueryGameRequest request = emptyRequest();
            double radius = 7500.0;
            request.setNearLocation(new NearLocation(34.0, -118.0, radius));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.parameters()).containsEntry("radiusMeters", radius);
        }
    }

    @Nested
    class ViewerFilters {

        @Test
        void organizedByMe_addsExistsSubquery() {
            QueryGameRequest request = emptyRequest();
            request.setOrganizedByMe(true);
            request.setViewerUserId("user-123");
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
            assertThat(result.parameters()).containsEntry("viewerUserId", "user-123");
        }

        @Test
        void playerId_addsBothPathSubqueries() {
            QueryGameRequest request = emptyRequest();
            request.setPlayerId(42L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM team_player tp JOIN team_instance ti ON ti.id = tp.team_id WHERE ti.game_id = g.id AND tp.player_id = :playerId)");
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM individual_participant ip WHERE ip.game_id = g.id AND ip.player_id = :playerId)");
            assertThat(result.parameters()).containsEntry("playerId", 42L);
        }

        @Test
        void invitedToMe_addsPendingInvitationSubquery() {
            QueryGameRequest request = emptyRequest();
            request.setInvitedToMe(true);
            request.setViewerUserId("user-456");
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId AND gi.status = 'PENDING')");
            assertThat(result.parameters()).containsEntry("viewerUserId", "user-456");
        }

        @Test
        void myGames_addsOrOfFourSubqueries() {
            QueryGameRequest request = emptyRequest();
            request.setMyGames(true);
            request.setViewerUserId("user-789");
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            // Subquery A: team player via user_id
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM team_instance ti JOIN team_player tp ON tp.team_id = ti.id JOIN player p ON p.id = tp.player_id WHERE ti.game_id = g.id AND p.user_id = :viewerUserId)");
            // Subquery B: individual participant via user_id
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM individual_participant ip JOIN player p2 ON p2.id = ip.player_id WHERE ip.game_id = g.id AND p2.user_id = :viewerUserId)");
            // Subquery C: game member
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
            // Subquery D: invitation PENDING or ACCEPTED
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id AND gi.invitee_id = :viewerUserId AND gi.status IN ('PENDING', 'ACCEPTED'))");
            assertThat(result.parameters()).containsEntry("viewerUserId", "user-789");
            // All four subqueries must be grouped with OR, not AND
            assertThat(result.sql()).containsSubsequence("(", " OR ", " OR ", " OR ", ")");
        }
    }

    @Nested
    class CerbosIntegration {

        @Test
        void alwaysAllowed_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).doesNotContain("cerbos");
        }

        @Test
        void alwaysDenied_returnsEmpty() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysDenied();

            Optional<GameQueryBuilder.Result> result = GameQueryBuilder.build(request, cerbos, Set.of());

            assertThat(result).isEmpty();
        }

        @Test
        void conditional_appendsSqlAndParams() {
            QueryGameRequest request = emptyRequest();
            String cerbosSql = "g.visibility = :visibility";
            Map<String, Object> cerbosParams = Map.of("visibility", "PUBLIC");
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.Conditional(cerbosSql, cerbosParams);

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).contains(cerbosSql);
            assertThat(result.parameters()).containsEntry("visibility", "PUBLIC");
        }
    }

    @Nested
    class BlockedUsers {

        @Test
        void blockedUsers_addsNotExistsSubquery() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();
            Set<String> blocked = Set.of("user-a", "user-b");

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, blocked).orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "NOT EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))");
            assertThat(result.parameters()).containsKey("blockedUserIds");
            @SuppressWarnings("unchecked")
            Set<String> actualBlocked = (Set<String>) result.parameters().get("blockedUserIds");
            assertThat(actualBlocked).containsExactlyInAnyOrderElementsOf(blocked);
        }

        @Test
        void emptyBlockedUsers_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, Set.of()).orElseThrow();

            assertThat(result.sql()).doesNotContain("blockedUserIds");
        }

        @Test
        void nullBlockedUsers_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result =
                    GameQueryBuilder.build(request, cerbos, null).orElseThrow();

            assertThat(result.sql()).doesNotContain("blockedUserIds");
        }
    }
}
