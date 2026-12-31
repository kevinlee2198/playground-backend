package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ChangingASeriesIntegrationTest extends AbstractSeriesIntegrationTest {

    private static final String REC_CENTER = "{ own: { name: \"Rec Center\" } }";
    private static final String BEACH_HALL = "{ own: { name: \"Beach Hall\" } }";

    @Test
    void theGamesThatAreThere_getTheNewTimeLengthPlacesPlaceAndSettings_andKeepTheirAnswers() {
        Account ann = member("ann");
        String seriesId = weekly("places: 4, place: " + REC_CENTER);
        List<String> games = groups.comingGames(seriesId);
        says(ann, sayIn(games.getLast()));
        says(admin, sayCannot(games.getLast()));
        does(admin, "cancelGame(input: { gameId: %s })".formatted(games.getFirst()));

        update(
                seriesId,
                "startTime: \"20:30\", durationMinutes: 60, places: 6, place: %s, court: \"Court 2\","
                                .formatted(BEACH_HALL)
                        + " gameDefaults: { tennis: { format: DOUBLES, bestOf: 5 } }");

        assertThat(planned(seriesId))
                .containsExactly(
                        new Planned(tomorrow + "T20:30", 60, 6, "Beach Hall", "Court 2", "DOUBLES", 5),
                        new Planned(tomorrow.plusWeeks(1) + "T20:30", 60, 6, "Beach Hall", "Court 2", "DOUBLES", 5));
        assertThat(answersOf(games.getLast())).isEqualTo(Map.of(ann.id(), "IN", admin.id(), "OUT"));
        assertThat(gamesOf(seriesId))
                .extracting(game -> game.get("gameStatus"))
                .containsExactly("CANCELLED", "SCHEDULED");
    }

    @Test
    void whatSomebodyChangedByHandInOneGame_stays_andTheRestFollows() {
        String seriesId = weekly("places: 4, place: " + REC_CENTER);
        List<String> games = groups.comingGames(seriesId);
        updateGame(games.getFirst(), "localStart: \"%sT18:00\"".formatted(tomorrow));
        updateGame(games.getLast(), "places: 8, metadata: { tennis: { bestOf: 1 } }");

        update(
                seriesId,
                "startTime: \"20:30\", places: 6, place: %s, gameDefaults: { tennis: { format: SINGLES, bestOf: 5 } }"
                        .formatted(BEACH_HALL));

        assertThat(planned(seriesId))
                .containsExactly(
                        new Planned(tomorrow + "T18:00", 90, 6, "Beach Hall", null, "SINGLES", 5),
                        new Planned(tomorrow.plusWeeks(1) + "T20:30", 90, 8, "Beach Hall", null, "SINGLES", 1));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "localStart: \"%sT18:00\"",
                "places: 8",
                "place: { own: { name: \"Beach Hall\" } }",
                "court: \"Court 2\"",
                "metadata: { tennis: { bestOf: 1 } }"
            })
    void aGameSaysThatItWasChangedByHand(String change) {
        String seriesId = weekly("places: 4, place: " + REC_CENTER);
        String gameId = groups.comingGames(seriesId).getLast();
        assertThat(changedByHand(seriesId)).containsExactly(false, false);

        updateGame(gameId, change.formatted(tomorrow.plusWeeks(1)));

        assertThat(changedByHand(seriesId)).containsExactly(false, true);
    }

    @Test
    void aGameThatIsLikeItsSeriesAgain_isNotChangedByHand_andFollows() {
        String seriesId = weekly("places: 4");
        updateGame(groups.firstGame(seriesId), "places: 8");
        update(seriesId, "places: 8");
        assertThat(changedByHand(seriesId)).containsExactly(false, false);

        update(seriesId, "places: 6");

        assertThat(planned(seriesId)).extracting(Planned::places).containsExactly(6, 6);
    }

    @Test
    void aGuestOfTheGroup_isNotToldThatAGameWasChangedByHand_andNoOtherGameIs() {
        Account stranger = account("stranger-" + UUID.randomUUID());
        String gameId = groups.firstGame(weekly("places: 4"));
        updateGame(gameId, "places: 8");
        invite(stranger, gameId);

        assertThat(changedByHand(admin, gameId)).isTrue();
        assertThat(changedByHand(stranger, gameId)).isFalse();
        assertThat(changedByHand(admin, comingGame(admin, TENNIS_SINGLES, "PUBLIC", Duration.ofDays(3), 4)))
                .isFalse();
    }

    @Test
    void ofACancelledGame_nobodyIsToldThatItsPlaceDiffers_butThatAnotherValueDoes() {
        Account ann = member("ann");
        String gameId = groups.firstGame(weekly("places: 4, place: " + REC_CENTER));
        does(admin, "cancelGame(input: { gameId: %s })".formatted(gameId));
        assertThat(changedByHand(ann, gameId)).isFalse();

        jdbcTemplate.update("UPDATE game SET place_name = 'A park' WHERE id = ?", Long.valueOf(gameId));
        assertThat(changedByHand(ann, gameId)).isFalse();

        jdbcTemplate.update("UPDATE game SET places = 8 WHERE id = ?", Long.valueOf(gameId));
        assertThat(changedByHand(ann, gameId)).isTrue();
    }

    @Test
    void whetherGamesWereChangedByHand_costsTheSameForOneSeriesAndForMany() {
        weekly("places: 4");
        long forOne = statementsOfTheGroupsGames(2);
        for (int more = 0; more < 3; more++) {
            weekly("places: 4");
        }

        assertThat(statementsOfTheGroupsGames(8)).isEqualTo(forOne);
    }

    @Test
    void aGameMovedToAnotherDay_keepsItsDayAndTime() {
        String seriesId = weekly("places: 4");
        String gameId = groups.comingGames(seriesId).getLast();
        updateGame(gameId, "localStart: \"%sT19:00\"".formatted(tomorrow.plusDays(8)));

        update(seriesId, "startTime: \"20:30\"");

        assertThat(planned(seriesId))
                .extracting(Planned::localStart)
                .containsExactly(tomorrow + "T20:30", tomorrow.plusDays(8) + "T19:00");
    }

    @Test
    void aGameOfToday_keepsItsTime_ifTheNewOneHasPassed() {
        ZoneId middayNow = whereItIsMidday();
        does(admin, "updateGroup(input: { groupId: %s, timezone: \"%s\" })".formatted(groupId, middayNow));
        LocalDate today = LocalDate.now(middayNow);
        String seriesId = groups.createSeries(GroupTestFixtures.weeklyFrom(
                groupId, today.atTime(17, 0), "places: 4, gameDefaults: " + TENNIS_SINGLES));

        update(seriesId, "startTime: \"09:00\", durationMinutes: 60, places: 6");

        assertThat(planned(seriesId).subList(0, 2))
                .containsExactly(
                        new Planned(today + "T17:00", 60, 6, null, null, "SINGLES", null),
                        new Planned(today.plusWeeks(1) + "T09:00", 60, 6, null, null, "SINGLES", null));
    }

    @Test
    void morePlaces_whoWaitedIsIn_andFewerPlaces_nobodyIsOut() {
        Account ann = member("ann");
        Account ben = member("ben");
        String seriesId = weekly("places: 1");
        String gameId = groups.comingGames(seriesId).getLast();
        says(ann, sayIn(gameId));
        says(ben, sayIn(gameId));
        assertThat(waitingIn(gameId)).containsExactly(ben.id());

        update(seriesId, "places: 4");
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ann.id(), "IN", ben.id(), "IN"));

        update(seriesId, "places: 1");
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ann.id(), "IN", ben.id(), "IN"));
    }

    @Test
    void aGameThatHasTeams_keepsItsFormat_andOneWithoutTeamsGetsTheNewOne() {
        Account ann = member("ann");
        String seriesId = weeklyOf(BASKETBALL, "places: 10");
        List<String> games = groups.comingGames(seriesId);
        does(admin, addSide(games.getLast(), "Blue", ann.id()));

        update(seriesId, "gameDefaults: { basketball: { format: THREE_ON_THREE } }");

        assertThat(gamesOf(seriesId, "metadata { ... on BasketballGameMetadata { format } }"))
                .extracting(game -> map(game.get("metadata")).get("format"))
                .containsExactly("THREE_ON_THREE", "FIVE_ON_FIVE");

        update(seriesId, "gameDefaults: { basketball: { format: THREE_ON_THREE, periods: 2 } }");
        assertThat(gamesOf(seriesId, "metadata { ... on BasketballGameMetadata { format } }"))
                .extracting(game -> map(game.get("metadata")).get("format"))
                .containsExactly("THREE_ON_THREE", "FIVE_ON_FIVE");
    }

    @Test
    void singlesPlayersWithASideEach_areInWithoutOne_onceTheSeriesPlaysDoubles() {
        Account ann = member("ann");
        String seriesId = weekly("places: 2");
        String gameId = groups.comingGames(seriesId).getLast();
        says(ann, sayIn(gameId));
        assertThat(sidesIn(gameId)).isOne();

        update(seriesId, "places: 4, gameDefaults: { tennis: { format: DOUBLES } }");

        assertThat(sidesIn(gameId)).isZero();
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ann.id(), "IN"));
        assertThat(planned(seriesId)).extracting(Planned::format).containsOnly("DOUBLES");
    }

    @Test
    void aNewLastDay_cancelsLaterGamesWithSomebodyInWaitingOrInvited_andTheEmptyOnesAreGone() {
        Account ann = member("ann");
        String played = weekly("places: 4");
        String invited = weekly("places: 4");
        String empty = weekly("places: 4");
        String declined = weekly("places: 4");
        says(ann, sayIn(groups.comingGames(played).getLast()));
        invite(ann, groups.comingGames(invited).getLast());
        says(ann, sayCannot(groups.comingGames(declined).getLast()));

        List.of(played, invited, empty, declined).forEach(seriesId -> does(admin, endOn(tomorrow, seriesId)));

        assertThat(List.of(played, invited))
                .allSatisfy(seriesId -> assertThat(gamesOf(seriesId))
                        .extracting(game -> game.get("gameStatus"))
                        .containsExactly("SCHEDULED", "CANCELLED"));
        assertThat(List.of(empty, declined))
                .allSatisfy(seriesId -> assertThat(datesOf(seriesId)).containsExactly(tomorrow));
        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id FROM notification WHERE template = 'GAME_CANCELLED' AND user_id = ?",
                        Long.class,
                        ann.id()))
                .isNotEmpty();
    }

    @Test
    void twoAdministratorsWhoChangeItAtOnce_bothChangesAreInTheGames() throws Exception {
        Account other = member("other");
        groups.changeRole(groupId, other.id(), "ADMIN");
        String seriesId = weekly("places: 4");

        assertThat(whileTheSeriesIsBusy(
                        seriesId,
                        () -> mutationTypename(admin, updateCall(seriesId, "startTime: \"20:30\"")),
                        () -> mutationTypename(other, updateCall(seriesId, "places: 6"))))
                .containsOnly("UpdateGameSeriesResponse");

        assertThat(planned(seriesId)).allSatisfy(game -> {
            assertThat(game.localStart()).endsWith("T20:30");
            assertThat(game.places()).isEqualTo(6);
        });
    }

    @Test
    void aGameMadeWhileTheSeriesChanges_hasTheNewValueEitherWay() throws Exception {
        String changedFirst = weeklyWithOnlyItsFirstGame();
        String madeFirst = weeklyWithOnlyItsFirstGame();

        whileTheSeriesIsBusy(
                changedFirst,
                () -> mutationTypename(admin, updateCall(changedFirst, "startTime: \"20:30\"")),
                () -> makeAhead(changedFirst));
        whileTheSeriesIsBusy(
                madeFirst,
                () -> makeAhead(madeFirst),
                () -> mutationTypename(admin, updateCall(madeFirst, "startTime: \"20:30\"")));

        assertThat(List.of(changedFirst, madeFirst))
                .allSatisfy(seriesId -> assertThat(planned(seriesId))
                        .extracting(Planned::localStart)
                        .containsExactly(tomorrow + "T20:30", tomorrow.plusWeeks(1) + "T20:30"));
    }

    @Test
    void aGameMadeWhileTheGroupMovesToAnotherZone_isAtTheClockTimeThere() throws Exception {
        String seriesId = weeklyWithOnlyItsFirstGame();
        String move = "updateGroup(input: { groupId: %s, timezone: \"Europe/Paris\" })".formatted(groupId);

        assertThat(whileTheGroupIsBusy(() -> makeAhead(seriesId), () -> mutationTypename(admin, move)))
                .containsExactly("made", "UpdateGroupResponse");

        assertThat(gamesOf(seriesId, "localStart timeZone"))
                .containsExactly(
                        Map.of("localStart", tomorrow + "T19:00", "timeZone", "Europe/Paris"),
                        Map.of("localStart", tomorrow.plusWeeks(1) + "T19:00", "timeZone", "Europe/Paris"));
    }

    private List<Object> changedByHand(String seriesId) {
        return gamesOf(seriesId, "changedByHand").stream()
                .map(game -> game.get("changedByHand"))
                .toList();
    }

    private static boolean changedByHand(Account viewer, String gameId) {
        return viewer.tester()
                .document("query { game(id: %s) { changedByHand } }".formatted(gameId))
                .execute()
                .path("game.changedByHand")
                .entity(Boolean.class)
                .get();
    }

    private long statementsOfTheGroupsGames(int games) {
        return StatementCounter.preparedStatements(() -> admin.tester()
                        .document("query { group(id: %s) { games(first: 20) { edges { node { changedByHand } } } } }"
                                .formatted(groupId))
                        .execute()
                        .path("group.games.edges[*].node.changedByHand")
                        .entityList(Boolean.class)
                        .hasSize(games))
                .count();
    }

    private void update(String seriesId, String fields) {
        assertThat(mutationTypename(admin, updateCall(seriesId, fields))).isEqualTo("UpdateGameSeriesResponse");
    }

    private static String updateCall(String seriesId, String fields) {
        return "updateGameSeries(input: { seriesId: %s, %s })".formatted(seriesId, fields);
    }

    private void updateGame(String gameId, String fields) {
        does(admin, "updateGame(input: { id: %s, %s })".formatted(gameId, fields));
    }

    private long sidesIn(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_side WHERE game_id = ?", Long.class, Long.valueOf(gameId));
    }

    private static ZoneId whereItIsMidday() {
        int hoursAhead = 12 - ZonedDateTime.now(ZoneOffset.UTC).getHour();
        return ZoneId.of("Etc/GMT%+d".formatted(-hoursAhead));
    }

    private List<Planned> planned(String seriesId) {
        return gamesOf(seriesId, """
                        id localStart startDate endDate places place { name } court
                        metadata { ... on TennisGameMetadata { format bestOf } }
                        """).stream()
                .map(game -> {
                    Map<String, Object> place = map(game.get("place"));
                    Map<String, Object> settings = map(game.get("metadata"));
                    return new Planned(
                            (String) game.get("localStart"),
                            minutesOf(game),
                            (Integer) game.get("places"),
                            place == null ? null : (String) place.get("name"),
                            (String) game.get("court"),
                            (String) settings.get("format"),
                            (Integer) settings.get("bestOf"));
                })
                .toList();
    }

    private static long minutesOf(Map<String, Object> game) {
        return ZonedDateTime.parse((String) game.get("startDate"))
                .until(ZonedDateTime.parse((String) game.get("endDate")), ChronoUnit.MINUTES);
    }

    private record Planned(
            String localStart,
            long minutes,
            Integer places,
            String place,
            String court,
            String format,
            Integer bestOf) {}
}
