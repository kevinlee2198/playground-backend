package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_MOVED;
import static com.wilton.playground.integration.RosterMutations.SIDE_REMOVED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.moveAthlete;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.removeSide;
import static com.wilton.playground.integration.StatsTestClient.REFUSAL;
import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class StatsOnAPlaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account organizer;
    private Account athlete;
    private Account other;
    private Sides teams;
    private Long place;

    @BeforeEach
    void aGameThatIsPlayed_withTwoAthletesOnTheHomeTeam() {
        organizer = account("place-organizer");
        athlete = account("place-athlete");
        other = account("place-other");
        teams = plannedTeams(organizer, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        for (Account account : List.of(athlete, other)) {
            assertThat(mutationTypename(organizer, rosters.addToTeam(teams.first(), account.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }
        assertThat(mutationTypename(organizer, "startGame(input: { id: %s })".formatted(teams.gameId())))
                .isEqualTo("StartGameResponse");
        place = rosters.placeOn(teams.first(), athlete.id());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whoLeavesOrIsTakenOff_takesOnlyTheirOwnNumbersAlong(boolean byTheOrganizer) {
        enterAssistsOfBoth();

        assertThat(mutationTypename(byTheOrganizer ? organizer : athlete, removeAthletes(teams.gameId(), place)))
                .isEqualTo(ATHLETES_REMOVED);

        assertThat(numbers())
                .extracting(stats -> stats.get("athlete_id"))
                .containsExactly(rosters.placeOn(teams.first(), other.id()));
    }

    @Test
    void whoComesBack_startsWithoutNumbers() {
        enterAssistsOfBoth();
        assertThat(mutationTypename(organizer, removeAthletes(teams.gameId(), place)))
                .isEqualTo(ATHLETES_REMOVED);
        assertThat(mutationTypename(organizer, rosters.addToTeam(teams.first(), athlete.id())))
                .isEqualTo(ATHLETE_ADDED);

        Long newPlace = rosters.placeOn(teams.first(), athlete.id());
        assertThat(outcome(saveAs(organizer, incremented(newPlace, "ASSISTS", 1))))
                .isEqualTo(SAVED);

        assertThat(assistsOf(newPlace)).isOne();
    }

    @Test
    void aGuest_getsNumbersFromTheOrganizer_andNotFromAPlayer_whereEachEntersTheirOwn() {
        Long guest = guestOnTheAwayTeam();
        eachEntersTheirOwn();

        assertThat(outcome(saveAs(athlete, row(guest, "assists: 4")))).isEqualTo(REFUSED);
        assertThat(numbers()).isEmpty();

        assertThat(outcome(saveAs(organizer, row(guest, "assists: 4")))).isEqualTo(SAVED);
        assertThat(assistsOf(guest)).isEqualTo(4);
        assertThat(outcome(saveAs(athlete, row(place, "assists: 1")))).isEqualTo(SAVED);
    }

    @Test
    void aGuestsRow_showsTheNameThatWasTyped_andNoAccount() {
        Long guest = guestOnTheAwayTeam();

        Map<String, Object> saved = saveAs(organizer, row(guest, "assists: 4"))
                .path("saveBasketballStats.stats[0].athlete")
                .entity(MAP)
                .get();

        assertThat(saved).containsEntry("id", guest.toString());
        assertThat(map(saved.get("person"))).containsEntry("name", "Dave").containsEntry("user", null);
    }

    @Test
    void whoWasAGuest_entersTheirOwnNumbers_onceTheyHaveAnAccount() {
        Account later = account("place-later");
        Long guest = guestOnTheAwayTeam();
        eachEntersTheirOwn();
        assertThat(outcome(saveAs(later, row(guest, "assists: 4")))).isEqualTo(REFUSED);

        rosters.giveAnAccount("Dave", later.id());

        assertThat(outcome(saveAs(later, row(guest, "assists: 4")))).isEqualTo(SAVED);
        assertThat(outcome(saveAs(later, row(place, "assists: 4")))).isEqualTo(REFUSED);
        assertThat(assistsOf(guest)).isEqualTo(4);
    }

    @Test
    void anAccountWithTwoPlaces_hasARowOfItsOwnOnEach() {
        Long guest = guestOnTheAwayTeam();
        rosters.giveAnAccount("Dave", athlete.id());
        eachEntersTheirOwn();

        assertThat(outcome(saveAs(athlete, row(place, "assists: 1")))).isEqualTo(SAVED);
        assertThat(outcome(saveAs(athlete, row(guest, "assists: 2")))).isEqualTo(SAVED);
        assertThat(outcome(saveAs(organizer, row(place, "steals: 1"), row(guest, "steals: 1"))))
                .isEqualTo(SAVED);

        assertThat(assistsReadFor(athlete)).containsExactly(1, 2);
    }

    @Test
    void aPlaceOfAnotherGame_anInventedOne_andOneThatIsGone_areRefusedAlike() {
        String otherGame = startedGame(organizer, "basketball", "format: FIVE_ON_FIVE", athlete);
        Long elsewhere = rosters.placeOf(otherGame, athlete.id());
        Long gone = rosters.placeOn(teams.first(), other.id());
        assertThat(mutationTypename(organizer, removeAthletes(teams.gameId(), gone)))
                .isEqualTo(ATHLETES_REMOVED);

        for (Long wrong : List.of(elsewhere, RosterTestFixtures.NO_PLACE, gone)) {
            for (Account saver : List.of(organizer, athlete)) {
                assertThat(answer(saveAs(saver, row(wrong, "assists: 1")), StatsMutation.BASKETBALL))
                        .isEqualTo(REFUSAL);
                assertThat(answer(
                                saveAs(saver, row(place, "assists: 1"), row(wrong, "assists: 1")),
                                StatsMutation.BASKETBALL))
                        .isEqualTo(REFUSAL);
            }
        }
        assertThat(numbers()).isEmpty();
    }

    @Test
    void theNumbersOfASide_goWithIt() {
        enterAssistsOfBoth();

        assertThat(mutationTypename(organizer, removeSide(teams.first()))).isEqualTo(SIDE_REMOVED);

        assertThat(numbers()).isEmpty();
    }

    @Test
    void theNumbersOfAGame_goWithIt() {
        enterAssistsOfBoth();

        assertThat(mutationTypename(organizer, "deleteGame(input: { id: %s })".formatted(teams.gameId())))
                .isEqualTo("DeleteGameResponse");

        assertThat(numbers()).isEmpty();
    }

    @Test
    void theNumbersOfAGuest_moveWithTheirPlace_andGoWithIt() {
        assertThat(mutationTypename(organizer, addGuestToTeam(teams.gameId(), teams.first(), "Dave")))
                .isEqualTo(ATHLETE_ADDED);
        Long guest = rosters.placesOn(teams.first()).getLast();
        rosters.enterAssists(guest, 4);
        List<Map<String, Object>> before = numbers();

        assertThat(mutationTypename(organizer, moveAthlete(guest, teams.second())))
                .isEqualTo(ATHLETE_MOVED);
        assertThat(numbers()).isEqualTo(before).hasSize(1);

        assertThat(mutationTypename(organizer, removeAthletes(teams.gameId(), guest)))
                .isEqualTo(ATHLETES_REMOVED);
        assertThat(numbers()).isEmpty();
    }

    @Test
    void theNumbersOfAGuestWhoWasGivenAnAccount_areFoundByThatAccount() {
        Account later = account("place-later");
        rosters.putGuestOnTeam("Dave", organizer.id(), teams.second());
        rosters.enterAssists(rosters.placesOn(teams.second()).getFirst(), 4);

        rosters.giveAnAccount("Dave", later.id());

        assertThat(assistsReadFor(later)).containsExactly(4);
    }

    @Test
    void aList_costsTheSame_forOneRowAndForMany() {
        saveAssists(athlete);
        long forOne = StatementCounter.preparedStatements(
                        () -> assertThat(assistsReadFor(athlete, other)).hasSize(1))
                .count();
        saveAssists(other);

        StatementCounter.Statements forTwo = StatementCounter.preparedStatements(
                () -> assertThat(assistsReadFor(athlete, other)).hasSize(2));

        assertThat(forTwo.count()).as("%s", forTwo).isEqualTo(forOne);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aCountAndAMoveAtOnce_bothHappen(boolean theCountIsFirst) throws Exception {
        enterAssistsOfBoth();
        Callable<String> count = () -> outcome(saveAs(organizer, incremented(place, "ASSISTS", 1)));
        Callable<String> move = () -> mutationTypename(organizer, moveAthlete(place, teams.second()));

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager, jdbcTemplate, "game", () -> rosters.lockGameOf(teams.first()))) {
            if (theCountIsFirst) {
                assertThat(gate.runInQueueOrder(count, move)).containsExactly(SAVED, ATHLETE_MOVED);
            } else {
                assertThat(gate.runInQueueOrder(move, count)).containsExactly(ATHLETE_MOVED, SAVED);
            }
        }

        assertThat(rosters.placesOn(teams.second())).containsExactly(place);
        assertThat(assistsOf(place)).isEqualTo(3);
    }

    private void enterAssistsOfBoth() {
        saveAssists(athlete);
        saveAssists(other);
    }

    private void saveAssists(Account account) {
        assertThat(outcome(saveAs(organizer, row(rosters.placeOn(teams.first(), account.id()), "assists: 2"))))
                .isEqualTo(SAVED);
    }

    private GraphQlTester.Response saveAs(Account saver, String... rows) {
        return save(saver.tester(), StatsMutation.BASKETBALL, teams.gameId(), ATHLETE, rows);
    }

    private Long guestOnTheAwayTeam() {
        assertThat(mutationTypename(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave")))
                .isEqualTo(ATHLETE_ADDED);
        return rosters.placesOn(teams.second()).getFirst();
    }

    private void eachEntersTheirOwn() {
        assertThat(mutationTypename(
                        organizer,
                        "updateGame(input: { id: %s, statEntryMode: SELF_REPORT })".formatted(teams.gameId())))
                .isEqualTo("UpdateGameResponse");
    }

    private List<Integer> assistsReadFor(Account... accounts) {
        return organizer
                .tester()
                .document("query($userIds: [ID!]) { basketballStats(input: { userIds: $userIds }, first: 50) {"
                        + " edges { node { assists athlete { person { user { id } } } game { id } } } } }")
                .variable("userIds", List.of(accounts).stream().map(Account::id).toList())
                .execute()
                .path("basketballStats.edges[*].node.assists")
                .entityList(Integer.class)
                .get();
    }

    private int assistsOf(Long athleteId) {
        return jdbcTemplate.queryForObject(
                "SELECT assists FROM basketball_stats WHERE athlete_id = ?", Integer.class, athleteId);
    }

    private List<Map<String, Object>> numbers() {
        return jdbcTemplate.queryForList("SELECT * FROM basketball_stats ORDER BY id");
    }
}
