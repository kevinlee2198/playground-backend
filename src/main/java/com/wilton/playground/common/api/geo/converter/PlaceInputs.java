package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.AddressInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.OwnPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.Points;
import org.locationtech.jts.geom.Point;
import org.springframework.util.StringUtils;

/**
 * Every text is kept without the spaces around it, and a blank one as null. A place picked on the map becomes the place
 * sent with it; whether it has a venue is not known here.
 */
public final class PlaceInputs {

    private PlaceInputs() {}

    public static Place toPlace(HasPlaceInput source) {
        return source.place() == null ? null : toPlace(source.place()).withCourt(toCourt(source.court()));
    }

    public static Place toPlace(PlaceInputGraphQLDto source) {
        if (source.venueId() != null) {
            return Place.atVenue(source.venueId());
        }
        return toPlace(source.map() == null ? source.own() : source.map().place());
    }

    private static Place toPlace(OwnPlaceInputGraphQLDto source) {
        return new Place(textOrNull(source.name()), toAddress(source.address()), toPoint(source.coordinates()), null);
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
        return source == null ? null : Points.at(source.latitude(), source.longitude());
    }

    private static String textOrNull(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }
}
