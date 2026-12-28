package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.AddressInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.util.StringUtils;

/** Every text is kept without the spaces around it, and a blank one as null. */
public final class PlaceInputs {

    private static final int SRID = 4326;
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), SRID);

    private PlaceInputs() {}

    public static Place toPlace(HasPlaceInput source) {
        return source.place() == null ? null : toPlace(source.place()).withCourt(toCourt(source.court()));
    }

    public static Place toPlace(PlaceInputGraphQLDto source) {
        if (source.venueId() != null) {
            return Place.atVenue(source.venueId());
        }
        return new Place(
                textOrNull(source.own().name()),
                toAddress(source.own().address()),
                toPoint(source.own().coordinates()),
                null);
    }

    public static String toCourt(String court) {
        return textOrNull(court);
    }

    private static Address toAddress(AddressInputGraphQLDto source) {
        return source == null
                ? null
                : new Address(
                        textOrNull(source.street()),
                        textOrNull(source.city()),
                        textOrNull(source.state()),
                        textOrNull(source.postalCode()),
                        textOrNull(source.country()));
    }

    private static Point toPoint(CoordinatesInputGraphQLDto source) {
        return source == null || source.longitude() == null || source.latitude() == null
                ? null
                : GEOMETRY_FACTORY.createPoint(new Coordinate(source.longitude(), source.latitude()));
    }

    private static String textOrNull(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }
}
