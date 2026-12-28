package com.wilton.playground.common.service.geo;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.repository.geo.TimeZoneAreaRepository;
import com.wilton.playground.common.util.TimeZones;
import java.util.Optional;
import org.locationtech.jts.geom.Point;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PlaceTimeZones {

    private final TimeZoneAreaRepository timeZoneAreaRepository;

    @Autowired
    public PlaceTimeZones(TimeZoneAreaRepository timeZoneAreaRepository) {
        this.timeZoneAreaRepository = timeZoneAreaRepository;
    }

    /** The IANA zone the point lies in, or the nearest one where it lies in none, as at sea. Empty only without a point. */
    public Optional<String> zoneOf(Point point) {
        return point == null ? Optional.empty() : timeZoneAreaRepository.findTimeZoneAt(point);
    }

    /**
     * The zone of the point, or the given one without a point.
     *
     * @throws InvalidRequestException if the given one is needed and is not a zone
     */
    public String zoneOf(Point point, String otherwise) {
        return zoneOf(point).orElseGet(() -> {
            if (!TimeZones.isKnown(otherwise)) {
                throw new InvalidRequestException();
            }
            return otherwise;
        });
    }
}
