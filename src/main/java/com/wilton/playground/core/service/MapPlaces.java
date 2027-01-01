package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import java.util.Collection;
import java.util.Map;

/**
 * Turns places picked on the map into venues. A controller asks before it calls the service that saves, because the
 * answer can need a request to the map, which must not happen in a transaction.
 */
public interface MapPlaces {

    /**
     * The place at the venue of its map id, which is made where there is none yet. The place as it is when the id is
     * null, when it cannot be a venue, and when the map does not answer for it.
     */
    Place placeOf(String mapPlaceId, Place place, Long userId);

    Map<String, Long> knownVenuesOf(Collection<String> mapPlaceIds);
}
