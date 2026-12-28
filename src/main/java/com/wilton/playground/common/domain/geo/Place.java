package com.wilton.playground.common.domain.geo;

import com.wilton.playground.common.exception.WrongStateException;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import org.locationtech.jts.geom.Point;

/**
 * Where something is played, and the court there. It has a name or an address, and a point only with an address. No
 * place is null, never a place without content.
 */
@Embeddable
public record Place(
        @Column(name = "place_name") String name,

        @Embedded
        @AttributeOverride(name = "street", column = @Column(name = "place_street"))
        @AttributeOverride(name = "city", column = @Column(name = "place_city"))
        @AttributeOverride(name = "state", column = @Column(name = "place_state"))
        @AttributeOverride(name = "postalCode", column = @Column(name = "place_postal_code"))
        @AttributeOverride(name = "country", column = @Column(name = "place_country"))
        Address address,

        @Column(name = "place_geo", columnDefinition = "geography(Point, 4326)")
        Point geo,

        @Column(name = "court") String court) {

    /**
     * The place with another court, or without one for null.
     *
     * @throws WrongStateException if there is a court but no place
     */
    public static Place atCourt(Place place, String court) {
        if (place != null) {
            return place.withCourt(court);
        }
        if (court != null) {
            throw new WrongStateException();
        }
        return null;
    }

    public Place withCourt(String newCourt) {
        return new Place(name, address, geo, newCourt);
    }
}
