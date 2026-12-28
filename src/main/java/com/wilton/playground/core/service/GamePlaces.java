package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import java.util.Collection;
import java.util.Map;

/** Says where games are played. Everything that shows a game's place or court asks here. */
public interface GamePlaces {

    /** The places by the id of their game. A game without a place is left out. */
    Map<Long, Place> placesOf(Collection<Long> gameIds);
}
