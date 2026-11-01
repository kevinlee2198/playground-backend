package com.wilton.playground.league.ical.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.ical.controller.dto.CalendarFeedGraphQLDto;
import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.ical.service.IcalUrlBuilder;
import com.wilton.playground.league.shared.domain.OwnerType;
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

/**
 * {@code League.calendarFeed} and {@code Group.calendarFeed}: feed URLs computed per request for the viewer and never
 * stored. Personal URLs carry a feed-scoped token from {@link IcalFeedTokenCodec}; never log them.
 */
@Controller
public class CalendarFeedController {

    private final LeagueService leagueService;
    private final OrganizationService organizationService;
    private final GroupMembershipService groupMembershipService;
    private final UserIcalTokenService userIcalTokenService;
    private final IcalFeedTokenCodec tokenCodec;
    private final IcalUrlBuilder urlBuilder;

    @Autowired
    public CalendarFeedController(
            LeagueService leagueService,
            OrganizationService organizationService,
            GroupMembershipService groupMembershipService,
            UserIcalTokenService userIcalTokenService,
            IcalFeedTokenCodec tokenCodec,
            IcalUrlBuilder urlBuilder) {
        this.leagueService = leagueService;
        this.organizationService = organizationService;
        this.groupMembershipService = groupMembershipService;
        this.userIcalTokenService = userIcalTokenService;
        this.tokenCodec = tokenCodec;
        this.urlBuilder = urlBuilder;
    }

    /**
     * PUBLIC and readable: the tokenless URL for every viewer, anonymous included. UNLISTED and readable: a personal
     * URL for a signed-in viewer. Otherwise null. A null principal is checked as anonymous by
     * {@link LeagueService#readableLeagueIds}.
     */
    @BatchMapping(typeName = "League", field = "calendarFeed")
    public Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> leagueCalendarFeed(
            List<LeagueGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Set<Long> readable = leagueService.readableLeagueIds(leagueIds, principal);
        Map<Long, String> orgSlugs = orgSlugsOfReadable(sources, readable);
        boolean signedIn = isSignedIn(principal);
        String icalToken = null;
        Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            CalendarFeedGraphQLDto feed = null;
            if (readable.contains(league.getId())) {
                String orgSlug = orgSlugs.get(league.getOrganizationId());
                if (league.getVisibility() == LeagueVisibility.PUBLIC) {
                    feed = new CalendarFeedGraphQLDto(urlBuilder.leagueFeedUrl(orgSlug, league.getSlug(), null), false);
                } else if (signedIn) {
                    if (icalToken == null) {
                        icalToken = icalTokenFor(principal.id());
                    }
                    String token = tokenCodec.issue(principal.id(), OwnerType.LEAGUE, league.getId(), icalToken);
                    feed = new CalendarFeedGraphQLDto(urlBuilder.leagueFeedUrl(orgSlug, league.getSlug(), token), true);
                }
            }
            result.put(league, feed);
        }
        return result;
    }

    /** A personal URL for each group the viewer actively belongs to; null otherwise, anonymous viewers included. */
    @BatchMapping(typeName = "Group", field = "calendarFeed")
    public Map<GroupGraphQLDto, CalendarFeedGraphQLDto> groupCalendarFeed(
            List<GroupGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GroupGraphQLDto, CalendarFeedGraphQLDto> result = new HashMap<>();
        if (!isSignedIn(principal)) {
            for (GroupGraphQLDto group : sources) {
                result.put(group, null);
            }
            return result;
        }
        Set<Long> groupIds = new HashSet<>();
        for (GroupGraphQLDto group : sources) {
            groupIds.add(group.getId());
        }
        Map<Long, GroupMembership> active = groupMembershipService.findActiveForUserByGroups(groupIds, principal.id());
        String icalToken = null;
        for (GroupGraphQLDto group : sources) {
            CalendarFeedGraphQLDto feed = null;
            if (active.containsKey(group.getId())) {
                if (icalToken == null) {
                    icalToken = icalTokenFor(principal.id());
                }
                String token = tokenCodec.issue(principal.id(), OwnerType.GROUP, group.getId(), icalToken);
                feed = new CalendarFeedGraphQLDto(urlBuilder.groupFeedUrl(group.getSlug(), token), true);
            }
            result.put(group, feed);
        }
        return result;
    }

    private Map<Long, String> orgSlugsOfReadable(List<LeagueGraphQLDto> leagues, Set<Long> readableLeagueIds) {
        Set<Long> orgIds = new HashSet<>();
        for (LeagueGraphQLDto league : leagues) {
            if (readableLeagueIds.contains(league.getId())) {
                orgIds.add(league.getOrganizationId());
            }
        }
        Map<Long, String> orgSlugs = new HashMap<>();
        if (!orgIds.isEmpty()) {
            for (Organization org : organizationService.findAllByIds(orgIds)) {
                orgSlugs.put(org.getId(), org.getSlug());
            }
        }
        return orgSlugs;
    }

    // Read first so a page view does not write; create only for a user who has never had a token.
    private String icalTokenFor(Long userId) {
        return userIcalTokenService
                .findIcalToken(userId)
                .orElseGet(() -> userIcalTokenService.getOrCreateIcalToken(userId));
    }

    private static boolean isSignedIn(PlaygroundPrincipal principal) {
        return principal != null && !SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id());
    }
}
