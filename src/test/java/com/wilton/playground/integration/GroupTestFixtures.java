package com.wilton.playground.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Shared casual-group seeding for integration tests, all through GraphQL mutations issued by one group
 * creator. Extend this class with new methods rather than adding another group fixture.
 */
final class GroupTestFixtures {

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

    /** One ACTIVE weekly BASKETBALL series in the group, starting tomorrow. */
    String createGameSeries(String groupId) {
        return creator.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, sportType: BASKETBALL,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(
                                groupId, Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    /** One ACTIVE weekly TENNIS singles series in the group, starting tomorrow: its games take individual players. */
    String createSinglesSeries(String groupId) {
        return creator.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "Weekly Singles", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, sportType: TENNIS,
                          gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(
                                groupId, Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    /** A placeholder player in the group; returns its id. */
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
