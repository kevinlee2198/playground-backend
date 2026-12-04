package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.springframework.graphql.test.tester.GraphQlTester;

final class CalendarFeedUrls {

    private static final Pattern TOKEN_USER_ID = Pattern.compile("token=v1\\.\\d+\\.");

    private CalendarFeedUrls() {}

    static String leagueFeedPath(GraphQlTester viewer, String leagueId) {
        return path(viewer.document("query { league(idOrSlug: \"%s\") { calendarFeed { url } } }".formatted(leagueId))
                .execute()
                .path("league.calendarFeed.url")
                .entity(String.class)
                .get());
    }

    static String groupFeedPath(GraphQlTester viewer, String groupId) {
        return path(viewer.document("query { group(idOrSlug: \"%s\") { calendarFeed { url } } }".formatted(groupId))
                .execute()
                .path("group.calendarFeed.url")
                .entity(String.class)
                .get());
    }

    static String withUserId(String feedPath, Long userId) {
        assertThat(feedPath).containsPattern(TOKEN_USER_ID);
        return TOKEN_USER_ID.matcher(feedPath).replaceFirst("token=v1." + userId + ".");
    }

    static String withUnknownGroupSlug(String groupFeedPath) {
        return "/ical/group/no-such-group.ics" + groupFeedPath.substring(groupFeedPath.indexOf("?token="));
    }

    private static String path(String url) {
        assertThat(url).startsWith(AbstractIntegrationTest.API_BASE_URL);
        return url.substring(AbstractIntegrationTest.API_BASE_URL.length());
    }
}
