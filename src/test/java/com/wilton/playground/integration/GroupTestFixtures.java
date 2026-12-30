package com.wilton.playground.integration;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class GroupTestFixtures {

    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    private final HttpGraphQlTester creator;

    GroupTestFixtures(HttpGraphQlTester creator) {
        this.creator = creator;
    }

    String createGroup(String name) {
        return creator.document("""
                        mutation { createGroup(input: {
                          requestId: "%s", name: "%s", timezone: "America/New_York"
                        }) { ... on CreateGroupResponse { group { id } } } }
                        """.formatted(UUID.randomUUID(), name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    String createGameSeries(String groupId) {
        return createSeries(groupId, "Weekly Run", "basketball: { format: FIVE_ON_FIVE, periods: 4 }");
    }

    String createSinglesSeries(String groupId) {
        return createSeries(groupId, "Weekly Singles", "tennis: { format: SINGLES, bestOf: 3 }");
    }

    String createSeries(String groupId, String name, String gameDefaults) {
        return creator.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "%s", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, gameDefaults: { %s }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(
                                groupId,
                                name,
                                LocalDateTime.now(GROUP_ZONE).plusDays(1).truncatedTo(ChronoUnit.SECONDS),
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

    void addMember(String groupId, HttpGraphQlTester member, Long memberUserId) {
        MemberTestFixtures.join(creator, "groupId", groupId, member, memberUserId);
    }

    String memberId(String groupId, Long userId) {
        return MemberTestFixtures.memberId(creator, MemberTestFixtures.GROUP, groupId, userId);
    }

    void removeMember(String groupId, Long userId) {
        MemberTestFixtures.does(creator, MemberTestFixtures.remove(memberId(groupId, userId)));
    }

    void changeRole(String groupId, Long userId, String role) {
        MemberTestFixtures.does(creator, MemberTestFixtures.changeRole(memberId(groupId, userId), role));
    }
}
