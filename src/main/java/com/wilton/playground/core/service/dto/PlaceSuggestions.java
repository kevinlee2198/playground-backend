package com.wilton.playground.core.service.dto;

import java.util.List;

/**
 * What a search for a place found, in the order to show.
 *
 * @param mapFailed whether the map could not be asked; the places are then only those the server knows itself
 */
public record PlaceSuggestions(List<PlaceSuggestion> places, boolean mapFailed) {}
