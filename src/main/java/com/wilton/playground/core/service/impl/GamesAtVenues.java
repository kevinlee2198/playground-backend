package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import java.util.Map;

final class GamesAtVenues {

    private GamesAtVenues() {}

    static SqlFragment isAt(Long venueId) {
        return new SqlFragment("g.venue_id = :venueId", Map.of("venueId", venueId));
    }

    static String sportsQuery(String shown) {
        return """
                SELECT DISTINCT g.venue_id AS "venueId", g.sport_type AS "sport"
                FROM game g
                WHERE g.venue_id IN (:venueIds) AND %s AND %s
                ORDER BY "venueId", "sport"
                """.formatted(GameQueryBuilder.PLANNED_OR_OF_A_LEAGUE, shown);
    }
}
