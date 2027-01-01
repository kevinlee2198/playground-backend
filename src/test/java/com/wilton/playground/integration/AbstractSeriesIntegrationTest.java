package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.service.SeriesGames;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

abstract class AbstractSeriesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    private SeriesGames seriesGames;

    @Autowired
    PlatformTransactionManager transactionManager;

    Account admin;
    GroupTestFixtures groups;
    String groupId;
    LocalDate tomorrow;

    @BeforeEach
    void setUpGroup() {
        admin = account("series-admin");
        groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup("Weekly Singles");
        tomorrow = LocalDate.now(NEW_YORK).plusDays(1);
    }

    Account member(String name) {
        Account person = account("series-" + name + "-" + UUID.randomUUID());
        groups.addMember(groupId, person.tester(), person.id());
        return person;
    }

    String weekly(String otherFields) {
        return weeklyOf(TENNIS_SINGLES, otherFields);
    }

    String weeklyOf(String sport, String otherFields) {
        LocalDateTime firstStart = tomorrow.atTime(LocalTime.of(19, 0));
        return groups.createSeries(GroupTestFixtures.weeklyFrom(
                groupId, firstStart, "gameDefaults: %s, %s".formatted(sport, otherFields)));
    }

    String weeklyWithOnlyItsFirstGame() {
        return weeklyWithOnlyItsFirstGame("places: 4");
    }

    String weeklyWithOnlyItsFirstGame(String otherFields) {
        String seriesId = weekly("lastDay: \"%s\", %s".formatted(tomorrow, otherFields));
        jdbcTemplate.update("UPDATE game_series SET last_day = NULL WHERE id = ?", Long.valueOf(seriesId));
        return seriesId;
    }

    String makeAhead(String seriesId) {
        seriesGames.makeAhead(Long.valueOf(seriesId));
        return "made";
    }

    static String endOn(LocalDate lastDay, String seriesId) {
        return "endGameSeries(seriesId: %s, lastDay: \"%s\")".formatted(seriesId, lastDay);
    }

    static String alwaysIn(String seriesId) {
        return "setAlwaysIn(seriesId: %s, alwaysIn: true)".formatted(seriesId);
    }

    static String notAlwaysIn(String seriesId) {
        return "setAlwaysIn(seriesId: %s, alwaysIn: false)".formatted(seriesId);
    }

    void invite(Account person, String gameId) {
        does(admin, "transferGameOwnership(input: { gameId: %s, userId: %d })".formatted(gameId, admin.id()));
        does(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, person.id()));
    }

    static void does(Account person, String call) {
        assertThat(mutationTypename(person, call)).endsWith("Response");
    }

    static void says(Account person, String answer) {
        assertThat(mutationTypename(person, answer)).isEqualTo(ANSWERED);
    }

    List<Map<String, Object>> messagesOf(Account person) {
        awaitEventPublicationsDrained();
        return person
                .tester()
                .document("""
                        query { notifications(first: 50) { edges { node {
                          __typename ... on GamesChangedNotification {
                            group { id } games { id } newSeries { id }
                            season { id } change toDate reason by { name }
                          }
                        } } } }""")
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get()
                .stream()
                .filter(node -> "GamesChangedNotification".equals(node.get("__typename")))
                .toList();
    }

    List<String> whileTheGroupIsBusy(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(groupId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    List<String> whileTheSeriesIsBusy(String seriesId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "series",
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM game_series WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(seriesId)))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    List<LocalDate> datesOf(String seriesId) {
        return gamesOf(seriesId).stream()
                .map(game ->
                        LocalDateTime.parse((String) game.get("localStart")).toLocalDate())
                .toList();
    }

    List<Map<String, Object>> gamesOf(String seriesId) {
        return gamesOf(seriesId, "localStart visibility gameStatus places members(first: 5) { edges { node { id } } }");
    }

    List<Map<String, Object>> gamesOf(String seriesId, String fields) {
        return admin.tester()
                .document("query { group(id: %s) { series(id: %s) { comingGames { %s } } } }"
                        .formatted(groupId, seriesId, fields))
                .execute()
                .path("group.series.comingGames")
                .entityList(MAP)
                .get();
    }

    List<Long> waitingIn(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT p.user_id FROM game_athlete a JOIN person p ON p.id = a.person_id"
                        + " WHERE a.game_id = ? AND a.answer = 'WAITING' ORDER BY a.waiting_since, a.id",
                Long.class,
                Long.valueOf(gameId));
    }
}
