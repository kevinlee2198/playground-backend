package com.wilton.playground.core.service.dto;

import java.util.List;

public record PlaceSuggestions(List<PlaceSuggestion> places, boolean mapFailed) {}
