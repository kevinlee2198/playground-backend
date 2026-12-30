package com.wilton.playground.core.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.PlaceSuggestions;
import org.locationtech.jts.geom.Point;

public interface PlaceSearch {

    PlaceSuggestions search(String text, Point near, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext);
}
