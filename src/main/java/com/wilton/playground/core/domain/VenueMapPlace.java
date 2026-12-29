package com.wilton.playground.core.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** An id on a map that leads to a venue. Several can lead to the same one. */
@Entity
@Table(name = "venue_map_place")
public class VenueMapPlace {

    @EmbeddedId
    private MapPlaceId id;

    private Long venueId;

    protected VenueMapPlace() {}

    public VenueMapPlace(MapPlaceId id, Long venueId) {
        this.id = id;
        this.venueId = venueId;
    }

    public MapPlaceId getId() {
        return id;
    }

    public Long getVenueId() {
        return venueId;
    }
}
