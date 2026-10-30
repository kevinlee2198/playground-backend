package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.springframework.graphql.test.tester.GraphQlTester;

/** Feed URLs read from {@code calendarFeed { url }}, as request paths for {@link AbstractIntegrationTest#http}. */
final class CalendarFeedUrls {

    /** {@code playground.api-base-url} set by {@link AbstractIntegrationTest}. */
    static final String BASE = "https://api.playground.test";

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

    /** {@code feedPath} with the token's userId segment swapped: claims to be that user, with someone else's MAC. */
    static String withUserId(String feedPath, Long userId) {
        assertThat(feedPath).containsPattern(TOKEN_USER_ID);
        return TOKEN_USER_ID.matcher(feedPath).replaceFirst("token=v1." + userId + ".");
    }

    private static String path(String url) {
        assertThat(url).startsWith(BASE);
        return url.substring(BASE.length());
    }
}
