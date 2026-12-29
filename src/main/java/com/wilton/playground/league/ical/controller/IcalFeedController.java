package com.wilton.playground.league.ical.controller;

import com.wilton.playground.common.util.Ids;
import com.wilton.playground.league.ical.IcalFeedPaths;
import com.wilton.playground.league.ical.service.IcalFeedService;
import com.wilton.playground.league.ical.service.IcalSerializer;
import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calendar subscription feeds (RFC 5545). Permitted without a JWT — calendar clients can't send one;
 * {@code ?token=} identifies the subscriber. Always 200: every case the caller gets nothing from is the
 * same empty calendar (see {@link IcalCalendar#empty()}). Never log the token.
 */
@RestController
class IcalFeedController {

    private static final MediaType TEXT_CALENDAR = new MediaType("text", "calendar", StandardCharsets.UTF_8);

    private final IcalFeedService icalFeedService;
    private final IcalSerializer icalSerializer;

    @Autowired
    IcalFeedController(IcalFeedService icalFeedService, IcalSerializer icalSerializer) {
        this.icalFeedService = icalFeedService;
        this.icalSerializer = icalSerializer;
    }

    @GetMapping(IcalFeedPaths.LEAGUE)
    public ResponseEntity<String> leagueFeed(
            @PathVariable String leagueId, @RequestParam(required = false) String token) {
        return calendar(Ids.parse(leagueId)
                .map(id -> icalFeedService.leagueFeed(token, id))
                .orElseGet(IcalCalendar::empty));
    }

    @GetMapping(IcalFeedPaths.GROUP)
    public ResponseEntity<String> groupFeed(
            @PathVariable String groupId, @RequestParam(required = false) String token) {
        return calendar(Ids.parse(groupId)
                .map(id -> icalFeedService.groupFeed(token, id))
                .orElseGet(IcalCalendar::empty));
    }

    // No `produces`: an unusual Accept header from a calendar client must not turn into a 406.
    private ResponseEntity<String> calendar(IcalCalendar calendar) {
        return ResponseEntity.ok()
                .contentType(TEXT_CALENDAR)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"playground.ics\"")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(icalSerializer.serialize(calendar, Instant.now()));
    }
}
