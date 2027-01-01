package com.wilton.playground.integration;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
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

    String createSeriesOfOneGame(String groupId) {
        LocalDateTime tomorrow = tomorrow();
        return createSeries(weeklyFrom(
                groupId,
                tomorrow,
                "lastDay: \"%s\", gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }"
                        .formatted(tomorrow.toLocalDate())));
    }

    String createSeries(String groupId, String name, String gameDefaults) {
        return createSeries(
                weeklyFrom(groupId, tomorrow(), "name: \"%s\", gameDefaults: { %s }".formatted(name, gameDefaults)));
    }

    private static LocalDateTime tomorrow() {
        return LocalDateTime.now(GROUP_ZONE).plusDays(1).truncatedTo(ChronoUnit.SECONDS);
    }

    String createSeries(String createGameSeriesCall) {
        return creator.document("mutation { %s { ... on CreateGameSeriesResponse { series { id } } } }"
                        .formatted(createGameSeriesCall))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    static String weeklyFrom(String groupId, LocalDateTime firstStart, String otherFields) {
        return seriesOn(List.of(firstStart.getDayOfWeek()), groupId, firstStart, otherFields);
    }

    static String everyDayFrom(String groupId, LocalDateTime firstStart, String otherFields) {
        return seriesOn(List.of(DayOfWeek.values()), groupId, firstStart, otherFields);
    }

    private static String seriesOn(List<DayOfWeek> days, String groupId, LocalDateTime firstStart, String otherFields) {
        return """
                createGameSeries(input: {
                  requestId: "%s", groupId: %s, days: %s, firstDay: "%s", startTime: "%s", durationMinutes: 90, %s
                })""".formatted(
                UUID.randomUUID(), groupId, days, firstStart.toLocalDate(), firstStart.toLocalTime(), otherFields);
    }

    String planGame(String groupId, String sport) {
        String planning = AbstractGameRecordingIntegrationTest.createGame(sport, "PRIVATE", Duration.ofHours(1), null)
                .replace("places: null", "groupId: " + groupId);
        return creator.document("mutation { %s { ... on CreateGameResponse { game { id } } } }".formatted(planning))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    String firstGame(String seriesId) {
        return comingGames(seriesId).getFirst();
    }

    String firstGameOwnedBy(Long ownerId, String seriesId) {
        String gameId = firstGame(seriesId);
        giveTo(ownerId, gameId);
        return gameId;
    }

    private void giveTo(Long ownerId, String gameId) {
        creator.document("mutation { transferGameOwnership(input: { gameId: %s, userId: %d }) { __typename } }"
                        .formatted(gameId, ownerId))
                .execute()
                .path("transferGameOwnership.__typename")
                .entity(String.class)
                .isEqualTo("TransferGameOwnershipResponse");
    }

    List<String> comingGames(String seriesId) {
        return creator.document("""
                        query { myGroups(first: 50) { edges { node { series(id: %s) { comingGames { id } } } } } }
                        """.formatted(seriesId))
                .execute()
                .path("myGroups.edges[*].node.series.comingGames[*].id")
                .entityList(String.class)
                .get();
    }

    String addTypedName(String groupId, String name) {
        return MemberTestFixtures.addTypedName(creator, "groupId", groupId, name);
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
