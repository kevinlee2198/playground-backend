package com.wilton.playground.common.domain.geo;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;

/** Makes the points that are stored as {@code geography(Point, 4326)}. */
public final class Points {

    private static final int SRID = 4326;
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), SRID);

    private Points() {}

    /** Null when either of the two is null. */
    public static Point at(Double latitude, Double longitude) {
        return latitude == null || longitude == null
                ? null
                : GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude));
    }
}
