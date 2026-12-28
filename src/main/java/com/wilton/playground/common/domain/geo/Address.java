package com.wilton.playground.common.domain.geo;

import jakarta.persistence.Embeddable;

/** The city and the country are always there; a missing part is null, never an empty text. */
@Embeddable
public record Address(String street, String city, String state, String postalCode, String country) {}
