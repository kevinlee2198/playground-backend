package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.core.domain.MapPlaceId;
import com.wilton.playground.core.domain.MapSource;
import com.wilton.playground.core.domain.VenueMapPlace;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.repository.VenueMapPlaceRepository;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.core.service.MapSearch;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class MapPlacesImpl implements MapPlaces {

    private static final Logger log = LoggerFactory.getLogger(MapPlacesImpl.class);

    private final VenueMapPlaceRepository venueMapPlaceRepository;
    private final MapSearch mapSearch;
    private final VenueMaker venueMaker;

    @Autowired
    MapPlacesImpl(VenueMapPlaceRepository venueMapPlaceRepository, MapSearch mapSearch, VenueMaker venueMaker) {
        this.venueMapPlaceRepository = venueMapPlaceRepository;
        this.mapSearch = mapSearch;
        this.venueMaker = venueMaker;
    }

    @Override
    public Map<String, Long> venuesOf(Collection<String> mapPlaceIds, Long userId) {
        Map<String, Long> venueIds = knownVenuesOf(mapPlaceIds);
        Set<String> unknown = new LinkedHashSet<>(mapPlaceIds);
        unknown.removeAll(venueIds.keySet());
        try {
            for (String mapPlaceId : unknown) {
                mapSearch
                        .findPlace(mapPlaceId, userId)
                        .filter(VenueKinds::canBeVenue)
                        .ifPresent(place -> venueIds.put(mapPlaceId, venueMaker.findOrMake(mapPlaceId, place)));
            }
        } catch (MapSearchFailedException _) {
            // Asking for the others would only make the person wait for the same failure.
        } catch (RuntimeException e) {
            log.warn("A place on the map did not become a venue{}", FailureLog.traceOf(e));
        }
        return venueIds;
    }

    @Override
    public Map<String, Long> knownVenuesOf(Collection<String> mapPlaceIds) {
        Map<String, Long> venueIds = new HashMap<>();
        if (mapPlaceIds.isEmpty()) {
            return venueIds;
        }
        for (VenueMapPlace known : venueMapPlaceRepository.findAllById(mapPlaceIds.stream()
                .distinct()
                .map(id -> new MapPlaceId(MapSource.GEOAPIFY, id))
                .toList())) {
            venueIds.put(known.getId().value(), known.getVenueId());
        }
        return venueIds;
    }
}
