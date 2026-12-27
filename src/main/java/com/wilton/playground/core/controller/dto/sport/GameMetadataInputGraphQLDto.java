package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.util.Objects;
import java.util.stream.Stream;

public record GameMetadataInputGraphQLDto(
        GameMetadataUpdate.Baseball baseball,
        GameMetadataUpdate.Basketball basketball,
        GameMetadataUpdate.Tennis tennis,
        GameMetadataUpdate.Football football,
        GameMetadataUpdate.Pickleball pickleball,
        GameMetadataUpdate.Volleyball volleyball) {

    public GameMetadataUpdate metadata() {
        return Stream.<GameMetadataUpdate>of(baseball, basketball, tennis, football, pickleball, volleyball)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow();
    }
}
