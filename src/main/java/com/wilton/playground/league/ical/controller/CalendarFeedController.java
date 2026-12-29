package com.wilton.playground.league.ical.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.ical.controller.dto.CalendarFeedGraphQLDto;
import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.ical.service.IcalUrlBuilder;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.stereotype.Controller;

@Controller
class CalendarFeedController {

    private final LeagueService leagueService;
    private final MembershipService membershipService;
    private final UserIcalTokenService userIcalTokenService;
    private final IcalFeedTokenCodec tokenCodec;
    private final IcalUrlBuilder urlBuilder;

    @Autowired
    CalendarFeedController(
            LeagueService leagueService,
            MembershipService membershipService,
            UserIcalTokenService userIcalTokenService,
            IcalFeedTokenCodec tokenCodec,
            IcalUrlBuilder urlBuilder) {
        this.leagueService = leagueService;
        this.membershipService = membershipService;
        this.userIcalTokenService = userIcalTokenService;
        this.tokenCodec = tokenCodec;
        this.urlBuilder = urlBuilder;
    }

    @BatchMapping(typeName = "League", field = "calendarFeed")
    public Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> leagueCalendarFeed(
            List<LeagueGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Set<Long> readable = leagueService.readableLeagueIds(leagueIds, principal);
        String icalToken = null;
        Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            CalendarFeedGraphQLDto feed = null;
            if (readable.contains(league.getId())) {
                if (league.getVisibility() == LeagueVisibility.PUBLIC) {
                    feed = new CalendarFeedGraphQLDto(urlBuilder.leagueFeedUrl(league.getId(), null), false);
                } else if (principal != null) {
                    if (icalToken == null) {
                        icalToken = icalTokenFor(principal.id());
                    }
                    String token = tokenCodec.issue(principal.id(), OwnerType.LEAGUE, league.getId(), icalToken);
                    feed = new CalendarFeedGraphQLDto(urlBuilder.leagueFeedUrl(league.getId(), token), true);
                }
            }
            result.put(league, feed);
        }
        return result;
    }

    @BatchMapping(typeName = "Group", field = "calendarFeed")
    public Map<GroupGraphQLDto, CalendarFeedGraphQLDto> groupCalendarFeed(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GroupGraphQLDto, CalendarFeedGraphQLDto> result = new HashMap<>();
        if (principal == null) {
            for (GroupGraphQLDto group : sources) {
                result.put(group, null);
            }
            return result;
        }
        Set<Long> groupIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            groupIds.add(group.getId());
        }
        Map<Long, Membership> active = membershipService.findActive(groupIds, principal.id());
        String icalToken = null;
        for (GroupGraphQLDto group : sources) {
            CalendarFeedGraphQLDto feed = null;
            if (active.containsKey(group.getId())) {
                if (icalToken == null) {
                    icalToken = icalTokenFor(principal.id());
                }
                String token = tokenCodec.issue(principal.id(), OwnerType.GROUP, group.getId(), icalToken);
                feed = new CalendarFeedGraphQLDto(urlBuilder.groupFeedUrl(group.getId(), token), true);
            }
            result.put(group, feed);
        }
        return result;
    }

    private String icalTokenFor(Long userId) {
        return userIcalTokenService
                .findIcalToken(userId)
                .orElseGet(() -> userIcalTokenService.getOrCreateIcalToken(userId));
    }
}
