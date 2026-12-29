package com.wilton.playground.common.domain.geo;

import org.locationtech.jts.geom.Point;

/**
 * A place as people read it. At a venue, the name, the address and the point are the venue's; {@code venueId} is null
 * for a place of its own.
 */
public record PlaceDetails(Long venueId, String name, Address address, Point geo, String court) {

    public PlaceDetails withoutCourt() {
        return new PlaceDetails(venueId, name, address, geo, null);
    }
}
