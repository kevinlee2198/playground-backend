package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.exception.GroupNotFoundException;
import jakarta.persistence.criteria.Expression;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

@Component
class SeriesTimeZones {

    private final GroupRepository groupRepository;
    private final PlaceTimeZones placeTimeZones;

    @Autowired
    SeriesTimeZones(GroupRepository groupRepository, PlaceTimeZones placeTimeZones) {
        this.groupRepository = groupRepository;
        this.placeTimeZones = placeTimeZones;
    }

    void setPlace(GameSeries series, Place place) {
        series.setPlace(place);
        series.setTimeZone(placeTimeZones.zoneOf(place).orElse(null));
    }

    boolean hasEnded(GameSeries series, Instant now) {
        return series.getLastDay() != null && series.getLastDay().isBefore(todayAt(series, now));
    }

    Specification<GameSeries> runningInGroup(Long groupId, Instant now) {
        String groupZone = zoneOfGroup(groupId);
        return (root, query, cb) -> {
            Expression<String> zone = cb.coalesce(root.get("timeZone"), groupZone);
            HibernateCriteriaBuilder casting = (HibernateCriteriaBuilder) cb;
            Expression<Instant> moment = casting.cast(casting.literal(now), Instant.class);
            Expression<LocalDateTime> clockTime = cb.function("timezone", LocalDateTime.class, zone, moment);
            Expression<LocalDate> today = cb.function("date", LocalDate.class, clockTime);
            return cb.and(
                    cb.equal(root.get("groupId"), groupId),
                    cb.or(cb.isNull(root.get("lastDay")), cb.greaterThanOrEqualTo(root.get("lastDay"), today)));
        };
    }

    LocalDate todayAt(GameSeries series, Instant now) {
        return TimeZones.clockTimeOf(now, zoneOf(series)).toLocalDate();
    }

    String zoneOf(GameSeries series) {
        return series.getTimeZone() != null ? series.getTimeZone() : zoneOfGroup(series.getGroupId());
    }

    private String zoneOfGroup(Long groupId) {
        return groupRepository
                .findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException(groupId))
                .getTimezone();
    }
}
