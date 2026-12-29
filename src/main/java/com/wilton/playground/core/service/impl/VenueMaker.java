package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.core.domain.MapPlaceId;
import com.wilton.playground.core.domain.MapSource;
import com.wilton.playground.core.domain.Venue;
import com.wilton.playground.core.domain.VenueMapPlace;
import com.wilton.playground.core.repository.VenueMapPlaceRepository;
import com.wilton.playground.core.repository.VenueRepository;
import com.wilton.playground.core.service.dto.MapPlace;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class VenueMaker {

    private final AdvisoryLock advisoryLock;
    private final VenueRepository venueRepository;
    private final VenueMapPlaceRepository venueMapPlaceRepository;

    @Autowired
    VenueMaker(
            AdvisoryLock advisoryLock,
            VenueRepository venueRepository,
            VenueMapPlaceRepository venueMapPlaceRepository) {
        this.advisoryLock = advisoryLock;
        this.venueRepository = venueRepository;
        this.venueMapPlaceRepository = venueMapPlaceRepository;
    }

    /** One venue for everything the map calls this place: the id that was asked, the id it answers and its object. */
    @Transactional
    public Long findOrMake(String askedMapPlaceId, MapPlace place) {
        Set<MapPlaceId> ids = Stream.of(
                        new MapPlaceId(MapSource.GEOAPIFY, askedMapPlaceId),
                        new MapPlaceId(MapSource.GEOAPIFY, place.mapPlaceId()),
                        new MapPlaceId(MapSource.OPENSTREETMAP, place.openMapObject()))
                .filter(id -> id.value() != null)
                .collect(Collectors.toSet());
        advisoryLock.lock(ids.stream()
                .map(id -> "map-place:" + id.source() + ":" + id.value())
                .toList());

        Map<MapPlaceId, Long> known = venueMapPlaceRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(VenueMapPlace::getId, VenueMapPlace::getVenueId));
        Long venueId = known.values().stream()
                .min(Comparator.naturalOrder())
                .orElseGet(() -> venueRepository
                        .save(new Venue(place.name(), place.address(), place.point()))
                        .getId());
        venueMapPlaceRepository.saveAll(ids.stream()
                .filter(id -> !known.containsKey(id))
                .map(id -> new VenueMapPlace(id, venueId))
                .toList());
        return venueId;
    }
}
