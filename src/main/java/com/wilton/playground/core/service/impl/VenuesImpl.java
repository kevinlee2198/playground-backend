package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.core.domain.Venue;
import com.wilton.playground.core.repository.VenueRepository;
import com.wilton.playground.core.service.Venues;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class VenuesImpl implements Venues {

    private final VenueRepository venueRepository;

    @Autowired
    VenuesImpl(VenueRepository venueRepository) {
        this.venueRepository = venueRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Place, PlaceDetails> detailsOf(Collection<Place> places) {
        Set<Place> known = places.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> venueIds =
                known.stream().map(Place::venueId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Venue> venuesById =
                venueRepository.findAllById(venueIds).stream().collect(Collectors.toMap(Venue::getId, venue -> venue));
        Map<Place, PlaceDetails> details = new HashMap<>();
        for (Place place : known) {
            details.put(
                    place,
                    place.venueId() == null ? own(place) : atVenue(venuesById.get(place.venueId()), place.court()));
        }
        return details;
    }

    private static PlaceDetails own(Place place) {
        return new PlaceDetails(null, place.name(), place.address(), place.geo(), place.court());
    }

    private static PlaceDetails atVenue(Venue venue, String court) {
        return new PlaceDetails(venue.getId(), venue.getName(), venue.getAddress(), venue.getGeo(), court);
    }
}
