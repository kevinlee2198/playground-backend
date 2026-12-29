package com.wilton.playground.core.service;

import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.dto.MapPlace;
import java.util.Optional;

/** Asks the map provider. Every request counts against the limit of the person it is for. */
public interface MapSearch {

    /**
     * The place behind an id of the provider, or empty when the provider has none. Waits for an answer from outside, so
     * never call it in a transaction.
     *
     * @throws MapSearchFailedException if the map cannot be asked now
     */
    Optional<MapPlace> findPlace(String mapPlaceId, Long userId);
}
