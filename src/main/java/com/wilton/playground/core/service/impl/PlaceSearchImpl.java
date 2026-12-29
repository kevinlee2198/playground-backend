package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.core.service.MapSearch;
import com.wilton.playground.core.service.PlaceSearch;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.core.service.dto.MapPlace;
import com.wilton.playground.core.service.dto.PlaceSuggestion;
import com.wilton.playground.core.service.dto.PlaceSuggestions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.locationtech.jts.geom.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
class PlaceSearchImpl implements PlaceSearch {

    private static final Logger log = LoggerFactory.getLogger(PlaceSearchImpl.class);

    private static final int LETTERS_FOR_KNOWN_PLACES = 2;
    private static final int LETTERS_FOR_THE_MAP = 4;

    private final KnownPlaces knownPlaces;
    private final MapSearch mapSearch;
    private final MapPlaces mapPlaces;
    private final Venues venues;

    @Autowired
    PlaceSearchImpl(KnownPlaces knownPlaces, MapSearch mapSearch, MapPlaces mapPlaces, Venues venues) {
        this.knownPlaces = knownPlaces;
        this.mapSearch = mapSearch;
        this.mapPlaces = mapPlaces;
        this.venues = venues;
    }

    @Override
    public PlaceSuggestions search(
            String text, Point near, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        long letters = text.codePoints().filter(Character::isLetterOrDigit).count();
        if (letters < LETTERS_FOR_KNOWN_PLACES || text.indexOf('\0') >= 0) {
            return new PlaceSuggestions(List.of(), false);
        }
        Map<PlaceDetails, String> mapPlaceIdsByPlace = new LinkedHashMap<>();
        if (viewer != null) {
            knownPlaces.usedBefore(text, viewer).forEach(place -> mapPlaceIdsByPlace.put(place, null));
        }
        knownPlaces
                .venues(text, near, viewer, blockedUserContext)
                .forEach(place -> mapPlaceIdsByPlace.put(place, null));
        boolean mapFailed = false;
        if (letters >= LETTERS_FOR_THE_MAP) {
            try {
                mapPlaceIdsByPlace.putAll(onTheMap(text.strip(), near, viewer == null ? null : viewer.id()));
            } catch (MapSearchFailedException _) {
                mapFailed = true;
            } catch (RuntimeException e) {
                log.warn("The places the map found could not be read{}", FailureLog.traceOf(e));
                mapFailed = true;
            }
        }
        return new PlaceSuggestions(
                mapPlaceIdsByPlace.entrySet().stream()
                        .map(found -> new PlaceSuggestion(found.getKey(), found.getValue()))
                        .toList(),
                mapFailed);
    }

    private Map<PlaceDetails, String> onTheMap(String text, Point near, Long userId) {
        List<MapPlace> found = mapSearch.search(text, near, userId);
        Map<String, Long> venueIds = mapPlaces.knownVenuesOf(found.stream()
                .map(MapPlace::mapPlaceId)
                .filter(Objects::nonNull)
                .toList());
        Map<Place, PlaceDetails> venueDetails =
                venues.detailsOf(venueIds.values().stream().map(Place::atVenue).toList());
        Map<PlaceDetails, String> mapPlaceIdsByPlace = new LinkedHashMap<>();
        for (MapPlace place : found) {
            Long venueId = venueIds.get(place.mapPlaceId());
            if (venueId != null) {
                mapPlaceIdsByPlace.put(venueDetails.get(Place.atVenue(venueId)), null);
            } else if (canBeSaved(place.address())) {
                mapPlaceIdsByPlace.putIfAbsent(
                        asSaved(place), VenueKinds.mayBeVenue(place) ? place.mapPlaceId() : null);
            }
        }
        return mapPlaceIdsByPlace;
    }

    private static boolean canBeSaved(Address address) {
        return address != null
                && within(Address.MAX_CITY_LENGTH, address.city()) != null
                && within(Address.MAX_COUNTRY_LENGTH, address.country()) != null;
    }

    private static PlaceDetails asSaved(MapPlace place) {
        Address address = place.address();
        String street = within(Address.MAX_STREET_LENGTH, address.street());
        String name = within(Place.MAX_NAME_LENGTH, place.name());
        boolean repeatsTheAddress = name != null && (name.equals(street) || name.equals(address.city()));
        return new PlaceDetails(
                null,
                repeatsTheAddress ? null : name,
                new Address(
                        street,
                        address.city(),
                        within(Address.MAX_STATE_LENGTH, address.state()),
                        within(Address.MAX_POSTAL_CODE_LENGTH, address.postalCode()),
                        address.country()),
                place.point(),
                null);
    }

    private static String within(int maxLength, String text) {
        return StringUtils.hasText(text) && text.length() <= maxLength ? text : null;
    }
}
