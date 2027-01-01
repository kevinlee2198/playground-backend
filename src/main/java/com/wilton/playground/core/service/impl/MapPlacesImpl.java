package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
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
import java.util.List;
import java.util.Map;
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
    public Place placeOf(String mapPlaceId, Place place, Long userId) {
        return mapPlaceId == null ? place : Place.movedToVenue(place, venueOf(mapPlaceId, userId));
    }

    private Long venueOf(String mapPlaceId, Long userId) {
        Long known = knownVenuesOf(List.of(mapPlaceId)).get(mapPlaceId);
        if (known != null) {
            return known;
        }
        try {
            return mapSearch
                    .findPlace(mapPlaceId, userId)
                    .filter(VenueKinds::canBeVenue)
                    .map(found -> venueMaker.findOrMake(mapPlaceId, found))
                    .orElse(null);
        } catch (MapSearchFailedException _) {
            return null;
        } catch (RuntimeException e) {
            log.warn("A place on the map did not become a venue{}", FailureLog.traceOf(e));
            return null;
        }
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
