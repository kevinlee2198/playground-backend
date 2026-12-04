package com.wilton.playground.league.ical.service.dto;

import java.time.Instant;

public record IcalEvent(
        String uid,
        Instant start,
        Instant end,
        String summary,
        String description,
        String location,
        String url,
        boolean cancelled) {}
