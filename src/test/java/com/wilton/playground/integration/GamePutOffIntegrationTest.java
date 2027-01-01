package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameReminders;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class GamePutOffIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SCORE = "{ points: 3 }";
    private static final String MOVED = "UpdateGameResponse";
    private static final Instant NEW_START =
            Instant.now().plus(Duration.ofDays(5)).truncatedTo(ChronoUnit.MINUTES);

    @Autowired
    private GameReminders gameReminders;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String homeTeamId;
    private String awayTeamId;
    private Sides sides;

    @BeforeEach
    void aGameThatShouldHaveStarted() {
        admin = account("put-off-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Put-off Org"), "Put-off League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
        sides = sidesOf(leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC"));
    }

    @Test
    void whoJoinedOrLeftInBetween_isInOrOut_andWhoStoodInStays() {
        Account stays = member("put-off-stays");
        join(homeTeamId, stays);
        Account leaves = member("put-off-leaves");
        String theirPlace = join(homeTeamId, leaves);
        Account changesSides = member("put-off-changes-sides");
        String atHome = join(homeTeamId, changesSides);
        Account standsIn = member("put-off-stands-in");
        assertThat(mutationTypename(admin, rosters.addToTeam(sides.first(), standsIn.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        rosters.letTheStartPass(sides.gameId());
        leagues.removeTeamPlayer(theirPlace);
        join(awayTeamId, changesSides);
        leagues.removeTeamPlayer(atHome);
        Account joins = member("put-off-joins");
        join(awayTeamId, joins);
        leagues.addPlayerToTeam(awayTeamId, leagues.addTypedName(leagueId, "Sam"));
        assertThat(answersOf(sides.gameId()))
                .containsOnlyKeys(stays.id(), leaves.id(), changesSides.id(), standsIn.id());

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(rosters.membersOfTeam(sides.first())).containsExactlyInAnyOrder(stays.id(), standsIn.id());
        assertThat(rosters.membersOfTeam(sides.second())).containsExactlyInAnyOrder(changesSides.id(), joins.id());
        assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).containsExactly(rosters.guestNamed("Sam"));
    }

    @Test
    void whoLeftTheLeagueInBetween_isOut_alsoWhereTheyOnlyStoodIn() {
        Account player = member("put-off-player");
        join(homeTeamId, player);
        Account standsIn = member("put-off-stands-in");
        assertThat(mutationTypename(admin, rosters.addToTeam(sides.first(), standsIn.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        String typed = leagues.addTypedName(leagueId, "Sam");
        assertThat(mutationTypename(
                        admin,
                        RosterMutations.addAthlete(
                                UUID.randomUUID(), sides.gameId(), sides.second(), "memberId: " + typed)))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        assertThat(mutationTypename(admin, rosters.addGuestToTeam(sides.second(), "Dave")))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        rosters.letTheStartPass(sides.gameId());
        leagues.removeMember(leagueId, standsIn.id());
        MemberTestFixtures.does(admin.tester(), MemberTestFixtures.remove(typed));

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(answersOf(sides.gameId())).containsOnlyKeys(player.id());
        assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).containsExactly(rosters.guestNamed("Dave"));
    }

    @Test
    void anAccountThatTookAName_isInOnce_byItsOwnRow() {
        leagues.addPlayerToTeam(homeTeamId, leagues.addTypedName(leagueId, "Cy"));
        rosters.letTheStartPass(sides.gameId());
        Account cy = member("put-off-cy");
        rosters.giveAnAccount("Cy", cy.id());

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(jdbcTemplate.queryForList(
                        "SELECT p.source IS NULL AND p.user_id = ? FROM game_athlete a JOIN person p ON p.id = a.person_id"
                                + " WHERE a.game_id = ?",
                        Boolean.class,
                        cy.id(),
                        Long.valueOf(sides.gameId())))
                .containsExactly(true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aGameNobodyStarted_isPutOff_afterItsScoreWasObjectedTo_orReopened(boolean anotherScoreIsReopened) {
        Account player = member("put-off-player");
        String place = join(homeTeamId, player);
        Account opponent = member("put-off-opponent");
        join(awayTeamId, opponent);
        rosters.letTheStartPass(sides.gameId());
        assertScoreSent(player);
        assertObjectedTo(opponent);
        if (anotherScoreIsReopened) {
            assertScoreSent(player);
            assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(sides.gameId())))
                    .isEqualTo("ReopenGameResultResponse");
        }
        leagues.removeTeamPlayer(place);

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(startOf(sides.gameId())).isEqualTo(NEW_START);
        assertThat(answersOf(sides.gameId())).containsOnlyKeys(opponent.id());
    }

    @ParameterizedTest
    @ValueSource(strings = {"WAITING_SCORE", "CONFIRMED_RESULT", "OBJECTION_ONCE_STARTED", "SCORE", "NUMBER"})
    void aGameThatWasPlayed_isNotPutOff(String recorded) {
        Account player = member("put-off-player");
        join(homeTeamId, player);
        Account opponent = member("put-off-opponent");
        join(awayTeamId, opponent);
        rosters.letTheStartPass(sides.gameId());
        switch (recorded) {
            case "WAITING_SCORE" -> assertScoreSent(player);
            case "CONFIRMED_RESULT" -> assertScoreSent(admin);
            case "OBJECTION_ONCE_STARTED" -> {
                assertStarted();
                assertScoreSent(player);
                assertObjectedTo(opponent);
            }
            case "SCORE" -> assertLiveScoreSaved();
            default -> rosters.enterAssists(rosters.placeOf(sides.gameId(), player.id()), 2);
        }

        assertThat(putOff(sides.gameId())).isEqualTo("RefusedError");

        assertThat(startOf(sides.gameId())).isBefore(Instant.now());
    }

    @Test
    void aNumberThatWasClearedAgain_doesNotStandInTheWay() {
        Account player = member("put-off-player");
        join(homeTeamId, player);
        rosters.letTheStartPass(sides.gameId());
        Long place = rosters.placeOf(sides.gameId(), player.id());
        rosters.enterAssists(place, 1);
        jdbcTemplate.update("UPDATE basketball_stats SET assists = NULL WHERE athlete_id = ?", place);

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(startOf(sides.gameId())).isEqualTo(NEW_START);
    }

    @Test
    void whoHadANumberThatWasCleared_andLeftTheTeam_isOut() {
        Account player = member("put-off-player");
        String place = join(homeTeamId, player);
        rosters.letTheStartPass(sides.gameId());
        rosters.enterAssists(rosters.placeOf(sides.gameId(), player.id()), 1);
        jdbcTemplate.update("UPDATE basketball_stats SET assists = NULL");
        leagues.removeTeamPlayer(place);

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(answersOf(sides.gameId())).isEmpty();
    }

    @Test
    void aPickupGameWithAScore_isNotPutOffEither() {
        Sides pickup = plannedTeams(admin, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        assertThat(putOff(pickup.gameId())).isEqualTo(MOVED);
        rosters.letTheStartPass(pickup.gameId());
        assertScoreSaved(admin, pickup);

        assertThat(putOff(pickup.gameId())).isEqualTo("RefusedError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN_PROGRESS", "COMPLETE", "FINALIZED"})
    void aGameWithAScore_isNotPutOff_howeverFarItHasCome(String status) {
        rosters.letTheStartPass(sides.gameId());
        assertLiveScoreSaved();
        jdbcTemplate.update("UPDATE game SET game_status = ? WHERE id = ?", status, Long.valueOf(sides.gameId()));

        assertThat(putOff(sides.gameId())).isEqualTo("RefusedError");

        assertThat(startOf(sides.gameId())).isBefore(Instant.now());
    }

    @ParameterizedTest
    @CsvSource({"COMPLETE, false", "COMPLETE, true", "FINALIZED, false"})
    void aGameThatIsOver_isNotPutOff_thoughNothingWasEntered(String status, boolean withAPlannedEnd) {
        rosters.letTheStartPass(sides.gameId());
        bringTo(status, withAPlannedEnd);

        assertThat(putOff(sides.gameId())).isEqualTo("RefusedError");

        assertThat(startOf(sides.gameId())).isBefore(Instant.now());
    }

    @Test
    void theStartOfAGameThatIsOver_isStillCorrected() {
        rosters.startIn(sides.gameId(), Duration.ofDays(-2));
        bringTo("COMPLETE", false);
        Instant yesterday = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MINUTES);

        assertThat(moveTo(yesterday, sides.gameId())).isEqualTo(MOVED);

        assertThat(startOf(sides.gameId())).isEqualTo(yesterday);
    }

    private void bringTo(String status, boolean withAPlannedEnd) {
        jdbcTemplate.update(
                "UPDATE game SET game_status = ?, end_date = CASE WHEN ? THEN start_date + INTERVAL '90 minutes' END"
                        + " WHERE id = ?",
                status,
                withAPlannedEnd,
                Long.valueOf(sides.gameId()));
    }

    @Test
    void theGame_isRemindedOfAgain() {
        Account player = member("put-off-player");
        join(homeTeamId, player);
        Long gameId = Long.valueOf(sides.gameId());
        Instant dayBefore = startOf(sides.gameId()).minus(Duration.ofDays(1));
        assertThat(gameReminders.askAndRemind(gameId, dayBefore)).isTrue();
        assertThat(gameReminders.askAndRemind(gameId, dayBefore)).isFalse();
        rosters.letTheStartPass(sides.gameId());

        assertThat(putOff(sides.gameId())).isEqualTo(MOVED);

        assertThat(gameReminders.askAndRemind(gameId, NEW_START.minus(Duration.ofDays(1))))
                .isTrue();
    }

    private String putOff(String gameId) {
        return moveTo(NEW_START, gameId);
    }

    private String moveTo(Instant start, String gameId) {
        String zone = jdbcTemplate.queryForObject(
                "SELECT time_zone FROM game WHERE id = ?", String.class, Long.valueOf(gameId));
        return mutationTypename(
                admin,
                "updateGame(input: { id: %s, localStart: \"%s\" })"
                        .formatted(gameId, start.atZone(ZoneId.of(zone)).toLocalDateTime()));
    }

    private Instant startOf(String gameId) {
        return jdbcTemplate
                .queryForObject("SELECT start_date FROM game WHERE id = ?", Timestamp.class, Long.valueOf(gameId))
                .toInstant();
    }

    private void assertScoreSent(Account sender) {
        assertThat(mutationTypename(
                        sender, LeagueTestFixtures.report(sides.gameId(), sides.first(), 3, sides.second(), 1)))
                .isEqualTo("ReportGameResultResponse");
    }

    private void assertObjectedTo(Account opponent) {
        assertThat(mutationTypename(opponent, LeagueTestFixtures.dispute(sides.gameId())))
                .isEqualTo("DisputeGameResultResponse");
    }

    private void assertStarted() {
        assertThat(mutationTypename(admin, "startGame(input: { id: %s })".formatted(sides.gameId())))
                .isEqualTo("StartGameResponse");
    }

    private void assertLiveScoreSaved() {
        assertStarted();
        assertScoreSaved(admin, sides);
    }

    private static void assertScoreSaved(Account caller, Sides sides) {
        assertThat(mutationTypename(caller, saveGameScore(sides, SCORE, SCORE))).isEqualTo("SaveGameScoreResponse");
    }

    private Account member(String sub) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        return account;
    }

    private String join(String teamId, Account member) {
        return leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, member.id()));
    }
}
