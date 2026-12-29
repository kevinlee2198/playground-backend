package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Venue;
import com.wilton.playground.core.repository.VenueRepository;
import com.wilton.playground.core.service.Venues;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class VenuesImpl implements Venues {

    private record SportAtVenue(Long venueId, String sport) {}

    private final VenueRepository venueRepository;
    private final EntityManager entityManager;
    private final GameAccessSql gameAccessSql;

    @Autowired
    VenuesImpl(VenueRepository venueRepository, EntityManager entityManager, GameAccessSql gameAccessSql) {
        this.venueRepository = venueRepository;
        this.entityManager = entityManager;
        this.gameAccessSql = gameAccessSql;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaceDetails> getVenue(Long id) {
        return venueRepository.findById(id).map(venue -> atVenue(venue, null));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<SportType>> sportsOf(
            Set<Long> venueIds, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        SqlFragment readable = gameAccessSql.readableBy(viewer).condition();
        SqlFragment outsideBlocks = GameQueryBuilder.outsideBlocks(
                viewer == null ? null : viewer.id(),
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds());
        String listed = String.join(" AND ", GameQueryBuilder.PLANNED, readable.sql(), outsideBlocks.sql());
        Query query = entityManager
                .createNativeQuery(GamesAtVenues.sportsQuery(listed), SportAtVenue.class)
                .setParameter("venueIds", venueIds);
        readable.parameters().forEach(query::setParameter);
        outsideBlocks.parameters().forEach(query::setParameter);
        List<SportAtVenue> found = query.getResultList();
        return found.stream()
                .collect(Collectors.groupingBy(
                        SportAtVenue::venueId,
                        Collectors.mapping(at -> SportType.valueOf(at.sport()), Collectors.toList())));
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
