package com.wilton.playground.common.api.geo.dto;

public record PlaceGraphQLDto(
        String name, AddressGraphQLDto address, CoordinatesGraphQLDto coordinates, VenueGraphQLDto venue) {}
