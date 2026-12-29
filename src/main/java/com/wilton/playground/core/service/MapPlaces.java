package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Turns places picked on the map into venues. A controller asks before it calls the service that saves, because the
 * answer can need a request to the map, which must not happen in a transaction.
 */
public interface MapPlaces {

    /**
     * The venue of each place, by the map's id of the place; made where there is none yet. A place that cannot be a
     * venue is left out, and so is one the map does not answer for.
     */
    Map<String, Long> venuesOf(Collection<String> mapPlaceIds, Long userId);

    /** The venue of each place that has one already, by the map's id of the place. Asks nobody and makes nothing. */
    Map<String, Long> knownVenuesOf(Collection<String> mapPlaceIds);

    /** The place at the venue of its map id, or as it is when there is no venue or when the id is null. */
    default Place placeOf(String mapPlaceId, Place place, Long userId) {
        return mapPlaceId == null
                ? place
                : Place.movedToVenue(
                        place, venuesOf(List.of(mapPlaceId), userId).get(mapPlaceId));
    }
}
