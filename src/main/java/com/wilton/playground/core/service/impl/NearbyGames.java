package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.service.dto.QueryGameRequest.NearLocation;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

final class NearbyGames {

    private static final String HERE = "ST_MakePoint(:lng, :lat)::geography";

    private NearbyGames() {}

    static String distance() {
        return "ST_Distance(g.place_geo, " + HERE + ")";
    }

    static SqlFragment isNear(NearLocation here, SqlFragment wholePlaceReadable, Instant now) {
        SqlFragment open = OpenPlaces.isOpen(now);
        Map<String, Object> parameters = new HashMap<>(open.parameters());
        parameters.putAll(wholePlaceReadable.parameters());
        parameters.put("lng", here.longitude());
        parameters.put("lat", here.latitude());
        parameters.put("radiusMeters", here.radiusMeters());
        return new SqlFragment(
                "ST_DWithin(g.place_geo, " + HERE + ", :radiusMeters) AND (" + open.sql() + " OR "
                        + wholePlaceReadable.sql() + ")",
                parameters);
    }
}
