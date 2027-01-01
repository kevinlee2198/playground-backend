package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class GameSeriesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NEW_YORK = "America/New_York";
    private static final String LOS_ANGELES = "America/Los_Angeles";
    private static final String FURTHEST_EAST = "Pacific/Kiritimati";
    private static final String FURTHEST_WEST = "Pacific/Pago_Pago";
    private static final String OLD_NAME_OF_KOLKATA = "Asia/Calcutta";
    private static final String RHYTHM = "everyWeeks days firstDay lastDay startTime durationMinutes places";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private Account member;
    private Account otherMember;
    private Account stranger;
    private GroupTestFixtures groups;
    private String groupId;
    private LocalDate today;

    @BeforeEach
    void setUpGroup() {
        admin = account("series-admin");
        member = account("series-member");
        otherMember = account("series-other-member");
        stranger = account("series-stranger");
        groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup("Weekly Hoops");
        groups.addMember(groupId, member.tester(), member.id());
        groups.addMember(groupId, otherMember.tester(), otherMember.id());
        today = LocalDate.now(ZoneId.of(NEW_YORK));
    }

    @Test
    void onlyAnAdminChangesASeries_andAStrangerDoesNotLearnThatItExists() {
        String seriesId = groups.createGameSeries(groupId);
        List<String> writes = writesTo(seriesId);
        List<String> writesToNone = writesTo("999999999");

        assertRefused(member, weekly("name: \"Theirs\""));
        assertThat(refusalWithoutReference(stranger, weekly("name: \"Theirs\"")))
                .isEqualTo(refusalWithoutReference(stranger, weeklyIn("999999999", "name: \"Theirs\"")));
        for (int i = 0; i < writes.size(); i++) {
            assertRefused(member, writes.get(i));
            assertThat(refusalWithoutReference(stranger, writes.get(i)))
                    .as(writes.get(i))
                    .isEqualTo(refusalWithoutReference(stranger, writesToNone.get(i)));
            assertRefused(admin, writesToNone.get(i));
        }
        assertThat(groups.comingGames(seriesId)).hasSize(2);

        for (String write : writes) {
            assertThat(mutationTypename(admin, write)).as(write).endsWith("Response");
        }
    }

    private List<String> writesTo(String seriesId) {
        LocalDate notMadeYet = today.plusDays(22);
        return List.of(
                "updateGameSeries(input: { seriesId: %s, name: \"Renamed\" })".formatted(seriesId),
                addSkipDate(seriesId, notMadeYet),
                removeSkipDate(seriesId, notMadeYet),
                "endGameSeries(seriesId: %s, lastDay: \"%s\")".formatted(seriesId, today));
    }

    private static String addSkipDate(String seriesId, LocalDate date) {
        return "addGameSeriesSkipDate(input: { seriesId: %s, date: \"%s\" })".formatted(seriesId, date);
    }

    private static String removeSkipDate(String seriesId, LocalDate date) {
        return "removeGameSeriesSkipDate(input: { seriesId: %s, date: \"%s\" })".formatted(seriesId, date);
    }

    @Test
    void aNewSeries_readsBackAsTyped_withItsDaysInTheOrderOfTheWeek() {
        LocalDate firstDay = today.plusDays(3);
        LocalDate lastDay = firstDay.plusDays(60);

        Map<String, Object> created = series(create("""
                everyWeeks: 2, days: [WEDNESDAY, MONDAY, WEDNESDAY], firstDay: "%s", lastDay: "%s",
                startTime: "21:00", places: 12""".formatted(firstDay, lastDay), UUID.randomUUID()));

        assertThat(created)
                .containsEntry("everyWeeks", 2)
                .containsEntry("days", List.of("MONDAY", "WEDNESDAY"))
                .containsEntry("firstDay", firstDay.toString())
                .containsEntry("lastDay", lastDay.toString())
                .containsEntry("startTime", "21:00")
                .containsEntry("durationMinutes", 90)
                .containsEntry("places", 12);
    }

    @Test
    void theSameRequestTwice_makesOneSeries_alsoOnceItsGroupIsArchived() {
        UUID requestId = UUID.randomUUID();
        String call = create(everyWeekFrom(today.plusDays(1)), requestId);
        Object first = series(call).get("id");

        assertThat(series(call).get("id")).isEqualTo(first);
        assertThat(groups.comingGames((String) first)).hasSize(2);

        archiveTheGroup();
        assertThat(series(call).get("id")).isEqualTo(first);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_series", Integer.class))
                .isOne();
    }

    @Test
    void theSameRequestTwiceAtOnce_makesOneSeries_andBothAreAnsweredWithIt() throws Exception {
        String call = create(everyWeekFrom(today.plusDays(1)), UUID.randomUUID());
        Callable<String> press = () -> (String) series(call).get("id");

        List<String> answers;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "series inserts",
                () -> jdbcTemplate.execute("lock table game_series in share row exclusive mode"))) {
            answers = gate.runBothAtOnceInAnyOrder(press, press);
        }

        assertThat(answers.getFirst()).isEqualTo(answers.getLast());
        assertThat(groups.comingGames(answers.getFirst())).hasSize(2);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_series", Integer.class))
                .isOne();
    }

    @Test
    void theGroupsTimeZoneChangedWhileASeriesIsMade_countsForItsGames() throws Exception {
        String call = create(everyWeekFrom(today.plusDays(1)), UUID.randomUUID());

        String seriesId;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager, jdbcTemplate, "group", this::moveTheGroupToLosAngeles);
                ExecutorService pool = Executors.newSingleThreadExecutor()) {
            gate.hold();
            Future<String> created = pool.submit(() -> (String) series(call).get("id"));
            gate.awaitWaiters(1);
            gate.release();
            seriesId = created.get(ArchiveRaceSupport.WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(jdbcTemplate.queryForList(
                        "SELECT DISTINCT time_zone FROM game WHERE source_series_id = ?",
                        String.class,
                        Long.valueOf(seriesId)))
                .containsExactly(LOS_ANGELES);
    }

    private void moveTheGroupToLosAngeles() {
        jdbcTemplate.queryForObject(
                "SELECT id FROM community WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(groupId));
        jdbcTemplate.update("UPDATE casual_group SET timezone = ? WHERE id = ?", LOS_ANGELES, Long.valueOf(groupId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"everyWeeks: 3, days: [MONDAY]", "everyWeeks: 0, days: [MONDAY]"})
    void aRhythmTheFormCannotSend_isABadRequest_andNothingIsStored(String rhythm) {
        Map<String, Object> answer = body(
                admin,
                "mutation { %s { __typename } }"
                        .formatted(create(
                                rhythm + ", firstDay: \"%s\", startTime: \"19:00\"".formatted(today),
                                UUID.randomUUID())));

        assertThat(listOf(answer.get("errors")))
                .singleElement()
                .satisfies(error ->
                        assertThat(map(error.get("extensions"))).containsEntry("classification", "BAD_REQUEST"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_series", Integer.class))
                .isZero();
    }

    @Test
    void aLastDayBeforeTheFirst_isInput() {
        String rhythm = everyWeekFrom(today.plusDays(1)) + ", lastDay: \"%s\"".formatted(today);

        assertThat(mutationTypename(admin, create(rhythm, UUID.randomUUID()))).isEqualTo("InputError");
    }

    @Test
    void noDayChosen_isInput_andNothingIsStored() {
        String rhythm = "days: [], firstDay: \"%s\", startTime: \"19:00\"".formatted(today);

        assertThat(mutationTypename(admin, create(rhythm, UUID.randomUUID()))).isEqualTo("InputError");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_series", Integer.class))
                .isZero();
    }

    @Test
    void aSkipDateOnAnotherDayOfTheWeek_isInput() {
        String seriesId = groups.createGameSeries(groupId);

        assertThat(mutationTypename(admin, addSkipDate(seriesId, today.plusDays(23))))
                .isEqualTo("InputError");
        assertThat(mutationTypename(admin, addSkipDate(seriesId, today.plusDays(22))))
                .isEqualTo("AddGameSeriesSkipDateResponse");
    }

    @Test
    void theLastDay_canBeMoved_butNotToYesterday_andNotOnceItHasPassed() {
        String seriesId = groups.createGameSeries(groupId);
        LocalDate skipped = today.plusDays(15);
        assertThat(mutationTypename(admin, addSkipDate(seriesId, skipped))).isEqualTo("AddGameSeriesSkipDateResponse");
        String ended = "endGameSeries(seriesId: %s, lastDay: \"%s\")";

        assertThat(mutationTypename(admin, ended.formatted(seriesId, today.minusDays(1))))
                .isEqualTo("InputError");
        assertThat(mutationTypename(admin, ended.formatted(seriesId, today))).isEqualTo("EndGameSeriesResponse");
        assertThat(mutationTypename(admin, ended.formatted(seriesId, today))).isEqualTo("EndGameSeriesResponse");
        assertThat(mutationTypename(admin, ended.formatted(seriesId, today.plusDays(9))))
                .isEqualTo("EndGameSeriesResponse");
        assertThat(groups.comingGames(seriesId)).hasSize(2);

        jdbcTemplate.update(
                "UPDATE game_series SET first_day = ?, last_day = ? WHERE id = ?",
                today.minusDays(8),
                today.minusDays(1),
                Long.valueOf(seriesId));

        assertThat(mutationTypename(admin, ended.formatted(seriesId, today.minusDays(1))))
                .isEqualTo("EndGameSeriesResponse");
        assertRefused(admin, ended.formatted(seriesId, today.plusDays(9)));
        assertRefused(admin, "updateGameSeries(input: { seriesId: %s, name: \"Renamed\" })".formatted(seriesId));
        assertThat(mutationTypename(admin, addSkipDate(seriesId, skipped))).isEqualTo("AddGameSeriesSkipDateResponse");
        assertRefused(admin, addSkipDate(seriesId, skipped.plusWeeks(1)));
        assertThat(mutationTypename(admin, removeSkipDate(seriesId, skipped.plusWeeks(1))))
                .isEqualTo("RemoveGameSeriesSkipDateResponse");
        assertRefused(admin, removeSkipDate(seriesId, skipped));
    }

    @Test
    void membersReadAGameOfTheSeries_withItsGroupAndItsSeries_andStrangersDoNot() {
        String seriesId = groups.createSeries(weekly("name: \"Weekly Run\", place: { own: { name: \"Rec Center\" } }"));
        String document = "query { game(id: %s) { visibility group { id } sourceSeries { id place { name } } } }"
                .formatted(groups.firstGame(seriesId));

        assertThat(field(body(otherMember, document), "game"))
                .containsEntry("visibility", "PRIVATE")
                .containsEntry("group", Map.of("id", groupId))
                .containsEntry("sourceSeries", Map.of("id", seriesId, "place", Map.of("name", "Rec Center")));
        assertThat(body(stranger, document).get("errors")).isNotNull();
    }

    @Test
    void aGroupAdminWhoIsNotTheOwner_buildsAndDeletesTeamsWithAMemberAndAGuest() {
        String gameId = groups.firstGameOwnedBy(member.id(), groups.createGameSeries(groupId));

        String sideId = RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Shirts"));
        assertRefused(otherMember, RosterMutations.addSide(gameId, "Skins"));
        RosterMutations.sideFrom(admin.tester(), RosterMutations.addToTeam(gameId, sideId, otherMember.id()));
        RosterMutations.sideFrom(admin.tester(), RosterMutations.addGuestToTeam(gameId, sideId, "Dave"));

        otherMember
                .tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.ATHLETES))
                .execute()
                .path("game.sides[0].athletes[0].person.user.id")
                .entity(String.class)
                .isEqualTo(otherMember.id().toString())
                .path("game.sides[0].athletes[1].person.name")
                .entity(String.class)
                .isEqualTo("Dave");

        String emptySideId = RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Skins"));
        assertThat(mutationTypename(admin, RosterMutations.removeSide(emptySideId)))
                .isEqualTo(RosterMutations.SIDE_REMOVED);
    }

    @Test
    void aSinglesGame_startsWithoutAthletes_andAGroupAdminWhoIsNotTheOwner_addsAndRemovesOne() {
        String gameId = groups.firstGameOwnedBy(member.id(), groups.createSinglesSeries(groupId));
        assertThat(athleteUserIds(gameId)).isEmpty();

        String sideId =
                RosterMutations.sideFrom(admin.tester(), RosterMutations.addToSingles(gameId, otherMember.id()));
        assertThat(athleteUserIds(gameId)).containsExactly(otherMember.id().toString());

        assertThat(mutationTypename(admin, rosters.takeOff(sideId, otherMember.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
    }

    @Test
    void groupMemberWhoIsNotAParticipant_seesStatsOfTheGroupGame() {
        String gameId = groups.firstGameOwnedBy(member.id(), groups.createGameSeries(groupId));
        RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Shirts", otherMember.id()));
        assertThat(mutationTypename(member, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        assertAssistsSaved(saveAssists(member.tester(), rosters.placeOf(gameId, otherMember.id()), gameId, 7), 7);

        String statsQuery = """
                query { basketballStats(input: { gameIds: [%s] }, first: 10) { edges { node { assists } } } }
                """.formatted(gameId);
        admin.tester()
                .document(statsQuery)
                .execute()
                .path("basketballStats.edges[0].node.assists")
                .entity(Integer.class)
                .isEqualTo(7);
        stranger.tester()
                .document(statsQuery)
                .execute()
                .path("basketballStats.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void archivingTheGroup_freezesSeriesWrites_andTakesItsDatesOutOfTheCalendar() {
        String seriesId = groups.createGameSeries(groupId);
        String calendar = groupFeedPath(admin.tester(), groupId);
        String notMadeYet = "UID:series-%s-%s@".formatted(seriesId, today.plusDays(15));
        assertThat(http("GET", calendar).body()).contains(notMadeYet);

        archiveTheGroup();

        assertThat(http("GET", calendar).body()).doesNotContain(notMadeYet);
        assertRefused(admin, weekly("name: \"Another\""));
        writesTo(seriesId).forEach(write -> assertRefused(admin, write));
    }

    @Test
    void update_changesOnlyWhatIsSent_andNoLimitIsSaidWithNull() {
        String seriesId = groups.createSeries(weekly("places: 12"));

        update(seriesId, "name: \"Renamed\"");
        assertThat(rhythmOf(seriesId)).containsEntry("places", 12).containsEntry("startTime", "19:00");

        update(seriesId, "places: null, startTime: \"20:30\", durationMinutes: 60");
        assertThat(rhythmOf(seriesId))
                .containsEntry("places", null)
                .containsEntry("startTime", "20:30")
                .containsEntry("durationMinutes", 60)
                .containsEntry("firstDay", today.plusDays(1).toString());
    }

    @Test
    void aName_staysWhenItIsLeftOut_andIsTakenAwayWithNull() {
        String seriesId = groups.createSeries(weekly("name: \"Tuesday Run\""));

        update(seriesId, "durationMinutes: 60");
        assertThat(seriesOf(seriesId, "name")).containsEntry("name", "Tuesday Run");

        update(seriesId, "name: null");
        assertThat(seriesOf(seriesId, "name")).containsEntry("name", null);
    }

    @Test
    void theRunningOnes_areThoseThatCanStillBeChanged_eachByTheDayWhereItIsPlayed_andEveryPageIsFull() {
        LocalDate aDayThatIsOverInTheFarEast = LocalDate.now(ZoneId.of(FURTHEST_WEST));
        String withoutAnEnd = groups.createGameSeries(groupId);
        seriesEndingOn(aDayThatIsOverInTheFarEast, FURTHEST_EAST);
        String endsToday = seriesEndingOn(today, null);
        String endsTodayInTheFarWest = seriesEndingOn(aDayThatIsOverInTheFarEast, FURTHEST_WEST);
        seriesEndingOn(today.minusDays(1), null);

        List<String> running = new ArrayList<>();
        String cursor = null;
        for (boolean more = true; more; ) {
            Map<String, Object> page = seriesOfTheGroup(
                    "first: 1, onlyRunning: true, after: %s".formatted(cursor == null ? null : "\"" + cursor + "\""));
            assertThat(idsIn(page, _ -> true)).hasSize(1);
            running.addAll(idsIn(page, _ -> true));
            Map<String, Object> pageInfo = map(page.get("pageInfo"));
            cursor = (String) pageInfo.get("endCursor");
            more = (boolean) pageInfo.get("hasNextPage");
        }

        assertThat(running).containsExactlyInAnyOrder(endsTodayInTheFarWest, endsToday, withoutAnEnd);
        Map<String, Object> all = seriesOfTheGroup("first: 10");
        assertThat(idsIn(all, _ -> true)).hasSize(5);
        assertThat(idsIn(all, series -> (boolean) series.get("can"))).isEqualTo(running);
    }

    @Test
    void theRunningOnes_areFound_alsoWhereTheGroupsTimeZoneHasAnOldName() {
        assertThat(mutationTypename(
                        admin,
                        "updateGroup(input: { groupId: %s, timezone: \"%s\" })"
                                .formatted(groupId, OLD_NAME_OF_KOLKATA)))
                .isEqualTo("UpdateGroupResponse");
        LocalDate todayThere = LocalDate.now(ZoneId.of(OLD_NAME_OF_KOLKATA));
        String endsToday = seriesEndingOn(todayThere, null);
        seriesEndingOn(todayThere.minusDays(1), null);

        assertThat(idsIn(seriesOfTheGroup("first: 10, onlyRunning: true"), _ -> true))
                .containsExactly(endsToday);
    }

    @Test
    void update_defaultsOfTheSeriesSport_replaceTheOldOnes_andThoseOfAnotherSportAreRefused() {
        String seriesId = groups.createGameSeries(groupId);

        update(seriesId, "gameDefaults: { basketball: { format: THREE_ON_THREE } }");
        assertRefused(
                admin,
                "updateGameSeries(input: { seriesId: %s, gameDefaults: { tennis: { format: SINGLES } } })"
                        .formatted(seriesId));

        assertThat(seriesOf(seriesId, "sportType gameDefaults { ... on BasketballGameMetadata { format periods } }"))
                .containsEntry("sportType", "BASKETBALL")
                .extractingByKey("gameDefaults")
                .satisfies(defaults -> assertThat(map(defaults))
                        .containsEntry("format", "THREE_ON_THREE")
                        .containsEntry("periods", null));
    }

    @Test
    void groupMovesToAnotherTimeZone_seriesAndItsGamesKeepTheirClockTime_andTheSeriesItsLastDay() {
        LocalDate next = today.plusDays(1);
        LocalDate last = today.plusDays(22);
        String seriesId = groups.createSeries(weekly("lastDay: \"%s\"".formatted(last)));
        String madeBefore = groups.firstGame(seriesId);

        assertThat(mutationTypename(
                        admin, "updateGroup(input: { groupId: %s, timezone: \"%s\" })".formatted(groupId, LOS_ANGELES)))
                .isEqualTo("UpdateGroupResponse");

        assertThat(rhythmOf(seriesId)).containsEntry("startTime", "19:00").containsEntry("lastDay", last.toString());
        assertThat(field(body(member, "query { game(id: %s) { localStart timeZone } }".formatted(madeBefore)), "game"))
                .containsEntry("localStart", next + "T19:00")
                .containsEntry("timeZone", LOS_ANGELES);
        String calendar = http("GET", groupFeedPath(member.tester(), groupId)).body();
        assertThat(calendar)
                .contains(sevenInTheEvening(next, LOS_ANGELES))
                .contains(sevenInTheEvening(last.minusWeeks(1), LOS_ANGELES))
                .contains(sevenInTheEvening(last, LOS_ANGELES))
                .doesNotContain(sevenInTheEvening(last.plusWeeks(1), LOS_ANGELES));
    }

    private static String sevenInTheEvening(LocalDate date, String timeZone) {
        return "\r\nDTSTART:"
                + DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                        .withZone(ZoneOffset.UTC)
                        .format(ZonedDateTime.of(date, LocalTime.of(19, 0), ZoneId.of(timeZone)))
                + "\r\n";
    }

    private String weekly(String otherFields) {
        return weeklyIn(groupId, otherFields);
    }

    private String weeklyIn(String group, String otherFields) {
        return GroupTestFixtures.weeklyFrom(
                group, today.plusDays(1).atTime(19, 0), "gameDefaults: %s, %s".formatted(BASKETBALL, otherFields));
    }

    private static String everyWeekFrom(LocalDate firstDay) {
        return "days: [%s], firstDay: \"%s\", startTime: \"19:00\"".formatted(firstDay.getDayOfWeek(), firstDay);
    }

    private String create(String rhythm, UUID requestId) {
        return "createGameSeries(input: { requestId: \"%s\", groupId: %s, %s, durationMinutes: 90, gameDefaults: %s })"
                .formatted(requestId, groupId, rhythm, BASKETBALL);
    }

    private Map<String, Object> series(String createCall) {
        Map<String, Object> created =
                mutation(admin, createCall, "... on CreateGameSeriesResponse { series { id %s } }".formatted(RHYTHM));
        return map(created.get("series"));
    }

    private void update(String seriesId, String fields) {
        assertThat(mutationTypename(admin, "updateGameSeries(input: { seriesId: %s, %s })".formatted(seriesId, fields)))
                .isEqualTo("UpdateGameSeriesResponse");
    }

    private Map<String, Object> rhythmOf(String seriesId) {
        return seriesOf(seriesId, RHYTHM);
    }

    private Map<String, Object> seriesOf(String seriesId, String fields) {
        return admin.tester()
                .document("query { group(id: %s) { series(id: %s) { %s } } }".formatted(groupId, seriesId, fields))
                .execute()
                .path("group.series")
                .entity(MAP)
                .get();
    }

    private String seriesEndingOn(LocalDate lastDay, String timeZone) {
        String seriesId = groups.createGameSeries(groupId);
        jdbcTemplate.update(
                "UPDATE game_series SET first_day = ?, last_day = ?, time_zone = ? WHERE id = ?",
                lastDay.minusDays(7),
                lastDay,
                timeZone,
                Long.valueOf(seriesId));
        return seriesId;
    }

    private Map<String, Object> seriesOfTheGroup(String arguments) {
        return admin.tester()
                .document("""
                        query { group(id: %s) { gameSeries(%s) {
                          edges { node { id can(action: UPDATE) } } pageInfo { endCursor hasNextPage }
                        } } }
                        """.formatted(groupId, arguments))
                .execute()
                .path("group.gameSeries")
                .entity(MAP)
                .get();
    }

    private static List<String> idsIn(Map<String, Object> page, Predicate<Map<String, Object>> which) {
        return ((List<?>) page.get("edges"))
                .stream()
                        .map(edge -> map(map(edge).get("node")))
                        .filter(which)
                        .map(series -> (String) series.get("id"))
                        .toList();
    }

    private void archiveTheGroup() {
        assertThat(mutationTypename(admin, "archiveGroup(groupId: %s)".formatted(groupId)))
                .isEqualTo("ArchiveGroupResponse");
    }

    private List<String> athleteUserIds(String gameId) {
        return admin.tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.ATHLETES))
                .execute()
                .path("game.sides[*].athletes[*].person.user.id")
                .entityList(String.class)
                .get();
    }
}
