package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.api.geo.dto.VenueGraphQLDto;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.Venues;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class VenueController {

    private final Venues venues;
    private final ConversionService conversionService;

    @Autowired
    VenueController(Venues venues, ConversionService conversionService) {
        this.venues = venues;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public VenueGraphQLDto venue(@Argument Long id) {
        return venues.getVenue(id)
                .map(details -> conversionService
                        .convert(details, PlaceGraphQLDto.class)
                        .venue())
                .orElse(null);
    }

    @BatchMapping(typeName = "Venue", field = "sports")
    public Map<VenueGraphQLDto, List<SportType>> sports(
            List<VenueGraphQLDto> shown,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, List<SportType>> sportsByVenueId = venues.sportsOf(
                shown.stream().map(VenueGraphQLDto::id).collect(Collectors.toSet()), principal, blockedUserContext);
        Map<VenueGraphQLDto, List<SportType>> result = new HashMap<>();
        for (VenueGraphQLDto venue : shown) {
            result.put(venue, sportsByVenueId.getOrDefault(venue.id(), List.of()));
        }
        return result;
    }
}
