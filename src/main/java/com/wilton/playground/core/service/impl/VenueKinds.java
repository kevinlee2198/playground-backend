package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.dto.MapPlace;
import java.util.Set;
import org.springframework.util.StringUtils;

/**
 * Which places of the map everybody may find as a venue. A person's home, a street or a bar must never become one, so a
 * kind that is not named here is refused.
 */
final class VenueKinds {

    private static final Set<String> WHERE_PEOPLE_PLAY = Set.of(
            "sport",
            "activity.sport_club",
            "leisure.park",
            "leisure.playground",
            "education.school",
            "education.college",
            "education.university");
    private static final Set<String> NOBODY_MAY_ENTER = Set.of("private", "no");

    private VenueKinds() {}

    static boolean canBeVenue(MapPlace place) {
        return place.openMapObject() != null && mayBeVenue(place);
    }

    /** For a place that a search found, which names no object: whether it is worth asking for the place by its id. */
    static boolean mayBeVenue(MapPlace place) {
        return StringUtils.hasText(place.name())
                && place.address() != null
                && place.point() != null
                && place.access().stream().noneMatch(NOBODY_MAY_ENTER::contains)
                && place.kinds().stream().noneMatch(kind -> isOf(kind, "catering"))
                && place.kinds().stream()
                        .anyMatch(kind -> WHERE_PEOPLE_PLAY.stream().anyMatch(played -> isOf(kind, played)));
    }

    private static boolean isOf(String kind, String wider) {
        return kind.equals(wider) || kind.startsWith(wider + ".");
    }
}
