package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.dto.QueryGameRequest.NearLocation;
import java.util.Map;

final class NearbyGames {

    private static final String HERE = "ST_MakePoint(:lng, :lat)::geography";

    static final String IS_NEAR = "ST_DWithin(g.place_geo, " + HERE + ", :radiusMeters)";

    static final String DISTANCE = "ST_Distance(g.place_geo, " + HERE + ")";

    private NearbyGames() {}

    static Map<String, Object> parameters(NearLocation here) {
        return Map.of("lng", here.longitude(), "lat", here.latitude(), "radiusMeters", here.radiusMeters());
    }
}
