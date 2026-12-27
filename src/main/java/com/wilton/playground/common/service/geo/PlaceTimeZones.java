package com.wilton.playground.common.service.geo;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.repository.geo.LocationRepository;
import com.wilton.playground.common.util.TimeZones;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PlaceTimeZones {

    private final LocationRepository locationRepository;

    @Autowired
    public PlaceTimeZones(LocationRepository locationRepository) {
        this.locationRepository = locationRepository;
    }

    /**
     * The IANA zone the place lies in, or the nearest one where it lies in none, as at sea. Empty only without a place
     * or without its coordinates.
     */
    public Optional<String> zoneOf(Location place) {
        if (place == null || place.getGeo() == null) {
            return Optional.empty();
        }
        return locationRepository.findTimeZoneAt(place.getGeo());
    }

    /**
     * The zone of the place, or the given one where the place has none.
     *
     * @throws InvalidRequestException if the given one is needed and is not a zone
     */
    public String zoneOf(Location place, String otherwise) {
        return zoneOf(place).orElseGet(() -> {
            if (!TimeZones.isKnown(otherwise)) {
                throw new InvalidRequestException();
            }
            return otherwise;
        });
    }
}
