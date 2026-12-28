package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.service.dto.QueryGameRequest.NearLocation;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

final class NearbyGames {

    private static final String HERE = "ST_MakePoint(:lng, :lat)::geography";

    private NearbyGames() {}

    static String gamesWithTheirPoint() {
        return "(SELECT played.*, venue.geo AS point"
                + " FROM game played JOIN venue ON venue.id = played.venue_id"
                + " WHERE played.venue_id = ANY"
                + " (ARRAY(SELECT near.id FROM venue near WHERE " + isNear("near.geo") + "))"
                + " UNION ALL SELECT own.*, own.place_geo"
                + " FROM game own"
                + " WHERE " + isNear("own.place_geo") + ")";
    }

    private static String isNear(String point) {
        return "ST_DWithin(" + point + ", " + HERE + ", :radiusMeters)";
    }

    static String distance() {
        return "ST_Distance(g.point, " + HERE + ")";
    }

    static SqlFragment pointIsReadable(NearLocation here, SqlFragment wholePlaceReadable, Instant now) {
        SqlFragment open = OpenPlaces.isOpen(now);
        Map<String, Object> parameters = new HashMap<>(open.parameters());
        parameters.putAll(wholePlaceReadable.parameters());
        parameters.put("lng", here.longitude());
        parameters.put("lat", here.latitude());
        parameters.put("radiusMeters", here.radiusMeters());
        return new SqlFragment(
                "(g.venue_id IS NOT NULL OR " + open.sql() + " OR " + wholePlaceReadable.sql() + ")", parameters);
    }
}
