package com.wilton.playground.common.repository.geo;

import com.wilton.playground.common.domain.geo.Location;
import java.util.Collection;
import java.util.Optional;
import org.locationtech.jts.geom.Point;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LocationRepository extends JpaRepository<Location, Long> {
    @Query("""
            SELECT l FROM Location l
            WHERE l.address.street = :street
              AND l.address.city = :city
              AND COALESCE(l.address.state, '') = COALESCE(:state, '')
              AND l.address.postalCode = :postalCode
              AND l.address.country = :country
            """)
    Optional<Location> findByAddress(
            @Param("street") String street,
            @Param("city") String city,
            @Param("state") String state,
            @Param("postalCode") String postalCode,
            @Param("country") String country);

    @Query(
            value = "SELECT tzid FROM time_zone_area ORDER BY area <-> CAST(:point AS geometry), tzid LIMIT 1",
            nativeQuery = true)
    Optional<String> findTimeZoneAt(@Param("point") Point point);

    Window<Location> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
