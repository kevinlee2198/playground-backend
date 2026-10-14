package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import org.jspecify.annotations.Nullable;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;

/**
 * {@code GameSeries.locationGeo} ↔ GraphQL {@code Coordinates}. WGS 84 (SRID 4326) with longitude as
 * X, matching {@code LocationInputGraphQlDtoToLocation}.
 */
public final class GameSeriesCoordinates {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    private GameSeriesCoordinates() {}

    public static @Nullable Point toPoint(@Nullable CoordinatesInputGraphQLDto source) {
        if (source == null || source.latitude() == null || source.longitude() == null) {
            return null;
        }
        return GEOMETRY_FACTORY.createPoint(new Coordinate(source.longitude(), source.latitude()));
    }

    public static @Nullable CoordinatesGraphQLDto toCoordinates(@Nullable Point point) {
        if (point == null) {
            return null;
        }
        CoordinatesGraphQLDto coordinates = new CoordinatesGraphQLDto();
        coordinates.setLatitude(point.getY());
        coordinates.setLongitude(point.getX());
        return coordinates;
    }
}
