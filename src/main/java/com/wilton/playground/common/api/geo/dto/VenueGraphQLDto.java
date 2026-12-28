package com.wilton.playground.common.api.geo.dto;

public record VenueGraphQLDto(Long id, String name, AddressGraphQLDto address, CoordinatesGraphQLDto coordinates) {}
