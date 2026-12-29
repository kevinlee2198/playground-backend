package com.wilton.playground.core.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.PlaceSuggestions;
import org.locationtech.jts.geom.Point;

public interface PlaceSearch {

    /**
     * The places the viewer used before, then venues, then places from the map, each once. Waits for the map, so never
     * call it in a transaction.
     *
     * @param near what to prefer places near to; null for no preference
     * @param viewer null for a visitor
     */
    PlaceSuggestions search(String text, Point near, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext);
}
