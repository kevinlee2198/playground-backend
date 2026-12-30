package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_MOVED;
import static com.wilton.playground.integration.RosterMutations.SIDE_REMOVED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.moveAthlete;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.removeSide;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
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

        assertThat(outcome(save(
                        organizer.tester(),
                        StatsMutation.BASKETBALL,
                        teams.gameId(),
                        "id",
                        incremented(athlete.id(), "ASSISTS", 1))))
                .isEqualTo(SAVED);

        assertThat(assistsOf(rosters.placeOn(teams.first(), athlete.id()))).isOne();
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
        Callable<String> count = () -> outcome(save(
                organizer.tester(),
                StatsMutation.BASKETBALL,
                teams.gameId(),
                "id",
                incremented(athlete.id(), "ASSISTS", 1)));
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
        assertThat(outcome(save(
                        organizer.tester(),
                        StatsMutation.BASKETBALL,
                        teams.gameId(),
                        "id",
                        row(account.id(), "assists: 2"))))
                .isEqualTo(SAVED);
    }

    private List<Integer> assistsReadFor(Account... accounts) {
        return organizer
                .tester()
                .document("query($userIds: [ID!]) { basketballStats(input: { userIds: $userIds }, first: 50) {"
                        + " edges { node { assists user { __typename } game { id } } } } }")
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
