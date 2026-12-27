package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import java.util.Objects;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.core.convert.converter.Converter;

public class LocationInputGraphQlDtoToLocation implements Converter<LocationInputGraphQLDto, Location> {
    private static final int SRID = 4326;
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), SRID);

    @Override
    public Location convert(LocationInputGraphQLDto source) {
        Location location = new Location();
        location.setName(source.name());

        if (source.address() != null) {
            Address address = new Address();
            address.setStreet(nullToEmpty(source.address().street()));
            address.setCity(nullToEmpty(source.address().city()));
            address.setState(source.address().state());
            address.setCountry(nullToEmpty(source.address().country()));
            address.setPostalCode(nullToEmpty(source.address().postalCode()));
            location.setAddress(address);
        }

        if (source.coordinates() != null
                && source.coordinates().longitude() != null
                && source.coordinates().latitude() != null) {
            location.setGeo(GEOMETRY_FACTORY.createPoint(new Coordinate(
                    source.coordinates().longitude(), source.coordinates().latitude())));
        }

        return location;
    }

    private static String nullToEmpty(String value) {
        return Objects.requireNonNullElse(value, "");
    }
}
