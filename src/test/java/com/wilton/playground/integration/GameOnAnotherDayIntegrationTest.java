package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GameOnAnotherDayIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate THURSDAY = LocalDate.of(2030, 1, 10);

    private Account owner;
    private Account ann;
    private Account ben;

    @BeforeEach
    void signIn() {
        owner = account("another-day-owner");
        ann = account("another-day-ann");
        ben = account("another-day-ben");
    }

    @ParameterizedTest
    @CsvSource({"19:00, 20:00", "18:30, 19:30"})
    void anotherHourOfTheDayAtThePlace_keepsTheAnswers_andAlsoTellsWhoCannotCome(LocalTime before, LocalTime after) {
        String gameId = game(TENNIS_SINGLES, THURSDAY.atTime(before), NEW_YORK, 4);
        does(ann, sayIn(gameId));
        does(ann, addGuestToSingles(gameId, "Sam"));
        does(ben, sayIn(gameId));
        does(ben, sayCannot(gameId));

        move(gameId, THURSDAY.atTime(after));

        assertThat(answersOf(gameId)).isEqualTo(Map.of(owner.id(), "IN", ann.id(), "IN", ben.id(), "OUT"));
        assertThat(guestsIn(gameId)).containsExactly("Sam");
        assertThat(toldWith("GAME_RESCHEDULED")).containsExactlyInAnyOrder(ann.id(), ben.id());
    }

    @ParameterizedTest
    @CsvSource({"2030-01-10T19:00, 2030-01-12T19:00", "2030-01-10T23:00, 2030-01-11T01:00"})
    void anotherDayAtThePlace_asksEverybodyAgain_butWhoMovedItStaysIn(LocalDateTime before, LocalDateTime after) {
        String gameId = game(BASKETBALL, before, NEW_YORK, 2);
        Account cat = account("another-day-cat");
        does(ben, sayIn(gameId));
        does(ben, sayCannot(gameId));
        does(ann, sayIn(gameId));
        does(cat, sayIn(gameId));
        assertThat(answersOf(gameId)).containsEntry(cat.id(), "WAITING");

        move(gameId, after);

        assertThat(answersOf(gameId)).isEqualTo(answers(owner, "IN", ann, null, ben, null, cat, null));
        assertThat(toldWith("GAME_RESCHEDULED")).containsExactlyInAnyOrder(ann.id(), ben.id(), cat.id());
        assertThat(offersAnAnswer(ann, gameId)).isTrue();
    }

    @Test
    void whoMovedItWithoutBeingIn_isAskedLikeTheOthers() {
        String gameId = game(TENNIS_SINGLES, THURSDAY.atTime(19, 0), NEW_YORK, 4);
        does(ann, sayIn(gameId));
        does(owner, sayCannot(gameId));

        move(gameId, THURSDAY.plusDays(2).atTime(19, 0));

        assertThat(answersOf(gameId)).isEqualTo(answers(owner, null, ann, null));
    }

    @Test
    void theTeamsAreEmpty_aPlayersGuestIsGone_andAGuestOfTheOrganizerIsStillIn() {
        String gameId = game(BASKETBALL, THURSDAY.atTime(19, 0), NEW_YORK, 10);
        does(owner, RosterMutations.addSide(gameId, "Home"));
        Long home = rosters.teamNamed("Home", Long.valueOf(gameId));
        does(owner, sayIn(gameId, home));
        does(ann, sayIn(gameId, home));
        does(ann, addGuestToTeam(gameId, home, "Sam"));
        does(owner, addGuestToTeam(gameId, home, "Dave"));

        move(gameId, THURSDAY.plusDays(2).atTime(19, 0));

        assertThat(guestsIn(gameId)).containsExactly("Dave");
        assertThat(answersOf(gameId)).isEqualTo(answers(owner, "IN", ann, null));
        assertThat(playingIn(gameId)).isEqualTo(2);
        assertThat(rosters.placesOn(home)).isEmpty();
        assertThat(rosters.teamNamesOf(Long.valueOf(gameId))).containsExactly("Home");
    }

    @Test
    void inSingles_theSideOfWhoMovedItStays_andTheOtherOneIsFree() {
        String gameId = game(TENNIS_SINGLES, THURSDAY.atTime(19, 0), NEW_YORK, 2);
        does(ann, sayIn(gameId));
        Long ownSide = rosters.sideOrNull(owner.id(), Long.valueOf(gameId));
        assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(2).contains(ownSide);

        move(gameId, THURSDAY.plusDays(2).atTime(19, 0));

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(ownSide);
        does(ben, sayIn(gameId));
        assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(2);
    }

    @Test
    void aPlayerOfALeagueGame_isAskedAgain_andKeepsTheirSide() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Another Day"), "Another Day", "PUBLIC");
        leagues.addMember(leagueId, ann.tester(), ann.id());
        String seasonId = leagues.createSeason(leagueId);
        String redsId = leagues.createTeam(seasonId, "Reds");
        String bluesId = leagues.createTeam(seasonId, "Blues");
        leagues.addPlayerToTeam(redsId, leagues.memberId(leagueId, ann.id()));
        String gameId = leagues.scheduleGame(
                seasonId,
                redsId,
                bluesId,
                "PUBLIC",
                THURSDAY.atTime(19, 0).atZone(NEW_YORK).toInstant());
        does(ann, sayCannot(gameId));
        Long side = rosters.sideOrNull(ann.id(), Long.valueOf(gameId));

        move(gameId, THURSDAY.plusDays(2).atTime(19, 0));

        assertThat(answersOf(gameId)).isEqualTo(answers(ann, null));
        assertThat(rosters.sideOrNull(ann.id(), Long.valueOf(gameId)))
                .isEqualTo(side)
                .isNotNull();
        assertThat(toldWith("GAME_RESCHEDULED")).containsExactly(ann.id());
    }

    @Test
    void aPlaceCameFreeOnTheLastDay_andTheGameMovesToLaterThatDay_soWhoWaitedIsIn() {
        ZoneId middayNow = whereItIsMidday();
        LocalDateTime tomorrow = LocalDate.now(middayNow).plusDays(1).atTime(LocalTime.of(11, 0));
        String gameId = game(TENNIS_SINGLES, tomorrow, middayNow, 1);
        does(ann, sayIn(gameId));
        does(owner, sayCannot(gameId));
        assertThat(answersOf(gameId)).containsEntry(ann.id(), "WAITING");

        move(gameId, tomorrow.plusHours(4));

        assertThat(answersOf(gameId)).containsEntry(ann.id(), "IN");
    }

    @Test
    void aStartThatHasPassed_isNotAccepted_andNothingChanges() {
        String gameId = game(TENNIS_SINGLES, THURSDAY.atTime(19, 0), NEW_YORK, 4);
        does(ann, sayIn(gameId));
        LocalDateTime anHourAgo = LocalDateTime.now(NEW_YORK).minusHours(1).truncatedTo(ChronoUnit.SECONDS);

        assertThat(mutationTypename(owner, moveCall(gameId, anHourAgo))).isEqualTo("InputError");

        assertThat(answersOf(gameId)).containsEntry(ann.id(), "IN");
        assertThat(toldWith("GAME_RESCHEDULED")).isEmpty();
    }

    @Test
    void theOldStartSentAgain_isAccepted_whenTheGameHasBegunMeanwhile() {
        String gameId = game(TENNIS_SINGLES, THURSDAY.atTime(19, 0), NEW_YORK, 4);
        jdbcTemplate.update(
                "UPDATE game SET start_date = date_trunc('minute', now()) - INTERVAL '1 hour' WHERE id = ?",
                Long.valueOf(gameId));
        String localStart =
                (String) field(body(owner, "query { game(id: %s) { localStart } }".formatted(gameId)), "game")
                        .get("localStart");

        does(
                owner,
                "updateGame(input: { id: %s, localStart: \"%s\", description: \"Court 2\" })"
                        .formatted(gameId, localStart));
    }

    private String game(String sport, LocalDateTime localStart, ZoneId timeZone, int places) {
        return createdGame(
                owner,
                "createGame(input: { sport: %s, requestId: \"%s\", localStart: \"%s\", timeZone: \"%s\", visibility: PUBLIC, places: %d })"
                        .formatted(sport, UUID.randomUUID(), localStart, timeZone, places));
    }

    private void move(String gameId, LocalDateTime localStart) {
        does(owner, moveCall(gameId, localStart));
    }

    private static String moveCall(String gameId, LocalDateTime localStart) {
        return "updateGame(input: { id: %s, localStart: \"%s\" })".formatted(gameId, localStart);
    }

    private static void does(Account person, String call) {
        assertThat(mutationTypename(person, call)).endsWith("Response");
    }

    private static Map<Long, String> answers(Object... accountsAndAnswers) {
        Map<Long, String> answers = new HashMap<>();
        for (int at = 0; at < accountsAndAnswers.length; at += 2) {
            answers.put(((Account) accountsAndAnswers[at]).id(), (String) accountsAndAnswers[at + 1]);
        }
        return answers;
    }

    private static boolean offersAnAnswer(Account viewer, String gameId) {
        return (boolean) field(body(viewer, "query { game(id: %s) { can(action: ANSWER) } }".formatted(gameId)), "game")
                .get("can");
    }

    private List<String> guestsIn(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT p.name FROM game_athlete a JOIN person p ON p.id = a.person_id"
                        + " WHERE a.game_id = ? AND p.user_id IS NULL",
                String.class,
                Long.valueOf(gameId));
    }

    private long playingIn(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_athlete WHERE game_id = ? AND plays", Long.class, Long.valueOf(gameId));
    }
}
