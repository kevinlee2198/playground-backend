package com.wilton.playground.common.util;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

public final class TimeZones {

    private TimeZones() {}

    public static boolean isKnown(String timeZone) {
        return timeZone != null && ZoneId.getAvailableZoneIds().contains(timeZone);
    }

    public static Instant momentOf(LocalDateTime clockTime, String timeZone) {
        return clockTime.atZone(ZoneId.of(timeZone)).toInstant();
    }

    public static LocalDateTime clockTimeOf(Instant moment, String timeZone) {
        return LocalDateTime.ofInstant(moment, ZoneId.of(timeZone));
    }
}
