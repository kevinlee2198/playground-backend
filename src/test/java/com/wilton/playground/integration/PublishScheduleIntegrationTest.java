package com.wilton.playground.integration;

import static com.wilton.playground.integration.LeagueTestFixtures.publishSchedule;
import static com.wilton.playground.integration.LeagueTestFixtures.scheduleRow;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class PublishScheduleIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String PUBLISHED = "PublishScheduleResponse";
    private static final String TAKEN_BACK = "TakeBackScheduleResponse";
    private static final String INPUT = "InputError";

    @Autowired
    private GameRepository gameRepository;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String season;
    private String reds;
    private String blues;
    private LocalDateTime firstEvening;

    @BeforeEach
    void aSeasonWithTwoTeams() {
        admin = account("schedule-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        season = leagues.createSeason(leagueId);
        reds = leagues.createTeam(season, "Reds");
        blues = leagues.createTeam(season, "Blues");
        firstEvening = LeagueTestFixtures.newYorkClockTime(Instant.now())
                .plusDays(7)
                .truncatedTo(ChronoUnit.DAYS)
                .withHour(19);
    }

    @Nested
    class Publishing {

        @Test
        void makesEveryGame_withTheTeamsAndTheirPlayers_andNoOwner() {
            Account red = player("schedule-red", reds);
            Account blue = player("schedule-blue", blues);
            Account both = player("schedule-both", reds);
            leagues.addPlayerToTeam(blues, leagues.memberId(leagueId, both.id()));
            String typed = leagues.addTypedName(leagueId, "Typed Tess");
            leagues.addPlayerToTeam(blues, typed);

            Map<String, Object> answer = mutation(
                    admin,
                    publishSchedule(
                            season,
                            "place: { own: { name: \"Beach Hall\" } },",
                            List.of("{ homeTeamId: %s, awayTeamId: %s, localStart: \"%s\", court: \" Court 3 \" }"
                                    .formatted(reds, blues, firstEvening))),
                    "... on PublishScheduleResponse { season { id } }");

            assertThat(answer).containsEntry("season", Map.of("id", season));
            assertThat(jdbcTemplate.queryForMap("""
                            SELECT visibility, kind, game_status, place_name, court, time_zone, stat_entry_mode, created_by,
                                   to_char(start_date AT TIME ZONE time_zone, 'YYYY-MM-DD"T"HH24:MI') AS start
                            FROM game"""))
                    .containsEntry("visibility", "PUBLIC")
                    .containsEntry("kind", "REGULAR")
                    .containsEntry("game_status", "SCHEDULED")
                    .containsEntry("place_name", "Beach Hall")
                    .containsEntry("court", "Court 3")
                    .containsEntry("time_zone", "America/New_York")
                    .containsEntry("stat_entry_mode", null)
                    .containsEntry("created_by", admin.id())
                    .containsEntry("start", firstEvening.toString());
            assertThat(jdbcTemplate.queryForList(
                            "SELECT league_team_id FROM game_side ORDER BY side_number", Long.class))
                    .containsExactly(Long.valueOf(reds), Long.valueOf(blues));
            assertThat(playersOf(reds)).containsExactlyInAnyOrder(red.id(), both.id());
            assertThat(playersOf(blues)).containsExactlyInAnyOrder(blue.id(), null);
            assertThat(rows("game_member")).isZero();
            assertThat(rows("basketball_game_metadata")).isOne();
        }

        @Test
        void sixtyGames_areMadeOrNone() {
            assertThat(answer(admin, publish(null, 60, reds, blues))).isEqualTo(PUBLISHED);
            assertThat(rows("game")).isEqualTo(60);
            assertThat(answer(admin, takeBack(null))).isEqualTo(TAKEN_BACK);
            assertThat(rows("game")).isZero();

            List<String> lastInThePast =
                    new ArrayList<>(Collections.nCopies(59, scheduleRow(reds, blues, firstEvening)));
            lastInThePast.add(scheduleRow(reds, blues, firstEvening.minusYears(1)));
            assertThat(answer(admin, publishSchedule(season, "", lastInThePast)))
                    .isEqualTo(INPUT);
            assertThat(rows("game")).isZero();
        }

        @Test
        void whatMustBeFixed_writesNothing() {
            String row = scheduleRow(reds, blues, firstEvening);

            assertThat(answer(admin, publishSchedule(season, "", List.of()))).isEqualTo(INPUT);
            assertThat(answer(admin, publish(null, 401, reds, blues))).isEqualTo(INPUT);
            assertThat(answer(admin, publishSchedule(season, "", List.of(row, scheduleRow(reds, reds, firstEvening)))))
                    .isEqualTo(INPUT);
            assertThat(answer(admin, publishSchedule(season, "", List.of(row.replace(" }", ", court: \"Court 3\" }")))))
                    .isEqualTo(INPUT);
            assertThat(rows("game")).isZero();
        }

        @Test
        void aTeamFromElsewhere_orArchived_isRefused_andNothingIsWritten() {
            String elsewhere = leagues.createTeam(leagues.createSeason(leagueId, "Autumn"), "Greens");
            String withAPast = leagues.createTeam(season, "Whites");
            jdbcTemplate.update("UPDATE league_team SET archived_at = now() WHERE id = ?", Long.valueOf(withAPast));

            for (String other : List.of(elsewhere, withAPast, "999999999")) {
                assertThat(answer(
                                admin,
                                publishSchedule(
                                        season,
                                        "",
                                        List.of(
                                                scheduleRow(reds, blues, firstEvening),
                                                scheduleRow(reds, other, firstEvening)))))
                        .isEqualTo(REFUSED);
            }
            assertThat(rows("game")).isZero();
        }

        @Test
        void twice_isRefused_whileAGameIsComing_andAPlayedOneIsInNobodysWay() {
            leagues.scheduleGameThatHasBegun(season, reds, blues, "PUBLIC");
            assertThat(answer(admin, publish(null, 2, reds, blues))).isEqualTo(PUBLISHED);

            assertThat(answer(admin, publish(null, 2, reds, blues))).isEqualTo(REFUSED);

            assertThat(rows("game")).isEqualTo(3);
        }

        @Test
        void aCancelledGame_isNotInTheWay() {
            String game = leagues.scheduleGame(season, reds, blues, "PUBLIC");
            assertThat(can("season", season, "PUBLISH_SCHEDULE")).isFalse();
            MemberTestFixtures.does(admin.tester(), "cancelGame(input: { gameId: %s })".formatted(game));

            assertThat(can("season", season, "PUBLISH_SCHEDULE")).isTrue();
            assertThat(answer(admin, publish(null, 1, reds, blues))).isEqualTo(PUBLISHED);
        }

        @Test
        void aLeagueForSingles_hasNoSchedule() {
            String singles =
                    leagues.createLeague(null, "Singles League", "PUBLIC", "tennis: { format: SINGLES, bestOf: 3 }");
            String singlesSeason = leagues.createSeason(singles);
            String one = leagues.createTeam(singlesSeason, "One");
            String two = leagues.createTeam(singlesSeason, "Two");

            assertThat(can("season", singlesSeason, "PUBLISH_SCHEDULE")).isFalse();
            assertThat(answer(admin, publishSchedule(singlesSeason, "", List.of(scheduleRow(one, two, firstEvening)))))
                    .isEqualTo(REFUSED);
            assertThat(rows("game")).isZero();
        }

        @Test
        void aGameWithinADay_countsAsReminded() {
            LocalDateTime soon = LeagueTestFixtures.newYorkClockTime(
                    Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));

            assertThat(answer(
                            admin,
                            publishSchedule(
                                    season,
                                    "",
                                    List.of(scheduleRow(reds, blues, soon), scheduleRow(blues, reds, firstEvening)))))
                    .isEqualTo(PUBLISHED);

            assertThat(jdbcTemplate.queryForList("""
                            SELECT r.kind FROM game_reminder_sent r
                            JOIN game g ON g.id = r.game_id AND g.start_date < now() + interval '1 day'""", String.class)).containsExactly("DAY_BEFORE");
            assertThat(rows("game_reminder_sent")).isOne();
        }

        @Test
        void twoOrganizersAtOnce_makeOneSchedule() throws Exception {
            Account second = account("schedule-second-admin");
            leagues.addMember(leagueId, second.tester(), second.id());
            leagues.changeRole(leagueId, second.id(), "ADMIN");

            assertThat(whileTheSeasonIsHeld(
                            () -> answer(admin, publish(null, 3, reds, blues)),
                            () -> answer(second, publish(null, 3, blues, reds))))
                    .containsExactly(PUBLISHED, REFUSED);

            assertThat(rows("game")).isEqualTo(3);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whoTakesATypedNameMeanwhile_isInEachGameOnce(boolean takesItFirst) throws Exception {
            Account tess = player("schedule-tess", blues);
            String typed = leagues.addTypedName(leagueId, "Typed Tess");
            leagues.addPlayerToTeam(reds, typed);
            Callable<String> takes = () -> answer(tess, "claimMember(memberId: %s)".formatted(typed));
            Callable<String> publishes = () -> answer(admin, publish(null, 2, reds, blues));

            if (takesItFirst) {
                assertThat(whileTheLeagueIsHeld(takes, publishes)).containsExactly("ClaimMemberResponse", PUBLISHED);
            } else {
                assertThat(whileTheLeagueIsHeld(publishes, takes)).containsExactly(PUBLISHED, "ClaimMemberResponse");
            }

            assertThat(jdbcTemplate.queryForList(
                            "SELECT p.user_id FROM game_athlete a JOIN person p ON p.id = a.person_id", Long.class))
                    .containsExactly(tess.id(), tess.id());
        }

        @Test
        void atACourtInAnotherZone_eachGameStartsAtTheClockTimeThere() {
            String losAngeles = """
                    place: { own: {
                      name: "Court", address: { city: "Los Angeles", country: "US" }
                      coordinates: { latitude: 34.05, longitude: -118.24 }
                    } },""";

            assertThat(answer(
                            admin,
                            publishSchedule(season, losAngeles, List.of(scheduleRow(reds, blues, firstEvening)))))
                    .isEqualTo(PUBLISHED);

            assertThat(jdbcTemplate.queryForMap("""
                            SELECT time_zone,
                                   to_char(start_date AT TIME ZONE 'America/Los_Angeles', 'YYYY-MM-DD"T"HH24:MI') AS start
                            FROM game"""))
                    .containsEntry("time_zone", "America/Los_Angeles")
                    .containsEntry("start", firstEvening.toString());
        }
    }

    @Nested
    class TakingBack {

        @Test
        void inTheMiddleOfTheSeason_takesWhatIsAhead_andLeavesWhatWasPlayed() {
            String over = leagues.scheduleGameThatHasBegun(season, reds, blues, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), LeagueTestFixtures.forfeit(over, leagues.sideId(over, "Reds")));
            String playing = leagues.scheduleGameThatHasBegun(season, reds, blues, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), "startGame(input: { id: %s })".formatted(playing));
            String neverStarted = leagues.scheduleGameThatHasBegun(season, reds, blues, "PUBLIC");
            String decidedEarly = leagues.scheduleGame(season, reds, blues, "PUBLIC");
            MemberTestFixtures.does(
                    admin.tester(), LeagueTestFixtures.forfeit(decidedEarly, leagues.sideId(decidedEarly, "Reds")));
            assertThat(answer(admin, publish(null, 3, reds, blues))).isEqualTo(PUBLISHED);
            leagues.scheduleGame(season, blues, reds, "PRIVATE");
            String cancelled = leagues.scheduleGame(season, blues, reds, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), "cancelGame(input: { gameId: %s })".formatted(cancelled));

            assertThat(answer(admin, takeBack(null))).isEqualTo(TAKEN_BACK);

            assertThat(jdbcTemplate.queryForList("SELECT id FROM game", String.class))
                    .containsExactlyInAnyOrder(over, playing, neverStarted, decidedEarly);
            assertThat(answer(admin, takeBack(null))).isEqualTo(REFUSED);
        }

        @Test
        void withOnlyACancelledGameAhead_isRefused() {
            String game = leagues.scheduleGame(season, reds, blues, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), "cancelGame(input: { gameId: %s })".formatted(game));

            assertThat(can("season", season, "TAKE_BACK_SCHEDULE")).isFalse();
            assertThat(answer(admin, takeBack(null))).isEqualTo(REFUSED);
            assertThat(rows("game")).isOne();
        }

        @Test
        void aGameStartedBeforeItsTime_stays() {
            String playing = leagues.scheduleGame(season, reds, blues, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), "startGame(input: { id: %s })".formatted(playing));
            leagues.scheduleGame(season, blues, reds, "PUBLIC");

            assertThat(answer(admin, takeBack(null))).isEqualTo(TAKEN_BACK);

            assertThat(jdbcTemplate.queryForList("SELECT id FROM game", String.class))
                    .containsExactly(playing);
        }

        @Test
        void aGameDecidedMeanwhile_stays() throws Exception {
            String game = leagues.scheduleGame(season, reds, blues, "PUBLIC");
            String winner = leagues.sideId(game, "Reds");
            leagues.scheduleGame(season, blues, reds, "PUBLIC");

            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(game))) {
                assertThat(gate.runInQueueOrder(
                                () -> answer(admin, LeagueTestFixtures.forfeit(game, winner)),
                                () -> answer(admin, takeBack(null))))
                        .containsExactly("ForfeitGameResponse", TAKEN_BACK);
            }

            assertThat(jdbcTemplate.queryForList("SELECT id FROM game", String.class))
                    .containsExactly(game);
        }
    }

    @Nested
    class InDivisions {

        private String monday;
        private String tuesday;
        private String greens;
        private String whites;

        @BeforeEach
        void twoDivisionsOfTwoTeams() {
            monday = leagues.createDivision(season, "Monday");
            tuesday = leagues.createDivision(season, "Tuesday");
            greens = leagues.createTeam(season, "Greens");
            whites = leagues.createTeam(season, "Whites");
        }

        private void split() {
            List.of(reds, blues).forEach(team -> LeagueTestFixtures.putInDivision(jdbcTemplate, team, monday));
            List.of(greens, whites).forEach(team -> LeagueTestFixtures.putInDivision(jdbcTemplate, team, tuesday));
        }

        @Test
        void eachHasItsOwnSchedule_whateverTheOtherPlays() {
            split();
            assertThat(answer(admin, publish(monday, 2, reds, blues))).isEqualTo(PUBLISHED);
            leagues.scheduleGame(season, blues, greens, "PUBLIC");
            assertOffers(monday, false, true);
            assertOffers(tuesday, true, false);

            assertThat(answer(admin, publish(tuesday, 3, greens, whites))).isEqualTo(PUBLISHED);
            assertThat(answer(admin, publish(monday, 2, reds, blues))).isEqualTo(REFUSED);
            assertThat(rows("game")).isEqualTo(6);

            assertThat(answer(admin, takeBack(monday))).isEqualTo(TAKEN_BACK);
            assertThat(rows("game")).isEqualTo(4);
            assertThat(answer(admin, takeBack(monday))).isEqualTo(REFUSED);
            assertOffers(monday, true, false);
            assertOffers(tuesday, false, true);
        }

        @Test
        void aGameBetweenTwoDivisions_standsInNobodysWay() {
            split();
            leagues.scheduleGame(season, blues, greens, "PUBLIC");

            assertOffers(monday, true, false);
            assertThat(answer(admin, publish(monday, 1, reds, blues))).isEqualTo(PUBLISHED);
            assertThat(answer(admin, publish(tuesday, 1, greens, whites))).isEqualTo(PUBLISHED);
        }

        @Test
        void aTeamThatLeftTheDivision_refusesTheWholeSchedule() {
            split();
            LeagueTestFixtures.putInDivision(jdbcTemplate, whites, monday);

            assertThat(answer(
                            admin,
                            publishSchedule(
                                    season,
                                    "divisionId: %s,".formatted(monday),
                                    List.of(
                                            scheduleRow(reds, blues, firstEvening),
                                            scheduleRow(reds, greens, firstEvening)))))
                    .isEqualTo(REFUSED);
            assertThat(rows("game")).isZero();
        }

        @Test
        void aTeamMovedWhileThePublishWaits_refusesIt_andTheOtherWayRoundTheMoveIsRefused() throws Exception {
            split();
            String move = "updateLeagueTeam(input: { teamId: %s, divisionId: %s })".formatted(blues, tuesday);
            LeagueTestFixtures.putInDivision(jdbcTemplate, whites, monday);

            assertThat(whileTheLeagueIsHeld(
                            () -> answer(admin, move), () -> answer(admin, publish(monday, 1, reds, blues))))
                    .containsExactly("UpdateLeagueTeamResponse", REFUSED);
            assertThat(rows("game")).isZero();

            assertThat(whileTheLeagueIsHeld(
                            () -> answer(admin, publish(monday, 1, reds, whites)),
                            () -> answer(admin, move.replace(blues, reds))))
                    .containsExactly(PUBLISHED, REFUSED);
        }

        @Test
        void aScheduleOfTheWholeSeason_canBeTakenBack_afterANewTeamStandsInADivision() {
            assertThat(answer(admin, publish(null, 2, reds, blues))).isEqualTo(PUBLISHED);
            LeagueTestFixtures.putInDivision(jdbcTemplate, leagues.createTeam(season, "Blacks"), monday);

            assertSeasonOffers(false, true);
            assertThat(answer(admin, takeBack(null))).isEqualTo(TAKEN_BACK);
            assertSeasonOffers(false, false);
            assertThat(answer(admin, publish(null, 2, reds, blues))).isEqualTo(REFUSED);
            assertThat(rows("game")).isZero();
        }

        @Test
        void whileADivisionHasASchedule_theWholeSeasonCannotBeTakenBack() {
            split();
            assertThat(answer(admin, publish(monday, 1, reds, blues))).isEqualTo(PUBLISHED);
            assertThat(answer(admin, publish(tuesday, 1, greens, whites))).isEqualTo(PUBLISHED);

            assertSeasonOffers(false, false);
            assertThat(answer(admin, takeBack(null))).isEqualTo(REFUSED);
            assertThat(rows("game")).isEqualTo(2);
        }

        @Test
        void aSeasonSplitAfterARoundWasPlayed_keepsThatRound() {
            String round = leagues.scheduleGameThatHasBegun(season, reds, blues, "PUBLIC");
            split();

            assertThat(answer(admin, publish(monday, 2, reds, blues))).isEqualTo(PUBLISHED);
            assertThat(answer(admin, takeBack(monday))).isEqualTo(TAKEN_BACK);

            assertThat(jdbcTemplate.queryForList("SELECT id FROM game", String.class))
                    .containsExactly(round);
        }

        @Test
        void aDivisionOfAnotherSeason_isRefusedLikeAMissingOne() {
            split();
            String elsewhere = leagues.createDivision(leagues.createSeason(leagueId, "Autumn"), "Monday");
            leagues.scheduleGame(season, reds, blues, "PUBLIC");

            for (String other : List.of(elsewhere, "999999999")) {
                assertThat(answer(admin, publish(other, 1, reds, blues))).isEqualTo(REFUSED);
                assertThat(answer(admin, takeBack(other))).isEqualTo(REFUSED);
            }
            assertThat(rows("game")).isOne();
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 1})
        void aDivisionWithFewerThanTwoTeams_hasNoSchedule(int teams) {
            List.of(reds, blues)
                    .subList(0, teams)
                    .forEach(team -> LeagueTestFixtures.putInDivision(jdbcTemplate, team, monday));

            assertOffers(monday, false, false);
            assertThat(answer(admin, publish(monday, 1, reds, blues))).isEqualTo(REFUSED);
        }

        private void assertOffers(String division, boolean publish, boolean takeBack) {
            assertThat(can("division", division, "PUBLISH_SCHEDULE")).isEqualTo(publish);
            assertThat(can("division", division, "TAKE_BACK_SCHEDULE")).isEqualTo(takeBack);
        }

        private void assertSeasonOffers(boolean publish, boolean takeBack) {
            assertThat(can("season", season, "PUBLISH_SCHEDULE")).isEqualTo(publish);
            assertThat(can("season", season, "TAKE_BACK_SCHEDULE")).isEqualTo(takeBack);
        }
    }

    private enum Outsider {
        STRANGER,
        MEMBER,
        SCOREKEEPER,
        CAPTAIN
    }

    @ParameterizedTest
    @EnumSource
    void onlyOrganizers_publishAndTakeBack(Outsider outsider) {
        Account caller = outsider(outsider);

        assertThat(can(caller, "season", season, "PUBLISH_SCHEDULE")).isFalse();
        assertThat(answer(caller, publish(null, 1, reds, blues))).isEqualTo(REFUSED);
        assertThat(answer(admin, publish(null, 1, reds, blues))).isEqualTo(PUBLISHED);
        assertThat(can(caller, "season", season, "TAKE_BACK_SCHEDULE")).isFalse();
        assertThat(answer(caller, takeBack(null))).isEqualTo(REFUSED);
        assertThat(rows("game")).isOne();
    }

    private Account outsider(Outsider outsider) {
        return switch (outsider) {
            case STRANGER -> account("schedule-stranger");
            case MEMBER -> player("schedule-member", reds);
            case SCOREKEEPER -> {
                Account scorekeeper = player("schedule-scorekeeper", reds);
                leagues.changeRole(leagueId, scorekeeper.id(), "SCOREKEEPER");
                yield scorekeeper;
            }
            case CAPTAIN -> {
                Account captain = account("schedule-captain");
                leagues.addMember(leagueId, captain.tester(), captain.id());
                leagues.rosterAndCaptain(reds, leagues.memberId(leagueId, captain.id()), captain.id());
                yield captain;
            }
        };
    }

    private Account player(String sub, String team) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        leagues.addPlayerToTeam(team, leagues.memberId(leagueId, account.id()));
        return account;
    }

    private String publish(String division, int games, String home, String away) {
        return publishSchedule(
                season,
                division == null ? "" : "divisionId: %s,".formatted(division),
                IntStream.range(0, games)
                        .mapToObj(game -> scheduleRow(home, away, firstEvening.plusDays(game)))
                        .toList());
    }

    private String takeBack(String division) {
        return "takeBackSchedule(seasonId: %s, divisionId: %s)".formatted(season, division);
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private boolean can(String thing, String id, String action) {
        return can(admin, thing, id, action);
    }

    private boolean can(Account caller, String thing, String id, String action) {
        if (thing.equals("season")) {
            String league = jdbcTemplate.queryForObject(
                    "SELECT league_id FROM season WHERE id = ?", String.class, Long.valueOf(id));
            return caller.tester()
                    .document("{ league(idOrSlug: %s) { season(id: %s) { can(action: %s) } } }"
                            .formatted(league, id, action))
                    .execute()
                    .path("league.season.can")
                    .entity(Boolean.class)
                    .get();
        }
        return caller.tester()
                .document("{ league(idOrSlug: %s) { season(id: %s) { divisions { id can(action: %s) } } } }"
                        .formatted(leagueId, season, action))
                .execute()
                .path("league.season.divisions[?(@.id == '%s')].can".formatted(id))
                .entityList(Boolean.class)
                .get()
                .getFirst();
    }

    private List<Long> playersOf(String team) {
        return jdbcTemplate.queryForList("""
                SELECT p.user_id FROM game_athlete a
                JOIN game_side s ON s.id = a.side_id JOIN person p ON p.id = a.person_id
                WHERE s.league_team_id = ? AND a.created_by = ? AND a.created_date IS NOT NULL""", Long.class, Long.valueOf(team), admin.id());
    }

    private long rows(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private List<String> whileTheSeasonIsHeld(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "Season " + season,
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM season WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(season)))) {
            return gate.runInQueueOrder(first, second, () -> gate.awaitWaiterOn("from season where id"));
        }
    }

    private List<String> whileTheLeagueIsHeld(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            return gate.runInQueueOrder(first, second);
        }
    }
}
