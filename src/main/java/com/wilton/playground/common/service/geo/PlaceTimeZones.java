package com.wilton.playground.common.service.geo;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.repository.geo.TimeZoneAreaRepository;
import com.wilton.playground.common.util.TimeZones;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PlaceTimeZones {

    private final TimeZoneAreaRepository timeZoneAreaRepository;

    @Autowired
    public PlaceTimeZones(TimeZoneAreaRepository timeZoneAreaRepository) {
        this.timeZoneAreaRepository = timeZoneAreaRepository;
    }

    /**
     * The IANA zone the place's point lies in, or the nearest one where it lies in none, as at sea. Empty only for null
     * and for a place without a point.
     */
    public Optional<String> zoneOf(Place place) {
        return place == null || place.geo() == null
                ? Optional.empty()
                : timeZoneAreaRepository.findTimeZoneAt(place.geo());
    }

    /**
     * The zone of the place's point, or the given one without a point.
     *
     * @throws InvalidRequestException if the given one is needed and is not a zone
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
