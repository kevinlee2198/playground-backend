package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.geo.TimeZoneAreaRepository;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.repository.VenueRepository;
import java.util.Optional;
import org.locationtech.jts.geom.Point;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PlaceTimeZones {

    private final VenueRepository venueRepository;
    private final TimeZoneAreaRepository timeZoneAreaRepository;

    @Autowired
    public PlaceTimeZones(VenueRepository venueRepository, TimeZoneAreaRepository timeZoneAreaRepository) {
        this.venueRepository = venueRepository;
        this.timeZoneAreaRepository = timeZoneAreaRepository;
    }

    /**
     * The IANA zone the point of the place or of its venue lies in, or the nearest one where it lies in none, as at sea.
     * Empty only for null and for a place without a point.
     *
     * @throws ResourceNotFoundException if there is no such venue
     */
    public Optional<String> zoneOf(Place place) {
        Point point = pointOf(place);
        return point == null ? Optional.empty() : timeZoneAreaRepository.findTimeZoneAt(point);
    }

    private Point pointOf(Place place) {
        if (place == null) {
            return null;
        }
        if (place.venueId() == null) {
            return place.geo();
        }
        return venueRepository
                .findById(place.venueId())
                .orElseThrow(() -> new ResourceNotFoundException("venue", "id", place.venueId()))
                .getGeo();
    }

    /**
     * The zone of the place's point, or the given one without a point.
     *
     * @throws InvalidRequestException if the given one is needed and is not a zone
     * @throws ResourceNotFoundException if there is no such venue
     */
    public String zoneOf(Place place, String otherwise) {
        return zoneOf(place).orElseGet(() -> {
            if (!TimeZones.isKnown(otherwise)) {
                throw new InvalidRequestException();
            }
            return otherwise;
        });
    }
}
