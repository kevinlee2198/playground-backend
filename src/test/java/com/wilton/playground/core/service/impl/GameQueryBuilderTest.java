package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.GameAudience;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest.NearLocation;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameQueryBuilderTest {

    private static final Instant NOW = Instant.parse("2024-06-01T00:00:00Z");
    private static final String FOR_EVERYBODY =
            "g.visibility IN ('PUBLIC', 'PROTECTED') AND " + GameAudience.SQL + " <> 'PRIVATE'";

    private QueryGameRequest emptyRequest() {
        return new QueryGameRequest();
    }

    private static SqlFragment nearby(QueryGameRequest request) {
        return request.getNearLocation() == null
                ? null
                : NearbyGames.readableNear(
                        request.getNearLocation(), new SqlFragment("g.id = :inside", Map.of("inside", 7L)), NOW);
    }

    @Nested
    class BaseSql {

        @Test
        void noFilters_producesBaseSelect() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).contains("SELECT g.id, COALESCE(g.started_at, g.start_date) AS playedAt");
            assertThat(result.sql()).contains("FROM game g");
            assertThat(result.sql()).doesNotContain("ST_Distance");
            assertThat(result.sql()).doesNotContain("place_geo").doesNotContain("venue");
        }

        @Test
        void withNearLocation_selectsTheDistance() {
            QueryGameRequest request = emptyRequest();
            request.setNearLocation(new NearLocation(34.0, -118.0, 5000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).contains("ST_Distance(g.point, ST_MakePoint(:lng, :lat)::geography) AS distance");
        }
    }

    @Nested
    class SimpleFilters {

        @Test
        void sportType_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            request.setSportType(SportType.BASKETBALL);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).contains("g.sport_type = :sportType");
            assertThat(result.parameters()).containsEntry("sportType", "BASKETBALL");
        }

        @Test
        void startAfter_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            Instant after = Instant.parse("2024-01-01T00:00:00Z");
            request.setStartAfter(after);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).contains("COALESCE(g.started_at, g.start_date) >= :startAfter");
            assertThat(result.parameters()).containsEntry("startAfter", after);
        }

        @Test
        void startBefore_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            Instant before = Instant.parse("2024-12-31T00:00:00Z");
            request.setStartBefore(before);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).contains("COALESCE(g.started_at, g.start_date) <= :startBefore");
            assertThat(result.parameters()).containsEntry("startBefore", before);
        }

        @Test
        void gameStatuses_addsWhereClause() {
            QueryGameRequest request = emptyRequest();
            request.setGameStatuses(List.of(GameStatus.IN_PROGRESS, GameStatus.COMPLETE));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).contains("g.game_status IN (:gameStatuses)");
            assertThat(result.parameters()).containsEntry("gameStatuses", List.of("IN_PROGRESS", "COMPLETE"));
        }

        @Test
        void multipleSimpleFilters_allAnded() {
            QueryGameRequest request = emptyRequest();
            request.setSportType(SportType.BASKETBALL);
            request.setGameStatuses(List.of(GameStatus.SCHEDULED));
            Instant after = Instant.parse("2024-01-01T00:00:00Z");
            request.setStartAfter(after);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).contains("g.sport_type = :sportType");
            assertThat(result.sql()).contains("g.game_status IN (:gameStatuses)");
            assertThat(result.sql()).contains("COALESCE(g.started_at, g.start_date) >= :startAfter");
            assertThat(result.sql()).contains("WHERE");
            assertThat(result.sql()).contains("AND");
        }
    }

    @Nested
    class NearLocationFilter {

        @Test
        void nearLocation_readsGamesByBothPoints_andAsksWhoMaySeeAPlaceOfItsOwn() {
            QueryGameRequest request = emptyRequest();
            request.setNearLocation(new NearLocation(34.0, -118.0, 5000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains("ST_DWithin(near.geo, ST_MakePoint(:lng, :lat)::geography, :radiusMeters)")
                    .contains("ST_DWithin(own.place_geo, ST_MakePoint(:lng, :lat)::geography, :radiusMeters)")
                    .contains("(g.venue_id IS NOT NULL OR (g.game_status IN (:openDuring)"
                            + " AND (COALESCE(g.end_date, g.start_date) > :openAfter OR g.started_at > :openAfter))"
                            + " OR g.id = :inside)");
            assertThat(result.parameters())
                    .containsEntry("inside", 7L)
                    .containsEntry("openAfter", NOW.minus(Duration.ofDays(1)));
        }

        @Test
        void nearLocation_setsLngLatCorrectly() {
            QueryGameRequest request = emptyRequest();
            double lat = 34.052235;
            double lng = -118.243683;
            request.setNearLocation(new NearLocation(lat, lng, 1000.0));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.parameters()).containsEntry("lng", lng);
            assertThat(result.parameters()).containsEntry("lat", lat);
        }

        @Test
        void nearLocation_setsRadiusMeters() {
            QueryGameRequest request = emptyRequest();
            double radius = 7500.0;
            request.setNearLocation(new NearLocation(34.0, -118.0, radius));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.parameters()).containsEntry("radiusMeters", radius);
        }
    }

    @Nested
    class ViewerFilters {

        @Test
        void organizedByMe_addsExistsSubquery() {
            QueryGameRequest request = emptyRequest();
            request.setOrganizedByMe(true);
            request.setViewerUserId(123L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
            assertThat(result.parameters()).containsEntry("viewerUserId", 123L);
        }

        @Test
        void userId_addsTheAthleteSubquery() {
            QueryGameRequest request = emptyRequest();
            request.setUserId(42L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains("EXISTS (SELECT 1 FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                            + " WHERE gp.game_id = g.id AND p.user_id = :userId AND gp.plays)");
            assertThat(result.parameters()).containsEntry("userId", 42L);
        }

        @Test
        void notAnsweredByMe_isAPlaceWithoutAnAnswer_inAComingGame() {
            QueryGameRequest request = emptyRequest();
            request.setNotAnsweredByMe(true);
            request.setViewerUserId(456L);
            request.setViewerGroupIds(Set.of());
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains(ComingGames.SQL)
                    .contains("p.user_id = :viewerUserId AND gp.answer IS NULL AND NOT gp.plays)")
                    .doesNotContain("viewerGroupIds");
            assertThat(result.parameters()).containsEntry("viewerUserId", 456L).containsKey("now");
        }

        @Test
        void notAnsweredByMe_forAMemberOfAGroup_hasItsGamesWithoutAPlaceToo() {
            QueryGameRequest request = emptyRequest();
            request.setNotAnsweredByMe(true);
            request.setViewerUserId(456L);
            request.setViewerGroupIds(Set.of(7L));
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains("OR (g.group_id IN (:viewerGroupIds) AND NOT EXISTS (SELECT 1 FROM game_athlete gp");
            assertThat(result.parameters()).containsEntry("viewerGroupIds", Set.of(7L));
        }

        @Test
        void myGames_isAPlaceWithoutACannot_orRunningTheGame() {
            QueryGameRequest request = emptyRequest();
            request.setMyGames(true);
            request.setViewerUserId(789L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_athlete gp JOIN person p ON p.id = gp.person_id WHERE gp.game_id = g.id AND p.user_id = :viewerUserId AND gp.answer IS DISTINCT FROM 'OUT')");
            assertThat(result.sql())
                    .contains(
                            "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :viewerUserId)");
            assertThat(result.parameters()).containsEntry("viewerUserId", 789L).doesNotContainKey("viewerGroupIds");
            assertThat(result.sql()).containsSubsequence("(", " OR ", ")");
        }

        @Test
        void myGames_ofAMember_hasTheGroupsGamesTheyHaveNotAnswered() {
            QueryGameRequest request = emptyRequest();
            request.setMyGames(true);
            request.setViewerUserId(789L);
            request.setViewerGroupIds(Set.of(7L));

            GameQueryBuilder.Result result = GameQueryBuilder.build(
                            request, new SqlQueryPlanResult.AlwaysAllowed(), nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .contains("g.group_id IN (:viewerGroupIds) AND NOT EXISTS (SELECT 1 FROM game_athlete gp");
            assertThat(result.parameters())
                    .containsEntry("viewerGroupIds", Set.of(7L))
                    .containsKeys("now", "aDayAgo");
        }
    }

    @Nested
    class CerbosIntegration {

        @Test
        void alwaysAllowed_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result).isNotNull();
            assertThat(result.sql()).doesNotContain("cerbos");
        }

        @Test
        void alwaysDenied_returnsEmpty() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysDenied();

            Optional<GameQueryBuilder.Result> result =
                    GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of());

            assertThat(result).isEmpty();
        }

        @Test
        void conditional_appendsSqlAndParams() {
            QueryGameRequest request = emptyRequest();
            String cerbosSql = "g.visibility = :visibility";
            Map<String, Object> cerbosParams = Map.of("visibility", "PUBLIC");
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.Conditional(cerbosSql, cerbosParams);

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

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
            Set<Long> blocked = Set.of(10L, 20L);

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, blocked)
                    .orElseThrow();

            assertThat(result.sql())
                    .contains(
                            "NOT EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))");
            assertThat(result.parameters()).containsKey("blockedUserIds");
            @SuppressWarnings("unchecked")
            Set<Long> actualBlocked = (Set<Long>) result.parameters().get("blockedUserIds");
            assertThat(actualBlocked).containsExactlyInAnyOrderElementsOf(blocked);
        }

        @Test
        void blockedUsers_withViewer_exemptsGamesTheViewerPlaysIn() {
            QueryGameRequest request = emptyRequest();
            request.setViewerUserId(5L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();
            Set<Long> blocked = Set.of(10L, 20L);

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, blocked)
                    .orElseThrow();

            assertThat(result.sql())
                    .endsWith("\nWHERE NOT EXISTS (SELECT 1 FROM game_member gm"
                            + " WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds)"
                            + " AND NOT EXISTS (SELECT 1 FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                            + " WHERE gp.game_id = g.id AND p.user_id = :viewerUserId"
                            + " AND (gp.plays OR gp.answer IS NOT NULL)))"
                            + "\nAND " + FOR_EVERYBODY);
            assertThat(result.parameters())
                    .containsOnlyKeys("viewerUserId", "blockedUserIds")
                    .containsEntry("viewerUserId", 5L)
                    .containsEntry("blockedUserIds", blocked);
        }

        @Test
        void blockedUsers_withViewer_andMyGames_bindsTheViewerOnce() {
            QueryGameRequest request = emptyRequest();
            request.setViewerUserId(5L);
            request.setMyGames(true);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of(10L))
                    .orElseThrow();

            assertThat(result.sql()).contains("AND NOT EXISTS (SELECT 1 FROM game_athlete gp JOIN person p");
            assertThat(result.parameters()).containsEntry("viewerUserId", 5L);
        }

        @Test
        void viewerWithoutFlagsOrBlocks_bindsNoViewerParameter() {
            QueryGameRequest request = emptyRequest();
            request.setViewerUserId(5L);
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).doesNotContain(":viewerUserId");
            assertThat(result.parameters()).doesNotContainKey("viewerUserId");
        }

        @Test
        void emptyBlockedUsers_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, Set.of())
                    .orElseThrow();

            assertThat(result.sql()).doesNotContain("blockedUserIds");
        }

        @Test
        void nullBlockedUsers_noExtraWhere() {
            QueryGameRequest request = emptyRequest();
            SqlQueryPlanResult cerbos = new SqlQueryPlanResult.AlwaysAllowed();

            GameQueryBuilder.Result result = GameQueryBuilder.build(request, cerbos, nearby(request), null, null)
                    .orElseThrow();

            assertThat(result.sql()).doesNotContain("blockedUserIds");
        }
    }

    @Nested
    class DiscoverExclusion {

        @Test
        void aVenuesPage_keepsThePrivateGamesOfThePeopleInThem() {
            QueryGameRequest request = emptyRequest();
            request.setViewerUserId(5L);
            request.setVenueId(9L);

            String sql = GameQueryBuilder.build(request, new SqlQueryPlanResult.AlwaysAllowed(), null, null, Set.of())
                    .orElseThrow()
                    .sql();

            assertThat(sql).endsWith("\nAND (g.origin = 'PLANNED' OR g.season_id IS NOT NULL)");
        }

        @Test
        void noPersonClause_holdsOnlyGamesForEverybody() {
            QueryGameRequest request = emptyRequest();
            request.setViewerUserId(5L);
            request.setSportType(SportType.TENNIS);

            GameQueryBuilder.Result result = GameQueryBuilder.build(
                            request,
                            new SqlQueryPlanResult.Conditional("g.visibility != 'PRIVATE'", Map.of()),
                            null,
                            null,
                            Set.of())
                    .orElseThrow();

            assertThat(result.sql())
                    .endsWith("\nWHERE g.sport_type = :sportType\nAND g.visibility != 'PRIVATE'\nAND " + FOR_EVERYBODY);
            assertThat(result.parameters()).containsOnlyKeys("sportType");
        }

        @Test
        void viewerWithUserIdMyGamesOrganizedOrNotAnswered_noOriginFilter() {
            QueryGameRequest byUser = emptyRequest();
            byUser.setUserId(42L);
            QueryGameRequest mine = emptyRequest();
            mine.setMyGames(true);
            QueryGameRequest organized = emptyRequest();
            organized.setOrganizedByMe(true);
            QueryGameRequest notAnswered = emptyRequest();
            notAnswered.setNotAnsweredByMe(true);
            QueryGameRequest expected = emptyRequest();
            expected.setExpectsMe(true);

            for (QueryGameRequest request : List.of(byUser, mine, organized, notAnswered, expected)) {
                request.setViewerUserId(5L);

                String sql = GameQueryBuilder.build(
                                request, new SqlQueryPlanResult.AlwaysAllowed(), null, null, Set.of())
                        .orElseThrow()
                        .sql();

                assertThat(sql).doesNotContain("g.origin = 'PLANNED'").doesNotContain(FOR_EVERYBODY);
            }
        }

        @Test
        void myGamesFalse_stillExcludesLogged() {
            QueryGameRequest mine = emptyRequest();
            mine.setMyGames(false);
            QueryGameRequest organized = emptyRequest();
            organized.setOrganizedByMe(false);
            QueryGameRequest notAnswered = emptyRequest();
            notAnswered.setNotAnsweredByMe(false);

            for (QueryGameRequest request : List.of(mine, organized, notAnswered)) {
                request.setViewerUserId(5L);

                String sql = GameQueryBuilder.build(
                                request, new SqlQueryPlanResult.AlwaysAllowed(), null, null, Set.of())
                        .orElseThrow()
                        .sql();

                assertThat(sql).endsWith("\nWHERE " + FOR_EVERYBODY);
            }
        }

        @Test
        void personFlagsWithoutViewer_stillExcludesLogged() {
            QueryGameRequest request = emptyRequest();
            request.setUserId(42L);
            request.setMyGames(true);
            request.setOrganizedByMe(true);
            request.setNotAnsweredByMe(true);

            String sql = GameQueryBuilder.build(request, new SqlQueryPlanResult.AlwaysAllowed(), null, null, Set.of())
                    .orElseThrow()
                    .sql();

            assertThat(sql).endsWith("\nAND " + FOR_EVERYBODY);
        }
    }
}
