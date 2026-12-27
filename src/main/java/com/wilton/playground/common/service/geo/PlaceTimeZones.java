package com.wilton.playground.common.service.geo;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.repository.geo.LocationRepository;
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
}
