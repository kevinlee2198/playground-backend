package com.wilton.playground.common.repository.geo;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.locationtech.jts.geom.Point;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

@Repository
public class TimeZoneAreaRepository {

    private final EntityManager entityManager;

    @Autowired
    public TimeZoneAreaRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public Optional<String> findTimeZoneAt(Point point) {
        List<?> nearest = entityManager
                .createNativeQuery(
                        "SELECT tzid FROM time_zone_area ORDER BY area <-> CAST(:point AS geometry), tzid LIMIT 1",
                        String.class)
                .setParameter("point", point)
                .getResultList();
        return nearest.stream().map(String.class::cast).findFirst();
    }
}
