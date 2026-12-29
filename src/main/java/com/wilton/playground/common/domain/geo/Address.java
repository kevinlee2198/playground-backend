package com.wilton.playground.common.domain.geo;

import jakarta.persistence.Embeddable;

/** The city and the country are always there; a missing part is null, never an empty text. */
@Embeddable
public record Address(String street, String city, String state, String postalCode, String country) {

    public static final int MAX_STREET_LENGTH = 200;
    public static final int MAX_CITY_LENGTH = 100;
    public static final int MAX_STATE_LENGTH = 100;
    public static final int MAX_POSTAL_CODE_LENGTH = 20;
    public static final int MAX_COUNTRY_LENGTH = 100;
}
