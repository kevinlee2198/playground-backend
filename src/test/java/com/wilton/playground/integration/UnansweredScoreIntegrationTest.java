package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.job.UnansweredScoreJob;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class UnansweredScoreIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Duration SEVEN_DAYS = Duration.ofDays(7);
    private static final String CONFIRMED = "confirmed";
    private static final String LEFT_ALONE = "left alone";

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private GameResults gameResults;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private Account redsCaptain;
    private Account bluesCaptain;
    private String leagueId;
    private String seasonId;
    private String gameId;
    private String reds;
    private String blues;

    @BeforeEach
    void aGameOfTheRedsAndTheBluesThatHasBegun() {
        admin = account("unanswered-admin");
        redsCaptain = account("unanswered-reds");
        bluesCaptain = account("unanswered-blues");
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Unanswered Org"), "Unanswered League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        String redsId = leagues.createTeam(seasonId, "Reds");
        String bluesId = leagues.createTeam(seasonId, "Blues");
        captains(leagues, redsCaptain, redsId);
        captains(leagues, bluesCaptain, bluesId);
        gameId = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        reds = leagues.sideId(gameId, "Reds");
        blues = leagues.sideId(gameId, "Blues");
    }

    @Test
    void afterSevenDaysAndNotBefore_itCounts_whicheverKindOfLeagueGameItIs() {
        for (String kind : List.of("REGULAR", "PLAYOFF", "FRIENDLY")) {
            jdbcTemplate.update("UPDATE game SET kind = ? WHERE id = ?", kind, Long.valueOf(gameId));
            change(redsCaptain, report(3, 1));
            Instant counts = sentAt().plus(SEVEN_DAYS);
            assertThat(countsAt()).as(kind).isEqualTo(counts);

            assertThat(dueAt(counts.minus(Duration.ofHours(1)))).as(kind).isEmpty();
            assertThat(answerAt(counts.minus(Duration.ofHours(1)))).as(kind).isEqualTo(LEFT_ALONE);
            assertThat(dueAt(counts)).as(kind).containsExactly(Long.valueOf(gameId));
            assertThat(answerAt(counts)).as(kind).isEqualTo(CONFIRMED);

            change(admin, LeagueTestFixtures.reopen(gameId));
        }
    }

    @Test
    void theJobConfirmsItByNobody_tellsBothTeamsOnce_andTheTableCountsIt() {
        change(redsCaptain, report(3, 1));
        assertThat(wins()).containsOnly(Map.entry("Reds", 0), Map.entry("Blues", 0));
        sentDaysAgo(7);
        UnansweredScoreJob job = new UnansweredScoreJob(seasonService, gameResults);

        job.execute(null);
        assertThat(dueAt(longAfter())).isEmpty();
        job.execute(null);

        assertThat(map(game("result { state waiting { countsAt } }").get("result")))
                .containsEntry("state", "FINAL")
                .containsEntry("waiting", null);
        assertThat(wins()).containsOnly(Map.entry("Reds", 1), Map.entry("Blues", 0));
        assertThat(history()).containsExactly("RESULT_CONFIRMED by nobody [3, 1]", "RESULT_SENT by a person [3, 1]");
        assertThat(toldWith("GAME_RESULT_CONFIRMED")).containsExactlyInAnyOrder(redsCaptain.id(), bluesCaptain.id());
        for (Account captain : List.of(redsCaptain, bluesCaptain)) {
            assertThat(confirmationsReadBy(captain)).containsExactly(gameId + " by nobody");
        }
    }

    @Test
    void aScoreThatWasChanged_waitsSevenDaysAnew() {
        change(redsCaptain, report(3, 1));
        sentDaysAgo(8);

        change(redsCaptain, report(4, 1));

        assertThat(dueAt(Instant.now())).isEmpty();
        assertThat(answerAt(Instant.now())).isEqualTo(LEFT_ALONE);
        assertThat(countsAt()).isEqualTo(sentAt().plus(SEVEN_DAYS)).isAfter(Instant.now());
    }

    @Test
    void inASeasonThatIsOver_itCountsInTheTableAllTheSame() {
        change(redsCaptain, report(3, 1));
        change(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
        Instant counts = sentAt().plus(SEVEN_DAYS);
        assertThat(countsAt()).isEqualTo(counts);
        sentDaysAgo(7);

        new UnansweredScoreJob(seasonService, gameResults).execute(null);

        assertThat(map(game("result { state }").get("result"))).containsEntry("state", "FINAL");
        assertThat(wins()).containsOnly(Map.entry("Reds", 1), Map.entry("Blues", 0));
        assertThat(toldWith("GAME_RESULT_CONFIRMED")).containsExactlyInAnyOrder(redsCaptain.id(), bluesCaptain.id());
    }

    @Nested
    class NeverByItself {

        @Test
        void afterAnObjection_howeverOftenItIsSentAgain() {
            change(redsCaptain, report(3, 1));
            change(bluesCaptain, LeagueTestFixtures.dispute(gameId));
            assertNothingCountsByItself();

            change(redsCaptain, report(3, 1));
            assertTheWaitingScoreNeverCountsByItself();

            change(admin, LeagueTestFixtures.reopen(gameId));
            change(redsCaptain, report(3, 1));
            assertTheWaitingScoreNeverCountsByItself();
        }

        @Test
        void onceTheOtherTeamSentAnotherScore() {
            change(redsCaptain, report(3, 1));
            change(bluesCaptain, report(1, 3));

            assertTheWaitingScoreNeverCountsByItself();
        }

        @Test
        void whenItWasTakenBack() {
            change(redsCaptain, report(3, 1));
            change(redsCaptain, LeagueTestFixtures.withdraw(gameId));

            assertNothingCountsByItself();
        }

        @Test
        void inAnArchivedLeague() {
            change(redsCaptain, report(3, 1));
            change(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

            assertTheWaitingScoreNeverCountsByItself();
        }

        @Test
        void inAGameThatIsGone() {
            change(redsCaptain, report(3, 1));
            change(admin, "deleteGame(input: { id: %s })".formatted(gameId));

            assertThat(answerAt(longAfter())).isEqualTo(LEFT_ALONE);
        }

        private void assertTheWaitingScoreNeverCountsByItself() {
            assertThat(waiting()).containsEntry("countsAt", null);
            assertNothingCountsByItself();
        }

        private void assertNothingCountsByItself() {
            assertThat(dueAt(longAfter())).isEmpty();
            assertThat(answerAt(longAfter())).isEqualTo(LEFT_ALONE);
        }
    }

    @Nested
    class AtTheSameMomentAsACaptain {

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whoConfirms_isConfirmedOnce(boolean captainFirst) throws Exception {
            change(redsCaptain, report(3, 1));
            Callable<String> captain = () -> mutationTypename(bluesCaptain, confirm(3, 1));

            List<String> answers = inOrder(captainFirst, captain);

            assertThat(answers).containsExactly("ConfirmGameResultResponse", captainFirst ? LEFT_ALONE : CONFIRMED);
            assertThat(history())
                    .containsExactly(
                            "RESULT_CONFIRMED by " + (captainFirst ? "a person" : "nobody") + " [3, 1]",
                            "RESULT_SENT by a person [3, 1]");
            assertThat(toldWith("GAME_RESULT_CONFIRMED")).hasSize(captainFirst ? 1 : 2);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whoObjects_objectsOnlyWhenTheyAreFirst(boolean captainFirst) throws Exception {
            change(redsCaptain, report(3, 1));
            Callable<String> captain = () -> mutationTypename(bluesCaptain, LeagueTestFixtures.dispute(gameId));

            List<String> answers = inOrder(captainFirst, captain);

            assertThat(answers)
                    .isEqualTo(
                            captainFirst
                                    ? List.of("DisputeGameResultResponse", LEFT_ALONE)
                                    : List.of("RefusedError", CONFIRMED));
            assertThat(history().getFirst())
                    .isEqualTo(captainFirst ? "RESULT_OBJECTED by a person null" : "RESULT_CONFIRMED by nobody [3, 1]");
        }

        private List<String> inOrder(boolean captainFirst, Callable<String> captain) throws Exception {
            Callable<String> silence = () -> answerAt(longAfter());
            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
                return captainFirst
                        ? gate.runInQueueOrder(captain, silence)
                        : gate.runInQueueOrder(silence, captain).reversed();
            }
        }
    }

    private List<Long> dueAt(Instant now) {
        return seasonService.findGameIdsWithAnUnansweredScore(now);
    }

    private String answerAt(Instant now) {
        return gameResults.confirmUnanswered(Long.valueOf(gameId), now) ? CONFIRMED : LEFT_ALONE;
    }

    private static Instant longAfter() {
        return Instant.now().plus(Duration.ofDays(30));
    }

    private Instant sentAt() {
        return jdbcTemplate
                .queryForObject(
                        "SELECT reported_at FROM game_result WHERE id = ?", OffsetDateTime.class, Long.valueOf(gameId))
                .toInstant();
    }

    private void sentDaysAgo(int days) {
        jdbcTemplate.update(
                "UPDATE game_result SET reported_at = reported_at - make_interval(days => ?) WHERE id = ?",
                days,
                Long.valueOf(gameId));
    }

    private Instant countsAt() {
        return OffsetDateTime.parse((String) waiting().get("countsAt")).toInstant();
    }

    private Map<String, Object> waiting() {
        return map(map(game("result { waiting { countsAt } }").get("result")).get("waiting"));
    }

    private Map<String, Object> game(String asked) {
        return field(body(bluesCaptain, "{ game(id: %s) { %s } }".formatted(gameId, asked)), "game");
    }

    private List<String> history() {
        Map<String, Object> changes =
                map(game("changes(first: 20) { edges { node { action by { name } scoreAfter } } }")
                        .get("changes"));
        return listOf(changes.get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .map(change -> "%s by %s %s"
                        .formatted(change.get("action"), somebody(change.get("by")), change.get("scoreAfter")))
                .toList();
    }

    private static String somebody(Object person) {
        return person == null ? "nobody" : "a person";
    }

    private List<String> confirmationsReadBy(Account person) {
        return person
                .tester()
                .document("""
                        { notifications(first: 20) { edges { node {
                          ... on GameResultConfirmedNotification { game { id } confirmedBy { name } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get()
                .stream()
                .filter(notification -> notification.containsKey("confirmedBy"))
                .map(notification ->
                        map(notification.get("game")).get("id") + " by " + somebody(notification.get("confirmedBy")))
                .toList();
    }

    private Map<String, Integer> wins() {
        List<Map<String, Object>> rows = admin.tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { tables { rows { team { name } wins } } } } }
                        """.formatted(leagueId, seasonId))
                .execute()
                .path("league.season.tables[0].rows")
                .entityList(MAP)
                .get();
        return rows.stream()
                .collect(Collectors.toMap(
                        row -> (String) map(row.get("team")).get("name"), row -> (Integer) row.get("wins")));
    }

    private String report(int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.report(gameId, reds, redsTotal, blues, bluesTotal);
    }

    private String confirm(int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.confirm(gameId, reds, redsTotal, blues, bluesTotal);
    }

    private void captains(LeagueTestFixtures leagues, Account person, String teamId) {
        leagues.addMember(leagueId, person.tester(), person.id());
        leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, person.id()), person.id());
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
