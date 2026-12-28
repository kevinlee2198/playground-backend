package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.geo.dto.AddressGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.api.geo.dto.VenueGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import org.locationtech.jts.geom.Point;
import org.springframework.core.convert.converter.Converter;

public class PlaceDetailsToPlaceGraphQLDto implements Converter<PlaceDetails, PlaceGraphQLDto> {
    @Override
    public PlaceGraphQLDto convert(PlaceDetails source) {
        AddressGraphQLDto address = toAddress(source.address());
        CoordinatesGraphQLDto coordinates = toCoordinates(source.geo());
        VenueGraphQLDto venue = source.venueId() == null
                ? null
                : new VenueGraphQLDto(source.venueId(), source.name(), address, coordinates);
        return new PlaceGraphQLDto(source.name(), address, coordinates, venue);
    }

    private static AddressGraphQLDto toAddress(Address source) {
        return source == null
                ? null
                : new AddressGraphQLDto(
                        source.street(), source.city(), source.state(), source.postalCode(), source.country());
    }

    private static CoordinatesGraphQLDto toCoordinates(Point source) {
        if (source == null) {
            return null;
        }
        CoordinatesGraphQLDto coordinates = new CoordinatesGraphQLDto();
        coordinates.setLatitude(source.getY());
        coordinates.setLongitude(source.getX());
        return coordinates;
    }
}
