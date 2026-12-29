package com.wilton.playground.core.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;

@Embeddable
public record MapPlaceId(
        @Enumerated(EnumType.STRING) @Column(name = "source")
        MapSource source,

        @Column(name = "map_place_id") String value)
        implements Serializable {}
