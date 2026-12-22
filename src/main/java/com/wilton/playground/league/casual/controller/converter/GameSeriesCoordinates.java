package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;

public final class GameSeriesCoordinates {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    private GameSeriesCoordinates() {}

    public static Point toPoint(CoordinatesInputGraphQLDto source) {
        if (source == null || source.latitude() == null || source.longitude() == null) {
            return null;
        }
        return GEOMETRY_FACTORY.createPoint(new Coordinate(source.longitude(), source.latitude()));
    }

    public static CoordinatesGraphQLDto toCoordinates(Point point) {
        if (point == null) {
            return null;
        }
        CoordinatesGraphQLDto coordinates = new CoordinatesGraphQLDto();
        coordinates.setLatitude(point.getY());
        coordinates.setLongitude(point.getX());
        return coordinates;
    }
}
