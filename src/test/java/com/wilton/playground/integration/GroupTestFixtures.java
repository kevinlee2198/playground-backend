package com.wilton.playground.integration;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class GroupTestFixtures {

    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    private final HttpGraphQlTester creator;

    GroupTestFixtures(HttpGraphQlTester creator) {
        this.creator = creator;
    }

    String createGroup(String name) {
        return creator.document("""
                        mutation { createGroup(input: { name: "%s", timezone: "America/New_York" }) {
                          ... on CreateGroupResponse { group { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    String createGameSeries(String groupId) {
        return createSeries(groupId, "Weekly Run", "BASKETBALL", "basketball: { format: FIVE_ON_FIVE, periods: 4 }");
    }

    String createSinglesSeries(String groupId) {
        return createSeries(groupId, "Weekly Singles", "TENNIS", "tennis: { format: SINGLES, bestOf: 3 }");
    }

    String createSeries(String groupId, String name, String sportType, String gameDefaults) {
        return creator.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "%s", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, sportType: %s, gameDefaults: { %s }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(
                                groupId,
                                name,
                                LocalDateTime.now(GROUP_ZONE).plusDays(1).truncatedTo(ChronoUnit.SECONDS),
                                sportType,
                                gameDefaults))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    String createPlaceholderPlayer(String groupId, String displayName) {
        return creator.document("""
                        mutation { createGroupPlaceholderPlayer(input: { groupId: %s, displayName: "%s" }) {
                          ... on CreateGroupPlaceholderPlayerResponse { player { id } }
                        } }
                        """.formatted(groupId, displayName))
                .execute()
                .path("createGroupPlaceholderPlayer.player.id")
                .entity(String.class)
                .get();
    }

    void addGroupMember(String groupId, Long userId) {
        creator.document("""
                        mutation { addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    void promoteToGroupAdmin(String groupId, Long userId) {
        creator.document("""
                        mutation { promoteToGroupAdmin(input: { groupId: %s, userId: %d }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("promoteToGroupAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToGroupAdminResponse");
    }
}
