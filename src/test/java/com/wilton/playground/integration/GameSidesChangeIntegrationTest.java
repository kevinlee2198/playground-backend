package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_REMOVED;
import static com.wilton.playground.integration.RosterMutations.addAthlete;
import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addSideWith;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.guestName;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.removeSide;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GameSidesChangeIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SIDE = "side { id name athletes { id person { name user { id } } } }";
    private static final String ON_ADDED_ATHLETE = "... on AddAthleteResponse { %s }".formatted(SIDE);
    private static final String ON_ADDED_SIDE = "... on AddSideResponse { %s }".formatted(SIDE);
    private static final String CANCEL = "cancelGame(input: { gameId: %s })";

    private Account organizer;
    private Account athlete;
    private Account other;
    private Account stranger;

    @BeforeEach
    void setUpAccounts() {
        organizer = account("change-organizer");
        athlete = account("change-athlete");
        other = account("change-other");
        stranger = account("change-stranger");
    }

    @Nested
    class APlannedTeamGame {

        private Sides teams;

        @BeforeEach
        void doublesWithTheAthleteOnTheHomeTeam() {
            teams = plannedTeams(organizer, "tennis", "{ format: DOUBLES }", "PUBLIC");
            jdbcTemplate.update(
                    "UPDATE game SET start_date = now() + interval '1 day' WHERE id = ?", Long.valueOf(teams.gameId()));
            done(athlete, sayIn(teams.gameId(), teams.first()), ANSWERED);
        }

        @Test
        void anAddedAthlete_comesBackWithTheirSide() {
            Map<String, Object> side = sideAdded(organizer, addGuestToTeam(teams.gameId(), teams.first(), " Dave "));

            List<Long> places = rosters.placesOn(teams.first());
            assertThat(side)
                    .containsEntry("id", teams.first().toString())
                    .containsEntry("name", "Home")
                    .containsEntry(
                            "athletes",
                            List.of(
                                    place(places.getFirst(), displayNameOf(athlete), athlete),
                                    place(places.getLast(), "Dave", null)));
        }

        @Test
        void theSameRequestTwice_addsOneGuest_andGivesTheSameSide() {
            String call = addAthlete(UUID.randomUUID(), teams.gameId(), teams.second(), guestName("Dave"));

            Map<String, Object> first = sideAdded(organizer, call);
            long revision = gameRevision(organizer.tester(), teams.gameId());

            assertThat(sideAdded(organizer, call)).isEqualTo(first);
            assertThat(gameRevision(organizer.tester(), teams.gameId())).isEqualTo(revision);
            assertThat(rosters.guestNames()).containsExactly("Dave");
        }

        @Test
        void twoGuestsOfOneName_areTwoRequests() {
            done(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave"), ATHLETE_ADDED);
            done(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave"), ATHLETE_ADDED);

            assertThat(rosters.guestNamesOnTeam(teams.second())).containsExactly("Dave", "Dave");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "   "})
        void aGuestWithoutAName_isInput(String name) {
            assertNothingChanges(organizer, addGuestToTeam(teams.gameId(), teams.first(), name), "InputError");
        }

        @Test
        void anAccount_aGuest_andSomeoneInABlock_goTogether() {
            done(organizer, addToTeam(teams.gameId(), teams.second(), other.id()), ATHLETE_ADDED);
            done(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave"), ATHLETE_ADDED);
            block(other, organizer);
            Object[] places = List.of(
                            rosters.placesOn(teams.first()).getFirst(),
                            rosters.placesOn(teams.second()).getFirst(),
                            rosters.placesOn(teams.second()).getLast())
                    .toArray();

            Map<String, Object> removed = mutation(
                    organizer, removeAthletes(teams.gameId(), places), "... on RemoveAthletesResponse { gameId }");

            assertThat(removed).containsEntry("__typename", ATHLETES_REMOVED).containsEntry("gameId", teams.gameId());
            assertThat(rosters.placesOn(teams.first())).isEmpty();
            assertThat(rosters.placesOn(teams.second())).isEmpty();
        }

        @Test
        void anAthlete_leaves_butNobodyElseGoesWithThem() {
            done(organizer, addGuestToTeam(teams.gameId(), teams.first(), "Dave"), ATHLETE_ADDED);
            Long own = rosters.placesOn(teams.first()).getFirst();
            Long guest = rosters.placesOn(teams.first()).getLast();

            assertNothingChanges(athlete, removeAthletes(teams.gameId(), own, guest), "RefusedError");
            assertNothingChanges(athlete, removeAthletes(teams.gameId(), guest), "RefusedError");
            assertNothingChanges(athlete, removeAthletes(teams.gameId()), "RefusedError");

            done(athlete, removeAthletes(teams.gameId(), own), ATHLETES_REMOVED);
            assertThat(rosters.placesOn(teams.first())).containsExactly(guest);
        }

        @Test
        void aPlaceThatIsGone_isDoneForAnOrganizer_andRefusedForEverybodyElse() {
            done(organizer, addGuestToTeam(teams.gameId(), teams.first(), "Dave"), ATHLETE_ADDED);
            Long guest = rosters.placesOn(teams.first()).getLast();
            String call = removeAthletes(teams.gameId(), guest);
            done(organizer, call, ATHLETES_REMOVED);

            assertNothingChanges(organizer, call, ATHLETES_REMOVED);
            assertNothingChanges(athlete, call, "RefusedError");
            assertNothingChanges(stranger, call, "RefusedError");
        }

        @Test
        void takingSomebodyOffTwice_changesNothingTheSecondTime() {
            String call = removeAthletes(
                    teams.gameId(), rosters.placesOn(teams.first()).getFirst());
            done(athlete, call, ATHLETES_REMOVED);

            assertNothingChanges(athlete, call, ATHLETES_REMOVED);
            assertNothingChanges(stranger, call, "RefusedError");

            done(organizer, call, ATHLETES_REMOVED);
            assertNothingChanges(organizer, call, ATHLETES_REMOVED);
        }

        @Test
        void onePlaceThatIsGone_doesNotKeepTheOthers() {
            Long there = rosters.placesOn(teams.first()).getFirst();

            done(
                    organizer,
                    removeAthletes(teams.gameId(), RosterTestFixtures.NO_PLACE, there, there),
                    ATHLETES_REMOVED);

            assertThat(rosters.placesOn(teams.first())).isEmpty();
        }

        @Test
        void aPlaceInAnotherGame_isAnsweredLikeOneThatIsGone_andStays() {
            Sides another = plannedTeams(organizer, "tennis", "{ format: DOUBLES }", "PUBLIC");
            done(organizer, addToTeam(another.gameId(), another.first(), athlete.id()), ATHLETE_ADDED);
            Long here = rosters.placesOn(teams.first()).getFirst();
            Long there = rosters.placesOn(another.first()).getFirst();

            assertNothingChanges(organizer, removeAthletes(teams.gameId(), there), ATHLETES_REMOVED);
            assertNothingChanges(athlete, removeAthletes(teams.gameId(), there), "RefusedError");
            assertNothingChanges(athlete, removeAthletes(teams.gameId(), here, there), "RefusedError");

            done(organizer, removeAthletes(teams.gameId(), here, there), ATHLETES_REMOVED);
            assertThat(rosters.placesOn(teams.first())).isEmpty();
            assertThat(rosters.placesOn(another.first())).containsExactly(there);
        }

        @Test
        void aSideOfAnotherGame_takesNobody() {
            Sides another = plannedTeams(organizer, "tennis", "{ format: DOUBLES }", "PUBLIC");

            assertNothingChanges(organizer, addGuestToTeam(teams.gameId(), another.first(), "Dave"), "RefusedError");
            assertNothingChanges(stranger, addToTeam(teams.gameId(), another.first(), stranger.id()), "RefusedError");
        }

        @Test
        void withoutATeam_onlyAnOrganizerAddsSomebody_andOnlyBeforeTheStart() {
            assertNothingChanges(stranger, addToSingles(teams.gameId(), stranger.id()), "RefusedError");
            assertThat(sideAdded(organizer, addGuestToSingles(teams.gameId(), "Dave")))
                    .isNull();

            jdbcTemplate.update(
                    "UPDATE game SET start_date = now() - interval '1 minute' WHERE id = ?",
                    Long.valueOf(teams.gameId()));
            assertNothingChanges(organizer, addGuestToSingles(teams.gameId(), "Cy"), "RefusedError");
            assertNothingChanges(stranger, addToSingles(teams.gameId(), stranger.id()), "RefusedError");
        }

        @Test
        void aTeamThatIsFullWithAGuest_isFull() {
            assertThat(offersAPlace(stranger, teams.first())).isTrue();

            done(organizer, addGuestToTeam(teams.gameId(), teams.first(), "Dave"), ATHLETE_ADDED);

            assertThat(offersAPlace(stranger, teams.first())).isFalse();
            assertThat(offersAPlace(stranger, teams.second())).isTrue();
            assertNothingChanges(stranger, addToTeam(teams.gameId(), teams.first(), stranger.id()), "RefusedError");
            assertNothingChanges(organizer, addToTeam(teams.gameId(), teams.first(), other.id()), "RefusedError");
            assertNothingChanges(organizer, addGuestToTeam(teams.gameId(), teams.first(), "Cy"), "RefusedError");
        }

        @Test
        void aGuest_isRefusedInACancelledGame_andCanStillBeTakenOff() {
            done(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave"), ATHLETE_ADDED);
            done(organizer, CANCEL.formatted(teams.gameId()), "CancelGameResponse");

            assertNothingChanges(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Cy"), "RefusedError");
            done(
                    organizer,
                    removeAthletes(
                            teams.gameId(), rosters.placesOn(teams.second()).getFirst()),
                    ATHLETES_REMOVED);
        }

        @Test
        void aGuestWhoGotAnAccount_leavesByThemselves() {
            done(organizer, addGuestToTeam(teams.gameId(), teams.second(), "Dave"), ATHLETE_ADDED);
            Long place = rosters.placesOn(teams.second()).getFirst();
            assertNothingChanges(other, removeAthletes(teams.gameId(), place), "RefusedError");

            rosters.giveAnAccount("Dave", other.id());

            done(other, removeAthletes(teams.gameId(), place), ATHLETES_REMOVED);
            assertThat(rosters.placesOn(teams.second())).isEmpty();
        }
    }

    @Nested
    class ANewTeam {

        private String gameId;

        @BeforeEach
        void doublesWithoutATeam() {
            Sides teams = plannedTeams(organizer, "tennis", "{ format: DOUBLES }", "PUBLIC");
            gameId = teams.gameId();
            done(organizer, removeSide(teams.first()), SIDE_REMOVED);
            done(organizer, removeSide(teams.second()), SIDE_REMOVED);
        }

        @Test
        void comesBackWithItsAthletes_andOncePerRequest() {
            String call = addSideWith(UUID.randomUUID(), gameId, "Home", athlete.id(), athlete.id());

            Map<String, Object> added = mutation(organizer, call, ON_ADDED_SIDE);

            Long sideId = rosters.teamNamed("Home", Long.valueOf(gameId));
            assertThat(map(added.get("side")))
                    .isEqualTo(Map.of(
                            "id",
                            sideId.toString(),
                            "name",
                            "Home",
                            "athletes",
                            List.of(place(rosters.placesOn(sideId).getFirst(), displayNameOf(athlete), athlete))));
            assertThat(mutation(organizer, call, ON_ADDED_SIDE)).isEqualTo(added);
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(sideId);
        }

        @Test
        void takesNoMoreThanATeam() {
            assertNothingChanges(
                    organizer, addSide(gameId, "Home", athlete.id(), other.id(), stranger.id()), "InputError");
            done(organizer, addSide(gameId, "Home", athlete.id(), other.id()), SIDE_ADDED);
        }
    }

    @Nested
    class APlannedSinglesGame {

        private String gameId;

        @BeforeEach
        void singlesWithoutAnybody() {
            gameId = createTennisSinglesGameAndGetId(organizer.tester());
        }

        @Test
        void aGuest_getsASideOfTheirOwn() {
            Map<String, Object> side = sideAdded(organizer, addGuestToSingles(gameId, "Dave"));

            Long sideId = rosters.singlesSideOfTheGuest(Long.valueOf(gameId));
            assertThat(side)
                    .containsEntry("id", sideId.toString())
                    .containsEntry(
                            "athletes", List.of(place(rosters.placesOn(sideId).getFirst(), "Dave", null)));
        }

        @Test
        void theSameRequestTwice_addsOneGuest() {
            String call = addAthlete(UUID.randomUUID(), gameId, null, guestName("Dave"));

            assertThat(sideAdded(organizer, call)).isEqualTo(sideAdded(organizer, call));

            assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(1);
            assertThat(rosters.guestNames()).containsExactly("Dave");
        }

        @Test
        void aGuest_takesOneOfTheTwoPlaces() {
            done(organizer, addGuestToSingles(gameId, "Dave"), ATHLETE_ADDED);
            done(athlete, addToSingles(gameId, athlete.id()), ATHLETE_ADDED);

            assertNothingChanges(organizer, addGuestToSingles(gameId, "Cy"), "RefusedError");
            assertNothingChanges(other, addToSingles(gameId, other.id()), "RefusedError");
        }

        @Test
        void aSideWithSomebodyOnIt_takesNobodyElse() {
            done(organizer, addGuestToSingles(gameId, "Dave"), ATHLETE_ADDED);
            Long side = rosters.singlesSideOfTheGuest(Long.valueOf(gameId));

            assertNothingChanges(organizer, addGuestToTeam(gameId, side, "Cy"), "RefusedError");
            assertNothingChanges(athlete, addToTeam(gameId, side, athlete.id()), "RefusedError");
        }

        @Test
        void aTeam_isRefused_whoeverIsOnIt() {
            done(athlete, addToSingles(gameId, athlete.id()), ATHLETE_ADDED);

            assertNothingChanges(organizer, addSide(gameId, "Aces", other.id()), "RefusedError");
            assertNothingChanges(organizer, addSide(gameId, "Aces", other.id(), stranger.id()), "RefusedError");
            assertNothingChanges(organizer, addSide(gameId, "Aces", athlete.id()), "RefusedError");
        }

        @Test
        void leaving_takesTheSideAlong() {
            done(athlete, addToSingles(gameId, athlete.id()), ATHLETE_ADDED);

            done(athlete, removeAthletes(gameId, ownPlace(athlete)), ATHLETES_REMOVED);

            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        }

        @Test
        void takingSomebodyOff_takesTheirSideAlong() {
            done(athlete, addToSingles(gameId, athlete.id()), ATHLETE_ADDED);
            done(organizer, addGuestToSingles(gameId, "Dave"), ATHLETE_ADDED);

            done(organizer, removeAthletes(gameId, ownPlace(athlete)), ATHLETES_REMOVED);

            assertThat(rosters.sidesOf(Long.valueOf(gameId)))
                    .containsExactly(rosters.singlesSideOfTheGuest(Long.valueOf(gameId)));
        }

        @Test
        void onlyAnOrganizer_removesASide_evenTheOneWithTheirOwnPlace() {
            done(athlete, addToSingles(gameId, athlete.id()), ATHLETE_ADDED);
            String call = removeSide(rosters.sidesOf(Long.valueOf(gameId)).getFirst());

            assertNothingChanges(athlete, call, "RefusedError");
            assertNothingChanges(stranger, call, "RefusedError");
            Map<String, Object> removed = mutation(organizer, call, "... on RemoveSideResponse { gameId }");

            assertThat(removed).containsEntry("__typename", SIDE_REMOVED).containsEntry("gameId", gameId);
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
            assertNothingChanges(organizer, call, "RefusedError");
        }

        private Long ownPlace(Account account) {
            return rosters.placeOn(rosters.sideOrNull(account.id(), Long.valueOf(gameId)), account.id());
        }
    }

    @Nested
    class ARecordedSinglesGame {

        private String gameId;
        private Sides sides;

        @BeforeEach
        void theAthleteBeatAGuest() {
            gameId = logTennisSingles(organizer, player(athlete), guest("Dave"), true);
            sides = sidesOf(gameId);
        }

        @Test
        void leaving_keepsTheSideAndItsScore_andAnOrganizerRemovesTheEmptySide() {
            done(athlete, removeAthletes(gameId, placeOn(sides.first())), ATHLETES_REMOVED);

            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(sides.first(), sides.second());
            assertThat(rosters.placesOn(sides.first())).isEmpty();
            assertThat(rosters.tennisSetsOfSinglesSide(sides.first())).hasSize(2);
            assertThat(selfRemovals()).containsExactly(athlete.id());

            assertNothingChanges(athlete, removeSide(sides.first()), "RefusedError");
            done(organizer, removeSide(sides.first()), SIDE_REMOVED);

            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(sides.second());
            assertThat(rosters.tennisSetsOfSinglesSide(sides.first())).isEmpty();
        }

        @Test
        void takingSomebodyOff_takesTheirSideAndItsScoreAlong() {
            done(organizer, removeAthletes(gameId, placeOn(sides.first()), placeOn(sides.second())), ATHLETES_REMOVED);

            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
            assertThat(selfRemovals()).isEmpty();
        }

        private Long placeOn(Long sideId) {
            return rosters.placesOn(sideId).getFirst();
        }

        private List<Long> selfRemovals() {
            return jdbcTemplate.queryForList(
                    "SELECT user_id FROM game_self_removal WHERE game_id = ?", Long.class, Long.valueOf(gameId));
        }
    }

    private Map<String, Object> sideAdded(Account caller, String call) {
        Map<String, Object> added = mutation(caller, call, ON_ADDED_ATHLETE);
        assertThat(added).containsEntry("__typename", ATHLETE_ADDED);
        return map(added.get("side"));
    }

    private static void done(Account caller, String call, String answer) {
        assertThat(mutationTypename(caller, call)).isEqualTo(answer);
    }

    private void assertNothingChanges(Account caller, String call, String answer) {
        List<Map<String, Object>> before = saved();
        assertThat(mutationTypename(caller, call)).as(call).isEqualTo(answer);
        assertThat(saved()).as(call).isEqualTo(before);
    }

    private List<Map<String, Object>> saved() {
        List<Map<String, Object>> saved = new ArrayList<>(rosters.savedSidesAthletesAndScores());
        saved.addAll(jdbcTemplate.queryForList("SELECT * FROM person ORDER BY id"));
        saved.addAll(jdbcTemplate.queryForList("SELECT * FROM game_revision ORDER BY game_id"));
        return saved;
    }

    private static boolean offersAPlace(Account viewer, Long sideId) {
        return viewer.tester()
                .document(
                        "query { games(input: {}, first: 1) { edges { node { sides { id can(action: ANSWER) } } } } }")
                .execute()
                .path("games.edges[0].node.sides[?(@.id == '%s')].can".formatted(sideId))
                .entityList(Boolean.class)
                .get()
                .getFirst();
    }

    private String displayNameOf(Account account) {
        return jdbcTemplate.queryForObject(
                "SELECT display_name FROM playground_user WHERE id = ?", String.class, account.id());
    }

    private static Map<String, Object> place(Long id, String name, Account account) {
        Map<String, Object> person = new HashMap<>();
        person.put("name", name);
        person.put("user", account == null ? null : Map.of("id", account.id().toString()));
        return Map.of("id", id.toString(), "person", person);
    }
}
