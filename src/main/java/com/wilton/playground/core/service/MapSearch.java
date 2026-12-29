package com.wilton.playground.core.service;

import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.dto.MapPlace;
import java.util.List;
import java.util.Optional;
import org.locationtech.jts.geom.Point;

/** Asks the map provider. Every request counts against the limit of the person it is for. */
public interface MapSearch {

    /**
     * The place behind an id of the provider, or empty when the provider has none. Waits for an answer from outside, so
     * never call it in a transaction.
     *
     * @throws MapSearchFailedException if the map cannot be asked now
     */
    Optional<MapPlace> findPlace(String mapPlaceId, Long userId);

    /**
     * Up to five places for what somebody typed, the best first. Their {@code openMapObject} and {@code access} are not
     * known. Never call it in a transaction, as above.
     *
     * @param near what to prefer places near to; null for no preference. The provider learns it only to about a
     *     kilometre
     * @param userId null for a visitor; all visitors share one limit
     * @throws MapSearchFailedException if the map cannot be asked now
     */
    List<MapPlace> search(String text, Point near, Long userId);
}
