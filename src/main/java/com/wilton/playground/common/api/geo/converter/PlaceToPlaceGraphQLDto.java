package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.geo.dto.AddressGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import org.locationtech.jts.geom.Point;
import org.springframework.core.convert.converter.Converter;

public class PlaceToPlaceGraphQLDto implements Converter<Place, PlaceGraphQLDto> {
    @Override
    public PlaceGraphQLDto convert(Place source) {
        return new PlaceGraphQLDto(source.name(), toAddress(source.address()), toCoordinates(source.geo()));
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
