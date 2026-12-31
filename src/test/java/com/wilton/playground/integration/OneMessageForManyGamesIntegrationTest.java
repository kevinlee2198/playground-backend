package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OneMessageForManyGamesIntegrationTest extends AbstractSeriesIntegrationTest {

    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpMembers() {
        ann = member("ann");
        ben = member("ben");
        cat = member("cat");
    }

    @Test
    void aWeeklyGameGetsAnotherTime_everybodyIsToldOnce_ofAllItsGames() {
        String seriesId = weekly("places: 1");
        List<String> games = groups.comingGames(seriesId);
        games.forEach(game -> says(ann, sayIn(game)));
        games.forEach(game -> says(ben, sayIn(game)));
        says(cat, sayCannot(games.getLast()));

        update(seriesId, "startTime: \"20:30\"");

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(everybody());
        assertThat(toldWith("GAME_RESCHEDULED")).isEmpty();
        assertThat(List.of(ann, ben, cat))
                .allSatisfy(person -> assertThat(gamesTheyAreToldOf(person)).isEqualTo(games));
    }

    @Test
    void aWeeklyGameGetsAnotherPlace_whoCannotComeToAGameIsNotToldOfThatOne() {
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);
        says(ann, sayCannot(games.getFirst()));
        games.forEach(game -> says(ben, sayCannot(game)));

        update(seriesId, "place: { own: { name: \"Beach Hall\" } }");

        assertThat(gamesTheyAreToldOf(ann)).containsExactly(games.getLast());
        assertThat(gamesTheyAreToldOf(cat)).isEqualTo(games);
        assertThat(toldWith("GAMES_CHANGED")).doesNotContain(ben.id(), admin.id());
    }

    @Test
    void aCancelledGameOfTheWeeklyGame_isNoNewsWhenTheTimeChanges() {
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);
        does(admin, "cancelGame(input: { gameId: %s })".formatted(games.getFirst()));

        update(seriesId, "startTime: \"20:30\"");

        assertThat(gamesTheyAreToldOf(ann)).containsExactly(games.getLast());
    }

    @ParameterizedTest
    @ValueSource(strings = {"startTime: \"19:00\"", "name: \"Another name\"", "places: 8", "durationMinutes: 60"})
    void aChangeThatMovesNoGame_tellsNobody(String change) {
        String seriesId = weekly("places: 4");
        groups.comingGames(seriesId).forEach(game -> says(ann, sayIn(game)));

        update(seriesId, change);
        does(admin, "updateGroup(input: { groupId: %s, timezone: \"Europe/Paris\" })".formatted(groupId));

        assertThat(toldOfAnyGame()).isZero();
    }

    @Test
    void aLastDay_alsoTellsWhoWaitsAndWhoHasNotAnswered_once() {
        String seriesId = everyDay("places: 1");
        List<String> later = groups.comingGames(seriesId);
        later.forEach(game -> says(ann, sayIn(game)));
        later.forEach(game -> says(ben, sayIn(game)));
        List<String> cancelled = later.subList(2, later.size());
        assertThat(cancelled).hasSizeGreaterThan(5);
        assertThat(waitingIn(cancelled.getFirst())).containsExactly(ben.id());

        does(admin, endOn(tomorrow.plusDays(1), seriesId));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(everybody());
        assertThat(toldWith("GAME_CANCELLED")).isEmpty();
        assertThat(List.of(ann, ben, cat))
                .allSatisfy(person -> assertThat(gamesTheyAreToldOf(person)).isEqualTo(cancelled));
    }

    @Test
    void aLastDayAfterWhichNobodyIsInAGame_tellsNobody() {
        String seriesId = weekly("places: 4");
        says(ann, sayIn(groups.firstGame(seriesId)));

        does(admin, endOn(tomorrow, seriesId));

        assertThat(toldOfAnyGame()).isZero();
    }

    @Test
    void anArchivedGroup_tellsItsPeopleOnce_ofAllItsCancelledGames() {
        List<String> games = groups.comingGames(weekly("places: 4"));
        games.forEach(game -> says(ann, sayIn(game)));
        games.forEach(game -> says(ben, sayCannot(game)));

        does(admin, "archiveGroup(groupId: %s)".formatted(groupId));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(sorted(ann, cat));
        assertThat(gamesTheyAreToldOf(ann)).isEqualTo(games);
        assertThat(messagesOf(ann).getFirst()).containsEntry("group", Map.of("id", groupId));
    }

    @Test
    void anArchivedGroupWithoutAComingGame_tellsNobody() {
        does(admin, "archiveGroup(groupId: %s)".formatted(groupId));

        assertThat(toldOfAnyGame()).isZero();
    }

    private String everyDay(String otherFields) {
        return groups.createSeries(GroupTestFixtures.everyDayFrom(
                groupId, tomorrow.atTime(19, 0), "gameDefaults: %s, %s".formatted(TENNIS_SINGLES, otherFields)));
    }

    private void update(String seriesId, String fields) {
        does(admin, "updateGameSeries(input: { seriesId: %s, %s })".formatted(seriesId, fields));
    }

    private List<Long> everybody() {
        return sorted(ann, ben, cat);
    }

    private static List<Long> sorted(Account... accounts) {
        return Stream.of(accounts).map(Account::id).sorted().toList();
    }

    private long toldOfAnyGame() {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForObject("SELECT count(*) FROM notification WHERE template LIKE 'GAME%'", Long.class);
    }

    private List<Object> gamesTheyAreToldOf(Account person) {
        return messagesOf(person).stream()
                .flatMap(message -> listOf(message.get("games")).stream())
                .map(game -> game.get("id"))
                .toList();
    }

    private List<Map<String, Object>> messagesOf(Account person) {
        awaitEventPublicationsDrained();
        return person
                .tester()
                .document("""
                        query { notifications(first: 50) { edges { node {
                          __typename ... on GamesChangedNotification { group { id } games { id } }
                        } } } }""")
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get()
                .stream()
                .filter(node -> "GamesChangedNotification".equals(node.get("__typename")))
                .toList();
    }
}
