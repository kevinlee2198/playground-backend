package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Collection;
import java.util.Map;

/** Says where games are played. Everything that shows a game's place or court asks here. */
public interface GamePlaces {

    /**
     * The places by the id of their game, as this viewer may see them; null for a visitor. Once a game is over, people
     * who are not in it see only the city, the state and the country of a place of its own; a venue and the court there
     * stay visible to everybody. A game with nothing to show is left out. Does not check that the viewer may open the
     * games.
     */
    Map<Long, PlaceDetails> placesOf(Collection<Long> gameIds, PlaygroundPrincipal viewer);
}
