package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.PlaceSearchInputGraphQLDto;
import com.wilton.playground.core.controller.dto.PlaceSuggestionsGraphQLDto;
import com.wilton.playground.core.service.PlaceSearch;
import com.wilton.playground.core.service.dto.PlaceSuggestions;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PlaceSearchController {

    private final PlaceSearch placeSearch;
    private final ConversionService conversionService;

    @Autowired
    PlaceSearchController(PlaceSearch placeSearch, ConversionService conversionService) {
        this.placeSearch = placeSearch;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public PlaceSuggestionsGraphQLDto placeSearch(
            @Argument @Valid PlaceSearchInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        PlaceSuggestions found =
                placeSearch.search(input.text(), PlaceInputs.toPoint(input.near()), principal, blockedUserContext);
        return new PlaceSuggestionsGraphQLDto(
                found.places().stream()
                        .map(suggestion -> new PlaceSuggestionsGraphQLDto.Suggestion(
                                conversionService.convert(suggestion.place(), PlaceGraphQLDto.class),
                                suggestion.mapPlaceId()))
                        .toList(),
                found.mapFailed());
    }
}
