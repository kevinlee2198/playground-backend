package com.wilton.playground.common.util;

import java.time.ZoneId;

public final class TimeZones {

    private TimeZones() {}

    public static boolean isKnown(String timeZone) {
        return timeZone != null && ZoneId.getAvailableZoneIds().contains(timeZone);
    }
}
