package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.repository.GamePlaceRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.Venues;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GamePlacesImpl implements GamePlaces {

    private final GameRepository gameRepository;
    private final Venues venues;
    private final GameAccessSql gameAccessSql;
    private final EntityManager entityManager;

    @Autowired
    GamePlacesImpl(
            GameRepository gameRepository, Venues venues, GameAccessSql gameAccessSql, EntityManager entityManager) {
        this.gameRepository = gameRepository;
        this.venues = venues;
        this.gameAccessSql = gameAccessSql;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, PlaceDetails> placesOf(Collection<Long> gameIds, PlaygroundPrincipal viewer) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }
        Instant now = Instant.now();
        Map<Long, Place> places = new HashMap<>();
        Set<Long> closed = new HashSet<>();
        for (GamePlaceRow game : gameRepository.findPlaceRowsByIdIn(gameIds)) {
            Place place = game.getPlace();
            if (place != null) {
                places.put(game.getId(), place);
                if (place.venueId() == null && !OpenPlaces.isOpen(game, now)) {
                    closed.add(game.getId());
                }
            }
        }
        if (!closed.isEmpty()) {
            Set<Long> wholePlaceReadable = findWholePlaceReadable(closed, viewer);
            for (Long gameId : closed) {
                if (!wholePlaceReadable.contains(gameId)) {
                    places.computeIfPresent(gameId, (_, place) -> onlyCityOf(place));
                }
            }
        }
        Map<Place, PlaceDetails> details = venues.detailsOf(places.values());
        return places.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> details.get(entry.getValue())));
    }

    private Set<Long> findWholePlaceReadable(Set<Long> gameIds, PlaygroundPrincipal viewer) {
        SqlFragment readable = gameAccessSql.wholePlaceReadableBy(viewer).condition();
        Query query = entityManager
                .createNativeQuery("SELECT g.id FROM game g WHERE g.id IN (:gameIds) AND " + readable.sql(), Long.class)
                .setParameter("gameIds", gameIds);
        readable.parameters().forEach(query::setParameter);
        List<?> ids = query.getResultList();
        return ids.stream().map(Long.class::cast).collect(Collectors.toSet());
    }

    private static Place onlyCityOf(Place place) {
        Address address = place.address();
        if (address == null) {
            return null;
        }
        return new Place(null, new Address(null, address.city(), address.state(), null, address.country()), null, null);
    }
}
