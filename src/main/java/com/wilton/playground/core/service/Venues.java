package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface Venues {

    Optional<PlaceDetails> getVenue(Long id);

    /**
     * The sports of each venue's games that the public list of games shows the viewer. A venue without such a game is
     * left out. Reads all the venues at once.
     */
    Map<Long, List<SportType>> sportsOf(
            Set<Long> venueIds, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext);

    /**
     * Each place with what its venue says, or as it is without one. A null among the places is left out. Reads all the
     * venues at once.
     */
    Map<Place, PlaceDetails> detailsOf(Collection<Place> places);
}
