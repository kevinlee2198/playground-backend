package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_MOVED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.moveAthlete;
import static com.wilton.playground.integration.RosterTestFixtures.NO_PLACE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class MoveAthleteIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int ROUNDS = 3;
    private static final String ORGANIZER = "move-organizer";
    private static final String ON_MOVED = "... on MoveAthleteResponse { side { id athletes { id } } }";
    private static final String SIDES = "... on GameChangedEvent { game { revision sides { id athletes { id } } } }";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account organizer;
    private Account athlete;
    private Account other;
    private Account stranger;

    @BeforeEach
    void setUpAccounts() {
        organizer = account(ORGANIZER);
        athlete = account("move-athlete");
        other = account("move-other");
        stranger = account("move-stranger");
    }

    @Nested
    class Doubles {

        private Sides teams;
        private Long place;

        @BeforeEach
        void theAthleteIsOnTheHomeTeam() {
            teams = upcomingTeams("tennis", "{ format: DOUBLES }");
            place = placeOf(athlete, teams.first());
        }

        @Test
        void anAthlete_movesThemselves_butNobodyElse() {
            Long guest = guestOn(teams.first());

            assertNothingChanges(athlete, moveAthlete(guest, teams.second()), "RefusedError");

            Map<String, Object> moved = mutation(athlete, moveAthlete(place, teams.second()), ON_MOVED);
            assertThat(moved)
                    .containsEntry("__typename", ATHLETE_MOVED)
                    .containsEntry(
                            "side",
                            Map.of(
                                    "id",
                                    teams.second().toString(),
                                    "athletes",
                                    List.of(Map.of("id", place.toString()))));
            assertThat(rosters.placesOn(teams.first())).containsExactly(guest);
        }

        @Test
        void anOrganizer_movesAGuest() {
            Long guest = guestOn(teams.first());

            done(organizer, moveAthlete(guest, teams.second()));

            assertThat(rosters.placesOn(teams.first())).containsExactly(place);
            assertThat(rosters.placesOn(teams.second())).containsExactly(guest);
            assertThat(rosters.guestNamesOnTeam(teams.second())).containsExactly("Dave");
        }

        @Test
        void anOrganizer_movesIntoAFullTeam_andAnAthleteDoesNot() {
            Long first = placeOf(other, teams.second());
            Long second = guestOn(teams.second());

            assertNothingChanges(athlete, moveAthlete(place, teams.second()), "RefusedError");
            done(organizer, moveAthlete(place, teams.second()));

            assertThat(rosters.placesOn(teams.first())).isEmpty();
            assertThat(rosters.placesOn(teams.second())).containsExactly(place, first, second);
        }

        @Test
        void anOrganizer_exchangesTwoPartners() {
            Long partner = guestOn(teams.first());
            Long opponent = placeOf(other, teams.second());
            Long theirPartner = placeOf(stranger, teams.second());

            done(organizer, moveAthlete(partner, teams.second()));
            done(organizer, moveAthlete(opponent, teams.first()));

            assertThat(rosters.placesOn(teams.first())).containsExactly(place, opponent);
            assertThat(rosters.placesOn(teams.second())).containsExactly(partner, theirPartner);
        }

        @Test
        void aStranger_getsOneAnswer_forEveryPlaceAndTeam() {
            Sides another = upcomingTeams("tennis", "{ format: DOUBLES }");
            Long elsewhere = placeOf(athlete, another.first());
            List<Map<String, Object>> before = saved();

            List<Map<String, Object>> answers = Stream.of(
                            moveAthlete(place, teams.second()),
                            moveAthlete(place, teams.first()),
                            moveAthlete(NO_PLACE, teams.second()),
                            moveAthlete(elsewhere, teams.second()),
                            moveAthlete(place, NO_PLACE))
                    .map(call -> refusalWithoutReference(stranger, call))
                    .toList();

            assertThat(answers)
                    .hasSize(5)
                    .allSatisfy(answer -> assertThat(answer)
                            .containsEntry("__typename", "RefusedError")
                            .isEqualTo(answers.getFirst()));
            assertThat(saved()).isEqualTo(before);
        }

        @Test
        void aPlaceOrATeam_ofAnotherGame_orNone_isRefused() {
            Sides another = upcomingTeams("tennis", "{ format: DOUBLES }");

            for (Account caller : List.of(organizer, athlete)) {
                assertNothingChanges(caller, moveAthlete(place, another.second()), "RefusedError");
                assertNothingChanges(caller, moveAthlete(place, NO_PLACE), "RefusedError");
                assertNothingChanges(caller, moveAthlete(NO_PLACE, teams.second()), "RefusedError");
            }
        }

        @Test
        void aCancelledGame_keepsItsTeams() {
            assertThat(mutationTypename(organizer, "cancelGame(input: { gameId: %s })".formatted(teams.gameId())))
                    .isEqualTo("CancelGameResponse");

            assertNothingChanges(organizer, moveAthlete(place, teams.second()), "RefusedError");
            assertNothingChanges(athlete, moveAthlete(place, teams.second()), "RefusedError");
        }

        @Test
        void acrossABlock_onlyTheOrganizerMoves() {
            block(athlete, organizer);

            assertNothingChanges(athlete, moveAthlete(place, teams.second()), "RefusedError");
            done(organizer, moveAthlete(place, teams.second()));
        }

        @Test
        void joiningTheOtherTeam_isNoWayToMove() {
            assertNothingChanges(athlete, addToTeam(teams.gameId(), teams.second(), athlete.id()), "RefusedError");
            assertNothingChanges(organizer, addToTeam(teams.gameId(), teams.second(), athlete.id()), "InputError");
        }

        @Test
        void theSameMoveTwice_isDone_andTellsTheGameOnce() {
            long before = gameRevision(organizer.tester(), teams.gameId());

            try (GameEventFeed feed =
                    GameEventFeed.listening(authenticatedWsTester(ORGANIZER), teams.gameId(), SIDES)) {
                done(athlete, moveAthlete(place, teams.second()));
                assertNothingChanges(athlete, moveAthlete(place, teams.second()), ATHLETE_MOVED);
                assertNothingChanges(organizer, moveAthlete(place, teams.second()), ATHLETE_MOVED);
                done(organizer, moveAthlete(place, teams.first()));

                assertThat(feed.next()).isEqualTo(changedTo(before + 1, List.of(), List.of(place)));
                assertThat(feed.next()).isEqualTo(changedTo(before + 2, List.of(place), List.of()));
            }
        }

        @RepeatedTest(ROUNDS)
        void theSameMoveByTwoPeopleAtOnce_isDoneOnce() throws Exception {
            long before = gameRevision(organizer.tester(), teams.gameId());
            String call = moveAthlete(place, teams.second());

            assertThat(oneAfterTheOtherWaited(
                            () -> mutationTypename(organizer, call), () -> mutationTypename(athlete, call)))
                    .containsExactly(ATHLETE_MOVED, ATHLETE_MOVED);

            assertThat(rosters.placesOn(teams.second())).containsExactly(place);
            assertThat(gameRevision(organizer.tester(), teams.gameId())).isEqualTo(before + 1);
        }

        @RepeatedTest(ROUNDS)
        void twoPeopleMoveAtOnceForTheLastPlace_theFirstGetsIt_theOtherIsRefused() throws Exception {
            Long partner = placeOf(other, teams.first());
            Long opponent = guestOn(teams.second());

            assertThat(oneAfterTheOtherWaited(
                            () -> mutationTypename(other, moveAthlete(partner, teams.second())),
                            () -> mutationTypename(athlete, moveAthlete(place, teams.second()))))
                    .containsExactly(ATHLETE_MOVED, "RefusedError");

            assertThat(rosters.placesOn(teams.first())).containsExactly(place);
            assertThat(rosters.placesOn(teams.second())).containsExactlyInAnyOrder(partner, opponent);
        }

        @Test
        void aMoveWaitsWhileTheAthleteLeaves_andIsRefused() throws Exception {
            assertThat(oneAfterTheOtherWaited(
                            () -> mutationTypename(athlete, RosterMutations.removeAthletes(teams.gameId(), place)),
                            () -> mutationTypename(organizer, moveAthlete(place, teams.second()))))
                    .containsExactly(RosterMutations.ATHLETES_REMOVED, "RefusedError");

            assertThat(rosters.placesOn(teams.second())).isEmpty();
        }

        private List<String> oneAfterTheOtherWaited(Callable<String> first, Callable<String> second) throws Exception {
            try (GameRowLockGate gate = GameRowLockGate.holding(
                    transactionManager, jdbcTemplate, "game", () -> rosters.lockGameOf(teams.first()))) {
                return gate.runInQueueOrder(first, second);
            }
        }

        private Map<String, Object> changedTo(long revision, List<Long> home, List<Long> away) {
            return Map.of(
                    "__typename",
                    GameEventFeed.GAME_CHANGED,
                    "game",
                    Map.of(
                            "revision",
                            (int) revision,
                            "sides",
                            List.of(side(teams.first(), home), side(teams.second(), away))));
        }

        private static Map<String, Object> side(Long id, List<Long> places) {
            return Map.of(
                    "id",
                    id.toString(),
                    "athletes",
                    places.stream().map(place -> Map.of("id", place.toString())).toList());
        }
    }

    @Test
    void aMove_changesOnlyTheTeam_soThePlaceAndTheStatisticsStay() {
        Sides teams = upcomingTeams("basketball", "{ format: FIVE_ON_FIVE }");
        Long place = placeOf(athlete, teams.first());
        assertThat(mutationTypename(organizer, "startGame(input: { id: %s })".formatted(teams.gameId())))
                .isEqualTo("StartGameResponse");
        saveOwnStats(athlete, StatsMutation.BASKETBALL, teams.gameId(), "assists: 2");
        Map<String, Object> placeBefore = placeWithoutItsTeam(place);
        List<Map<String, Object>> statsBefore = basketballStats();

        done(athlete, moveAthlete(place, teams.second()));

        assertThat(rosters.placesOn(teams.second())).containsExactly(place);
        assertThat(placeWithoutItsTeam(place)).isEqualTo(placeBefore);
        assertThat(statsBefore).hasSize(1);
        assertThat(basketballStats()).isEqualTo(statsBefore);
    }

    @Test
    void inALoggedGame_onlyAnOrganizerMoves_andNobodyCountsAsGoneOrAdded() {
        String gameId =
                logBasketball(organizer, named("A", me(), player(athlete), guest("Cy")), named("B", guest("Di")), true);
        Sides teams = sidesOf(gameId);
        List<Long> places = rosters.placesOn(teams.first());
        Long opponent = rosters.placesOn(teams.second()).getFirst();
        saveOwnStats(organizer, StatsMutation.BASKETBALL, gameId, "assists: 2");
        saveOwnStats(athlete, StatsMutation.BASKETBALL, gameId, "assists: 3");
        List<Map<String, Object>> before = whoLeftWasAddedOrTold();

        assertNothingChanges(
                athlete, moveAthlete(rosters.placeOn(teams.first(), athlete.id()), teams.second()), "RefusedError");
        places.forEach(place -> done(organizer, moveAthlete(place, teams.second())));

        assertThat(rosters.placesOn(teams.first())).isEmpty();
        assertThat(rosters.placesOn(teams.second())).containsAll(places).contains(opponent);
        assertThat(basketballStats()).hasSize(2);
        assertThat(whoLeftWasAddedOrTold()).isEqualTo(before);
    }

    @Test
    void aSinglesGame_hasNoOtherTeam() {
        Sides sides = plannedSingles(organizer, "tennis");
        Long place = rosters.placesOn(sides.first()).getFirst();

        assertNothingChanges(organizer, moveAthlete(place, sides.second()), "RefusedError");
        assertNothingChanges(organizer, moveAthlete(place, sides.first()), "RefusedError");
    }

    private Sides upcomingTeams(String sport, String metadata) {
        Sides teams = plannedTeams(organizer, sport, metadata, "PUBLIC");
        jdbcTemplate.update(
                "UPDATE game SET start_date = now() + interval '1 day' WHERE id = ?", Long.valueOf(teams.gameId()));
        return teams;
    }

    private Long placeOf(Account account, Long sideId) {
        assertThat(mutationTypename(organizer, rosters.addToTeam(sideId, account.id())))
                .isEqualTo(ATHLETE_ADDED);
        return rosters.placeOn(sideId, account.id());
    }

    private Long guestOn(Long sideId) {
        assertThat(mutationTypename(organizer, addGuestToTeam(rosters.gameOfTeam(sideId), sideId, "Dave")))
                .isEqualTo(ATHLETE_ADDED);
        return rosters.placesOn(sideId).getLast();
    }

    private static void done(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo(ATHLETE_MOVED);
    }

    private void assertNothingChanges(Account caller, String call, String answer) {
        List<Map<String, Object>> before = saved();
        assertThat(mutationTypename(caller, call)).as(call).isEqualTo(answer);
        assertThat(saved()).as(call).isEqualTo(before);
    }

    private List<Map<String, Object>> saved() {
        List<Map<String, Object>> saved = new ArrayList<>(rosters.savedSidesAthletesAndScores());
        saved.addAll(jdbcTemplate.queryForList("SELECT * FROM game_revision ORDER BY game_id"));
        return saved;
    }

    private Map<String, Object> placeWithoutItsTeam(Long place) {
        return jdbcTemplate.queryForMap(
                "SELECT id, game_id, person_id, request_id, created_by, created_date FROM game_athlete WHERE id = ?",
                place);
    }

    private List<Map<String, Object>> basketballStats() {
        return jdbcTemplate.queryForList("SELECT * FROM basketball_stats ORDER BY id");
    }

    private List<Map<String, Object>> whoLeftWasAddedOrTold() {
        awaitEventPublicationsDrained();
        return Stream.of(
                        "SELECT * FROM game_self_removal ORDER BY user_id",
                        "SELECT * FROM game_tag ORDER BY user_id",
                        "SELECT * FROM game_add_notice ORDER BY user_id",
                        "SELECT * FROM notification ORDER BY id")
                .flatMap(query -> jdbcTemplate.queryForList(query).stream())
                .toList();
    }
}
