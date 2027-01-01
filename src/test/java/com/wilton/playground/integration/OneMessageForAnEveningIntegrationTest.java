package com.wilton.playground.integration;

import static com.wilton.playground.integration.LeagueTestFixtures.publishSchedule;
import static com.wilton.playground.integration.LeagueTestFixtures.scheduleRow;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.league.competition.event.GamesChange;
import com.wilton.playground.league.competition.event.SeasonGamesChangedEvent;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OneMessageForAnEveningIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    private Account admin;
    private Account red;
    private Account both;
    private Account green;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String season;
    private String reds;
    private String blues;
    private String greens;
    private String whites;
    private LocalDate evening;

    @BeforeEach
    void fourTeams_andTheOrganizerPlaysToo() {
        admin = account("told-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        season = leagues.createSeason(leagueId);
        reds = leagues.createTeam(season, "Reds");
        blues = leagues.createTeam(season, "Blues");
        greens = leagues.createTeam(season, "Greens");
        whites = leagues.createTeam(season, "Whites");
        evening = LocalDate.now(NEW_YORK).plusDays(7);
        red = player("told-red", reds);
        both = player("told-both", blues);
        leagues.addPlayerToTeam(greens, leagues.memberId(leagueId, both.id()));
        green = player("told-green", greens);
        leagues.addPlayerToTeam(reds, leagues.memberId(leagueId, admin.id()));
        leagues.addPlayerToTeam(blues, leagues.addTypedName(leagueId, "Typed Tess"));
    }

    @Test
    void aPublishedSchedule_isToldOnce_alsoToSomebodyOnTwoTeams_andNotToWhoPublishedIt() {
        List<String> games = anEveningOfTwoGames();

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(red, both, green));
        assertThat(toldWith("GAME_SCHEDULED")).isEmpty();
        assertThat(messagesOf(both))
                .singleElement()
                .satisfies(message -> assertThat(message)
                        .containsEntry("change", "PUBLISHED")
                        .containsEntry("group", null)
                        .containsEntry("newSeries", null)
                        .containsEntry("season", Map.of("id", season))
                        .containsEntry("games", withIds(games))
                        .containsEntry("toDate", null)
                        .containsEntry("reason", null)
                        .hasEntrySatisfying(
                                "by",
                                by -> assertThat(map(by))
                                        .containsEntry(
                                                "user", Map.of("id", admin.id().toString()))));
        assertThat(onlyMessageOf(red)).containsEntry("games", withIds(games.subList(0, 1)));
    }

    @Test
    void aScheduleOfManyGames_namesTheFirstTwentyOfThem() {
        publish(Stream.iterate(0, week -> week < 21, week -> week + 1)
                .map(week -> scheduleRow(reds, blues, evening.plusWeeks(week).atTime(19, 0)))
                .toList());

        assertThat(onlyMessageOf(red)).containsEntry("games", withIds(gameIds().subList(0, 20)));
    }

    @Test
    void aScheduleTakenBack_isToldWithoutItsGames_toWhoHadOneThatWasOn() {
        List<String> games = anEveningOfTwoGames();
        does(red, sayIn(games.getFirst()));
        does(admin, cancel(null, List.of(games.getLast())));
        forgetWhatWasTold();

        does(admin, "takeBackSchedule(seasonId: %s)".formatted(season));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(red, both));
        assertThat(onlyMessageOf(red))
                .containsEntry("change", "TAKEN_BACK")
                .containsEntry("season", Map.of("id", season))
                .containsEntry("games", List.of());
    }

    @Test
    void aCancelledEvening_isToldOnce_withTheReason_andASecondCancelTellsNobody() {
        List<String> games = anEveningOfTwoGames();
        does(green, sayCannot(games.getLast()));
        forgetWhatWasTold();

        does(admin, cancel(" The gym is flooded ", games));
        does(admin, cancel("Another reason", games));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(red, both));
        assertThat(toldWith("GAME_CANCELLED")).isEmpty();
        assertThat(onlyMessageOf(both))
                .containsEntry("change", "CANCELLED")
                .containsEntry("reason", "The gym is flooded")
                .containsEntry("games", withIds(games));
        assertThat(reasons()).containsOnly("The gym is flooded");
    }

    @Test
    void anEveningWithACancelledGame_isCancelled_andOnlyThePeopleOfTheOthersAreTold() {
        List<String> games = anEveningOfTwoGames();
        does(admin, "cancelGame(input: { gameId: %s, note: \"No referee\" })".formatted(games.getFirst()));
        forgetWhatWasTold();

        does(admin, cancel("Storm", games));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(both, green));
        assertThat(onlyMessageOf(both)).containsEntry("games", withIds(games.subList(1, 2)));
        assertThat(reasons()).containsExactly("No referee", "Storm");
    }

    @Test
    void anEveningOnAnotherDay_isToldToWhoHadSaidNo_andToWhoIsOnTheTeamsNow() {
        List<String> games = anEveningOfTwoGames();
        does(red, sayIn(games.getFirst()));
        does(green, sayCannot(games.getLast()));
        does(admin, cancel(null, games));
        jdbcTemplate.update("UPDATE game SET start_date ="
                + " (start_date AT TIME ZONE time_zone - INTERVAL '8 days') AT TIME ZONE time_zone");
        Account joined = player("told-joined", whites);
        leagues.removeMember(leagueId, red.id());
        forgetWhatWasTold();
        LocalDate nextWeek = evening.plusDays(7);

        does(admin, move(nextWeek, games));

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(both, green, joined));
        assertThat(toldWith("GAME_RESCHEDULED")).isEmpty();
        assertThat(toldWith("GAME_RESUMED")).isEmpty();
        assertThat(onlyMessageOf(both))
                .containsEntry("change", "MOVED")
                .containsEntry("toDate", nextWeek.toString())
                .containsEntry("games", withIds(games));
    }

    @Test
    void anEveningOnAgainOnItsOwnDay_isToldForTheCancelledGameOnly_withoutWhoCannotCome() {
        List<String> games = anEveningOfTwoGames();
        does(green, sayCannot(games.getLast()));
        does(admin, cancel(null, List.of(games.getLast())));
        forgetWhatWasTold();

        does(admin, move(evening, games));
        does(admin, move(evening, games));

        assertThat(toldWith("GAMES_CHANGED")).containsExactly(both.id());
        assertThat(onlyMessageOf(both))
                .containsEntry("change", "RESUMED")
                .containsEntry("toDate", evening.toString())
                .containsEntry("games", withIds(games.subList(1, 2)));
    }

    @Test
    void inABlock_theMessageSaysWhy_butNotWho() {
        List<String> games = anEveningOfTwoGames();
        block(red, admin);
        forgetWhatWasTold();

        does(admin, cancel("The gym is flooded", games));

        Map<String, Object> message = onlyMessageOf(red);
        assertThat(message).containsEntry("reason", "The gym is flooded");
        assertThat(map(message.get("by"))).containsEntry("name", null).containsEntry("user", null);
    }

    @Test
    void theWorkThatTellsRunsTwice_everybodyIsToldOnce() {
        SeasonGamesChangedEvent event = new SeasonGamesChangedEvent(
                UUID.randomUUID(),
                Long.valueOf(season),
                GamesChange.TAKEN_BACK,
                Map.of(red.id(), List.of(), both.id(), List.of()),
                admin.id(),
                null,
                null);

        for (int run = 0; run < 2; run++) {
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(_ -> applicationEventPublisher.publishEvent(event));
            awaitEventPublicationsDrained();
        }

        assertThat(toldWith("GAMES_CHANGED")).containsExactlyElementsOf(ids(red, both));
    }

    @Test
    void tellingFortyMorePeople_costsOneInsertEach_andNothingElseMore() {
        List<String> games = anEveningOfTwoGames();
        Long whitesSide = sidesOf(games.getLast()).second();
        LongStream.range(9_000_000, 9_000_040).forEach(id -> {
            rosters.saveAccount(id, "told-" + id, "told-" + id, "Many", "Players");
            rosters.putOnTeam(id, whitesSide);
        });
        forgetWhatWasTold();

        Statements two = cancelling(games.getFirst());
        assertThat(toldWith("GAMES_CHANGED")).hasSize(2);
        Statements fortyTwo = cancelling(games.getLast());
        assertThat(toldWith("GAMES_CHANGED")).hasSize(44);

        assertThat(fortyTwo.count() - two.count()).as("%s", two).isEqualTo(40);
    }

    private Statements cancelling(String game) {
        return StatementCounter.statementsOnEveryThread(() -> {
            does(admin, cancel(null, List.of(game)));
            awaitEventPublicationsDrained();
        });
    }

    private List<String> anEveningOfTwoGames() {
        publish(List.of(
                scheduleRow(reds, blues, evening.atTime(19, 0)), scheduleRow(greens, whites, evening.atTime(20, 30))));
        return gameIds();
    }

    private void publish(List<String> rows) {
        does(admin, publishSchedule(season, "", rows));
    }

    private List<String> gameIds() {
        return jdbcTemplate.queryForList("SELECT id::text FROM game ORDER BY game.id", String.class);
    }

    private List<String> reasons() {
        return jdbcTemplate.queryForList("SELECT cancel_note FROM game ORDER BY id", String.class);
    }

    private static String cancel(String reason, List<String> games) {
        return "cancelGames(input: { gameIds: [%s], reason: %s })"
                .formatted(String.join(", ", games), reason == null ? "null" : "\"" + reason + "\"");
    }

    private static String move(LocalDate day, List<String> games) {
        return "moveGames(input: { gameIds: [%s], toDate: \"%s\" })".formatted(String.join(", ", games), day);
    }

    private static void does(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private void forgetWhatWasTold() {
        awaitEventPublicationsDrained();
        jdbcTemplate.update("DELETE FROM notification");
    }

    private Account player(String sub, String team) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        leagues.addPlayerToTeam(team, leagues.memberId(leagueId, account.id()));
        return account;
    }

    private static List<Long> ids(Account... accounts) {
        return Stream.of(accounts).map(Account::id).sorted().toList();
    }

    private static List<Map<String, String>> withIds(List<String> games) {
        return games.stream().map(game -> Map.of("id", game)).toList();
    }

    private Map<String, Object> onlyMessageOf(Account person) {
        List<Map<String, Object>> messages = messagesOf(person);
        assertThat(messages).hasSize(1);
        return messages.getFirst();
    }

    private List<Map<String, Object>> messagesOf(Account person) {
        awaitEventPublicationsDrained();
        return person
                .tester()
                .document("""
                        query { notifications(first: 50) { edges { node { __typename
                          ... on GamesChangedNotification {
                            group { id } games { id } newSeries { id }
                            season { id } change toDate reason by { name user { id } }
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
}
