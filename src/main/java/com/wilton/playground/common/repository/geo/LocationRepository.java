package com.wilton.playground.common.repository.geo;

import com.wilton.playground.common.domain.geo.Location;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LocationRepository extends JpaRepository<Location, Long> {
    Optional<Location> findByAddress_StreetAndAddress_CityAndAddress_StateAndAddress_PostalCodeAndAddress_Country(
            String street, String city, String state, String postalCode, String country);

    Window<Location> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
