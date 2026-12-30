package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addAthlete;
import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.guestName;
import static com.wilton.playground.integration.RosterMutations.guestUsedBefore;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GuestsAndTheCaptainIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Duration IN_A_WEEK = Duration.ofDays(7);

    private Account owner;
    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpPeople() {
        owner = account("guests-owner");
        ann = account("guests-ann");
        ben = account("guests-ben");
        cat = account("guests-cat");
    }

    @Nested
    class Guests {

        @Test
        void whoIsIn_bringsASecondGuest_andNoThird() {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));

            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            assertThat(mayBring(ann, gameId)).isTrue();
            assertAdded(ann, addGuestToSingles(gameId, "Eve"));
            assertThat(mayBring(ann, gameId)).isFalse();
            assertRefused(ann, addGuestToSingles(gameId, "Finn"));

            assertThat(guestNamesIn(gameId)).containsExactly("Dave", "Eve");
        }

        @Test
        void theSameRequestAgain_afterTheSecondGuest_isStillASuccess() {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            String second = addAthlete(UUID.randomUUID(), gameId, null, guestName("Eve"));

            assertAdded(ann, second);
            assertAdded(ann, second);

            assertThat(guestNamesIn(gameId)).containsExactly("Dave", "Eve");
        }

        @Test
        void onlyWhoIsIn_mayBringSomebody_andNobodyOnceTheGameHasStarted() {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            answers(ben, sayCannot(gameId));

            assertThat(mayBring(cat, gameId)).isFalse();
            assertRefused(cat, addGuestToSingles(gameId, "Dave"));
            assertThat(mayBring(ben, gameId)).isFalse();
            assertRefused(ben, addGuestToSingles(gameId, "Dave"));
            assertThat(mayBring(ann, gameId)).isTrue();

            String homeTeam = teamIn(gameId, "Home");
            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(mayBring(ann, gameId)).isFalse();
            assertRefused(ann, addGuestToTeam(gameId, homeTeam, "Dave"));
            assertThat(guestNamesIn(gameId)).isEmpty();
        }

        @Test
        void aGuest_neverWaits() {
            String gameId = pickupGame(1);
            answers(ann, sayIn(gameId));

            assertThat(mayBring(ann, gameId)).isFalse();
            assertRefused(ann, addGuestToSingles(gameId, "Dave"));
            assertThat(waitingIn(gameId)).isZero();

            setPlaces(gameId, 2);
            assertThat(mayBring(ann, gameId)).isTrue();
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            answers(ben, sayIn(gameId));
            assertThat(guestNamesIn(gameId)).containsExactly("Dave");
            assertThat(waitingIn(gameId)).isEqualTo(1);
        }

        @Test
        void theHostSaysCannot_soTheGuestIsGone_andTheFirstInLineIsIn() {
            String gameId = pickupGame(2);
            answers(ann, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            answers(ben, sayIn(gameId));
            answers(cat, sayIn(gameId));

            answers(ann, sayCannot(gameId));

            assertThat(guestNamesIn(gameId)).isEmpty();
            assertThat(waitingIn(gameId)).isZero();
            assertThat(answerIn(gameId, ann)).isEqualTo("OUT");
            assertThat(answerIn(gameId, ben)).isEqualTo("IN");
            assertThat(answerIn(gameId, cat)).isEqualTo("IN");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void beforeTheStart_theHostLeavesOrIsTakenOff_soOnlyTheirGuestIsGone(boolean byTheOrganizer) {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            assertAdded(ben, addGuestToSingles(gameId, "Eve"));

            takesOff(byTheOrganizer ? owner : ann, gameId, rosters.placeOf(gameId, ann.id()));

            assertThat(guestNamesIn(gameId)).containsExactly("Eve");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void inSinglesBeforeTheStart_noSideStays_whenTheHostOrTheirSideGoes(boolean bySide) {
            String gameId = singlesOfAnnAndHerGuest();

            if (bySide) {
                removesSide(rosters.sideOrNull(ann.id(), Long.valueOf(gameId)));
            } else {
                takesOff(owner, gameId, rosters.placeOf(gameId, ann.id()));
            }

            assertThat(guestNamesIn(gameId)).isEmpty();
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        }

        @Test
        void aCancelledGame_neverStarted_soTheGuestGoesWithTheHost() {
            String gameId = comingGame(owner, "{ tennis: { format: DOUBLES } }", "PUBLIC", IN_A_WEEK, null);
            String homeTeam = teamIn(gameId, "Home");
            String awayTeam = teamIn(gameId, "Away");
            for (Account host : List.of(ann, ben)) {
                answers(host, sayIn(gameId, homeTeam));
            }
            assertAdded(ann, addGuestToTeam(gameId, awayTeam, "Dave"));
            assertAdded(ben, addGuestToTeam(gameId, awayTeam, "Eve"));
            assertAdded(owner, addGuestToSingles(gameId, "Finn"));
            cancel(gameId);

            takesOff(ann, gameId, rosters.placeOf(gameId, ann.id()));
            assertThat(guestNamesIn(gameId)).containsExactly("Eve", "Finn");

            removesSide(Long.valueOf(homeTeam));
            assertThat(guestNamesIn(gameId)).containsExactly("Finn");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void inCancelledSingles_noSideStays_whenTheHostOrTheirSideGoes(boolean bySide) {
            String gameId = singlesOfAnnAndHerGuest();
            cancel(gameId);

            if (bySide) {
                removesSide(rosters.sideOrNull(ann.id(), Long.valueOf(gameId)));
            } else {
                takesOff(ann, gameId, rosters.placeOf(gameId, ann.id()));
            }

            assertThat(guestNamesIn(gameId)).isEmpty();
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void onceTheGameIsPlayed_theHostLeavesOrIsTakenOff_andTheGuestStaysWithTheirNumbers(boolean byTheOrganizer) {
            String gameId = pickupGame(null);
            String homeTeam = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId, homeTeam));
            assertAdded(ann, addGuestToTeam(gameId, homeTeam, "Dave"));
            play(gameId);
            Long dave = placeOfGuest(gameId, "Dave");
            Long annsPlace = rosters.placeOf(gameId, ann.id());
            rosters.enterAssists(annsPlace, 1);
            rosters.enterAssists(dave, 4);

            takesOff(byTheOrganizer ? owner : ann, gameId, annsPlace);

            assertThat(rosters.placesOn(Long.valueOf(homeTeam))).containsExactly(dave);
            assertThat(rosters.statsIn("basketball_stats", gameId))
                    .extracting(row -> row.get("athlete_id"), row -> row.get("assists"))
                    .containsExactly(tuple(dave, 4));
            assertRefused(ann, removeAthletes(gameId, dave));
            takesOff(owner, gameId, dave);
            assertThat(guestNamesIn(gameId)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"LEAVES", "TAKEN_OFF", "SIDE_REMOVED"})
        void inSinglesOnceItIsPlayed_theGuestsSideAndItsScoreStay(String how) {
            String gameId = singlesOfAnnAndHerGuest();
            Long annsSide = rosters.sideOrNull(ann.id(), Long.valueOf(gameId));
            Long davesSide = rosters.singlesSideOfTheGuest(Long.valueOf(gameId));
            play(gameId);
            assertThat(mutationTypename(
                            owner,
                            saveGameScore(
                                    new Sides(gameId, annsSide, davesSide),
                                    "{ tennisSets: [{ games: 6 }] }",
                                    "{ tennisSets: [{ games: 3 }] }")))
                    .isEqualTo("SaveGameScoreResponse");

            if (how.equals("SIDE_REMOVED")) {
                removesSide(annsSide);
            } else {
                takesOff(how.equals("LEAVES") ? ann : owner, gameId, rosters.placeOf(gameId, ann.id()));
            }

            assertThat(guestNamesIn(gameId)).containsExactly("Dave");
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(davesSide);
            assertThat(rosters.tennisSetsOfSinglesSide(davesSide))
                    .extracting(set -> set.get("games"))
                    .containsExactly(3);
        }

        @Test
        void onceTheGameIsPlayed_aRemovedTeamTakesOnlyTheGuestsOnIt() {
            String gameId = pickupGame(null);
            String homeTeam = teamIn(gameId, "Home");
            String awayTeam = teamIn(gameId, "Away");
            answers(ann, sayIn(gameId, homeTeam));
            assertAdded(ann, addGuestToTeam(gameId, homeTeam, "Dave"));
            assertAdded(ann, addGuestToTeam(gameId, awayTeam, "Eve"));
            moveStart(gameId, Instant.now().minusSeconds(60));

            removesSide(Long.valueOf(homeTeam));

            assertThat(guestNamesIn(gameId)).containsExactly("Eve");
        }

        @Test
        void aDeletedGame_takesTheHostAndTheGuest() {
            String gameId = singlesOfAnnAndHerGuest();
            play(gameId);

            assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("DeleteGameResponse");

            assertThat(guestNamesIn(gameId)).isEmpty();
            assertThat(rosters.placeOf(gameId, ann.id())).isEqualTo(RosterTestFixtures.NO_PLACE);
        }

        private String singlesOfAnnAndHerGuest() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, 2);
            answers(ann, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(2);
            return gameId;
        }

        private void play(String gameId) {
            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("StartGameResponse");
            assertThat(mutationTypename(owner, "endGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("EndGameResponse");
        }

        private void cancel(String gameId) {
            assertThat(mutationTypename(owner, "cancelGame(input: { gameId: %s })".formatted(gameId)))
                    .isEqualTo("CancelGameResponse");
        }

        private void removesSide(Long sideId) {
            assertThat(mutationTypename(owner, RosterMutations.removeSide(sideId)))
                    .isEqualTo(RosterMutations.SIDE_REMOVED);
        }

        @Test
        void theHostNamesATeam_andTheGuestIsOnIt_butNotOnAFullOne() {
            String gameId = comingGame(owner, "{ tennis: { format: DOUBLES } }", "PUBLIC", IN_A_WEEK, null);
            String homeTeam = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId));

            assertAdded(ann, addGuestToTeam(gameId, homeTeam, "Dave"));
            assertThat(rosters.guestNamesOnTeam(Long.valueOf(homeTeam))).containsExactly("Dave");

            assertAdded(owner, addGuestToTeam(gameId, homeTeam, "Finn"));
            assertRefused(ann, addGuestToTeam(gameId, homeTeam, "Eve"));
            assertAdded(ann, addGuestToSingles(gameId, "Eve"));
        }

        @Test
        void guestsOfAnOrganizer_belongToTheGame_soTheyStay_andAnotherOrganizerTakesThemOff() {
            String gameId = pickupGame(null);
            assertThat(mutationTypename(
                            owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, ben.id())))
                    .isEqualTo("AddGameEditorResponse");
            answers(owner, sayIn(gameId));
            for (String name : List.of("Dave", "Eve", "Finn")) {
                assertAdded(owner, addGuestToSingles(gameId, name));
            }

            answers(owner, sayCannot(gameId));
            assertThat(guestNamesIn(gameId)).containsExactly("Dave", "Eve", "Finn");

            takesOff(ben, gameId, placeOfGuest(gameId, "Dave"));
            assertThat(guestNamesIn(gameId)).containsExactly("Eve", "Finn");
        }

        @Test
        void theHostTakesTheirGuestOff_andNobodyElsesGuest() {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            assertAdded(ann, addGuestToSingles(gameId, "Eve"));

            assertRefused(ben, removeAthletes(gameId, placeOfGuest(gameId, "Dave")));
            takesOff(ann, gameId, placeOfGuest(gameId, "Dave"));

            assertThat(guestNamesIn(gameId)).containsExactly("Eve");
            assertThat(answerIn(gameId, ann)).isEqualTo("IN");
            assertThat(mayBring(ann, gameId)).isTrue();
        }

        @Test
        void aGuestUsedBefore_isPickedAgain_andSomebodyElsesIsRefusedLikeOneThatIsMissing() {
            String before = pickupGame(null);
            answers(ann, sayIn(before));
            assertAdded(ann, addGuestToSingles(before, "Dave"));
            Long dave = rosters.guestNamed("Dave");
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));

            assertThat(refusalWithoutReference(ben, pick(dave, gameId)))
                    .isEqualTo(refusalWithoutReference(ben, pick(rosters.guestIdThatNeverExisted(), gameId)));
            assertAdded(ann, pick(dave, gameId));
            assertAdded(ann, pick(dave, gameId));

            assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).containsExactly(dave);
            assertThat(rosters.guestNames()).containsExactly("Dave");
        }

        @Test
        void onlyTheHost_isToldWhoseGuestItIs() {
            String gameId = pickupGame(null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            assertAdded(ann, addGuestToSingles(gameId, "Dave"));
            assertAdded(owner, addGuestToSingles(gameId, "Eve"));

            assertThat(broughtBy(ann, gameId)).containsExactly("Dave");
            assertThat(broughtBy(ben, gameId)).isEmpty();
            assertThat(broughtBy(owner, gameId)).isEmpty();
            assertThat(broughtBy(new Account(graphQlTester, null), gameId)).isEmpty();
        }

        private List<Object> broughtBy(Account viewer, String gameId) {
            Map<String, Object> game = field(
                    body(
                            viewer,
                            RosterQueries.ofGame(
                                    gameId, "answers { withoutSide { broughtByViewer person { name } } }")),
                    "game");
            return listOf(map(game.get("answers")).get("withoutSide")).stream()
                    .filter(athlete -> (boolean) athlete.get("broughtByViewer"))
                    .map(athlete -> map(athlete.get("person")).get("name"))
                    .toList();
        }

        private String pick(Long guestId, String gameId) {
            return addAthlete(UUID.randomUUID(), gameId, null, guestUsedBefore(guestId));
        }

        private String pickupGame(Integer places) {
            return comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, places);
        }
    }

    @Nested
    class TheCaptain {

        private LeagueTestFixtures leagues;
        private String leagueId;
        private String seasonId;
        private String homeTeam;
        private String awayTeam;
        private String gameId;
        private String home;
        private String away;

        @BeforeEach
        void annIsCaptainOfHome_withBen_andCatPlaysForAway() {
            leagues = new LeagueTestFixtures(owner.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("Captain Org"), "Captain League", "PUBLIC");
            seasonId = leagues.createSeason(leagueId);
            homeTeam = leagues.createTeam(seasonId, "Home");
            awayTeam = leagues.createTeam(seasonId, "Away");
            for (Account player : List.of(ann, ben, cat)) {
                leagues.addMember(leagueId, player.tester(), player.id());
            }
            leagues.rosterAndCaptain(homeTeam, leagues.memberId(leagueId, ann.id()), ann.id());
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ben.id()));
            leagues.addPlayerToTeam(awayTeam, leagues.memberId(leagueId, cat.id()));
            gameId = leagues.scheduleGame(seasonId, homeTeam, awayTeam, "PUBLIC");
            home = leagues.sideId(gameId, "Home");
            away = leagues.sideId(gameId, "Away");
        }

        @Test
        void putsInAndTakesOff_theOwnTeam_andNotTheOther() {
            assertThat(mayPutIn(ann, home)).isTrue();
            assertThat(mayPutIn(ann, away)).isFalse();

            assertAdded(ann, addToTeam(gameId, home, ben.id()));
            assertThat(answerIn(gameId, ben)).isEqualTo("IN");
            assertRefused(ann, addToTeam(gameId, away, cat.id()));
            assertRefused(ann, removeAthletes(gameId, placeOf(cat)));
            assertRefused(ann, removeAthletes(gameId, placeOf(ben), placeOf(cat)));
            assertThat(answerIn(gameId, cat)).isNull();
            assertThat(answerIn(gameId, ben)).isEqualTo("IN");

            takesOff(ann, gameId, placeOf(ben));
            assertThat(answerIn(gameId, ben)).isEqualTo("OUT");
        }

        @Test
        void turnsNobodysCannotIntoIn() {
            answers(ben, sayCannot(gameId));

            assertRefused(ann, addToTeam(gameId, home, ben.id()));
            assertRefused(owner, addToTeam(gameId, home, ben.id()));

            assertThat(answerIn(gameId, ben)).isEqualTo("OUT");
        }

        @Test
        void aCaptainWhoHasNotAnswered_putsInThemselvesLikeTheOthers() {
            assertAdded(ann, addToTeam(gameId, home, ann.id()));
            assertRefused(ben, addToTeam(gameId, home, ben.id()));

            assertThat(answerIn(gameId, ann)).isEqualTo("IN");
            assertThat(answerIn(gameId, ben)).isNull();
        }

        @Test
        void anAdmin_putsInWhoHasNotAnswered_onBothTeams() {
            assertThat(mayPutIn(owner, away)).isTrue();

            assertAdded(owner, addToTeam(gameId, home, ben.id()));
            assertAdded(owner, addToTeam(gameId, away, cat.id()));

            assertThat(answerIn(gameId, ben)).isEqualTo("IN");
            assertThat(answerIn(gameId, cat)).isEqualTo("IN");
        }

        @Test
        void aPlayerWhoIsNotTheCaptain_changesNobody() {
            assertThat(mayPutIn(ben, home)).isFalse();

            assertRefused(ben, addToTeam(gameId, home, ann.id()));
            assertRefused(ben, removeAthletes(gameId, placeOf(ann)));

            assertThat(answerIn(gameId, ann)).isNull();
        }

        @Test
        void addsNobodyWhoIsNotOnTheTeam_andNoGuest() {
            Account stranger = account("guests-stranger");
            answers(ann, sayIn(gameId));

            assertRefused(ann, addToTeam(gameId, home, stranger.id()));
            assertRefused(ann, addGuestToTeam(gameId, home, "Dave"));
            assertThat(mayBring(ann, gameId)).isFalse();
        }

        @Test
        void aCaptainWhoIsOffTheRoster_opensThePrivateGameWhosePlayersTheyLookAfter() {
            leagues.removePlayerFromTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            gameId = leagues.scheduleGame(seasonId, homeTeam, awayTeam, "PRIVATE");
            home = leagues.sideId(gameId, "Home");

            assertThat(placeOf(ann)).isEqualTo(RosterTestFixtures.NO_PLACE);
            assertThat(mayPutIn(ann, home)).isTrue();
            assertAdded(ann, addToTeam(gameId, home, ben.id()));
        }

        @Test
        void changesNobody_onceTheGameHasStarted() {
            moveStart(gameId, Instant.now().minusSeconds(60));

            assertThat(mayPutIn(ann, home)).isFalse();
            assertRefused(ann, removeAthletes(gameId, placeOf(ben)));
            assertThat(placeOf(ben)).isNotEqualTo(RosterTestFixtures.NO_PLACE);
        }

        @Test
        void whoIsNotTheCaptainAnyMore_changesNobody() {
            leagues.removePlayerFromTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            jdbcTemplate.update("UPDATE league_team SET captain_user_id = NULL WHERE id = ?", Long.valueOf(homeTeam));

            assertThat(mayPutIn(ann, home)).isFalse();
            assertRefused(ann, removeAthletes(gameId, placeOf(ben)));
            assertThat(answersOfSides(ann).get("Home")).isEqualTo(new SideAnswers(0, null, null, null));
        }

        @Test
        void thePeopleOfATeam_readTheAnswersOfTheirOwnTeam_andNotOfTheOther() {
            answers(ben, sayCannot(gameId));
            answers(cat, sayIn(gameId));
            SideAnswers homeSeen = new SideAnswers(0, 1, 1, List.of(ben.id().toString()));
            SideAnswers awaySeen = new SideAnswers(1, 0, 0, List.of());
            SideAnswers homeHidden = new SideAnswers(0, null, null, null);
            SideAnswers awayHidden = new SideAnswers(1, null, null, null);

            for (Account ofHome : List.of(ann, ben)) {
                assertThat(answersOfSides(ofHome)).isEqualTo(Map.of("Home", homeSeen, "Away", awayHidden));
            }
            assertThat(answersOfSides(cat)).isEqualTo(Map.of("Home", homeHidden, "Away", awaySeen));
            assertThat(answersOfSides(owner)).isEqualTo(Map.of("Home", homeSeen, "Away", awaySeen));
            assertThat(answersOfSides(account("guests-stranger")))
                    .isEqualTo(Map.of("Home", homeHidden, "Away", awayHidden));
            assertThat(answersOfSides(new Account(graphQlTester, null)))
                    .isEqualTo(Map.of("Home", homeHidden, "Away", awayHidden));
        }

        @Test
        void whatOneAthleteAnswered_isReadByTheirOwnTeam_andNotByTheOther() {
            answers(ben, sayIn(gameId));

            assertThat(answersOnSide(ann, "Home")).containsExactly(null, "IN");
            assertThat(answersOnSide(owner, "Home")).containsExactly(null, "IN");
            assertThat(answersOnSide(cat, "Home")).containsExactly(null, null);
        }

        @Test
        void theAnswersOfTheWholeGame_stayWithThoseWhoRunIt() {
            answers(ben, sayCannot(gameId));

            Map<String, Object> forTheCaptain = map(field(
                            body(
                                    ann,
                                    RosterQueries.ofGame(
                                            gameId, "answers { count { notAnswered cannot } cannot { id } }")),
                            "game")
                    .get("answers"));

            assertThat(forTheCaptain).containsEntry("cannot", null);
            assertThat(map(forTheCaptain.get("count")))
                    .containsEntry("notAnswered", null)
                    .containsEntry("cannot", null);
        }

        @Test
        void theAnswersOfTheOwnTeam_costTheSame_howeverManyGamesTheListHas() {
            for (int number = 0; number < 4; number++) {
                leagues.scheduleGame(seasonId, homeTeam, awayTeam, "PUBLIC");
            }

            Statements one = listOfSides(1);
            Statements many = listOfSides(5);

            assertThat(many.count()).as("%s\n%s", one, many).isEqualTo(one.count());
        }

        private Statements listOfSides(int games) {
            return StatementCounter.preparedStatements(() -> ann.tester()
                    .document("""
                            query {
                              games(input: { myGames: true }, first: %d) {
                                edges { node { sides {
                                  answers { in notAnswered cannot }
                                  cannot { id broughtByViewer }
                                  athletes { answer broughtByViewer }
                                } } }
                              }
                            }
                            """.formatted(games))
                    .execute()
                    .path("games.edges[*].node.sides[0].answers.notAnswered")
                    .entityList(Integer.class)
                    .hasSize(games));
        }

        private boolean mayPutIn(Account viewer, String sideId) {
            Map<String, Object> game = field(
                    body(viewer, RosterQueries.ofGame(gameId, "sides { id can(action: ADD_PARTICIPANTS) }")), "game");
            return listOf(game.get("sides")).stream()
                    .filter(side -> sideId.equals(side.get("id")))
                    .anyMatch(side -> (boolean) side.get("can"));
        }

        private Map<String, SideAnswers> answersOfSides(Account viewer) {
            List<Map<String, Object>> sides = listOf(field(
                            body(
                                    viewer,
                                    RosterQueries.ofGame(
                                            gameId,
                                            "sides { name answers { in notAnswered cannot } cannot { person { user { id } } } }")),
                            "game")
                    .get("sides"));
            return Map.of(
                    (String) sides.getFirst().get("name"), SideAnswers.of(sides.getFirst()),
                    (String) sides.getLast().get("name"), SideAnswers.of(sides.getLast()));
        }

        private List<Object> answersOnSide(Account viewer, String name) {
            Map<String, Object> game =
                    field(body(viewer, RosterQueries.ofGame(gameId, "sides { name athletes { answer } }")), "game");
            return listOf(game.get("sides")).stream()
                    .filter(side -> name.equals(side.get("name")))
                    .flatMap(side -> listOf(side.get("athletes")).stream())
                    .map(athlete -> athlete.get("answer"))
                    .toList();
        }

        private Long placeOf(Account person) {
            return rosters.placeOf(gameId, person.id());
        }
    }

    private record SideAnswers(Object in, Object notAnswered, Object cannot, List<Object> whoCannot) {

        static SideAnswers of(Map<String, Object> side) {
            Map<String, Object> count = map(side.get("answers"));
            Object cannot = side.get("cannot");
            return new SideAnswers(
                    count.get("in"),
                    count.get("notAnswered"),
                    count.get("cannot"),
                    cannot == null
                            ? null
                            : listOf(cannot).stream()
                                    .map(athlete -> map(map(athlete.get("person"))
                                                    .get("user"))
                                            .get("id"))
                                    .toList());
        }
    }

    private static void answers(Account person, String call) {
        assertThat(mutationTypename(person, call)).isEqualTo(ANSWERED);
    }

    private static void assertAdded(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo(ATHLETE_ADDED);
    }

    private static void takesOff(Account caller, String gameId, Long athleteId) {
        assertThat(mutationTypename(caller, removeAthletes(gameId, athleteId))).isEqualTo(ATHLETES_REMOVED);
    }

    private static boolean mayBring(Account viewer, String gameId) {
        return (boolean) field(body(viewer, RosterQueries.ofGame(gameId, "can(action: BRING_GUEST)")), "game")
                .get("can");
    }

    private void setPlaces(String gameId, Integer places) {
        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, places: %s })".formatted(gameId, places)))
                .isEqualTo("UpdateGameResponse");
    }

    private String teamIn(String gameId, String name) {
        assertThat(mutationTypename(owner, addSide(gameId, name))).isEqualTo(SIDE_ADDED);
        return rosters.teamNamed(name, Long.valueOf(gameId)).toString();
    }

    private void moveStart(String gameId, Instant start) {
        jdbcTemplate.update("UPDATE game SET start_date = ? WHERE id = ?", Timestamp.from(start), Long.valueOf(gameId));
    }

    private List<String> guestNamesIn(String gameId) {
        return jdbcTemplate.queryForList("""
                SELECT p.name FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.user_id IS NULL ORDER BY gp.id
                """, String.class, Long.valueOf(gameId));
    }

    private Long placeOfGuest(String gameId, String name) {
        return jdbcTemplate.queryForObject("""
                SELECT gp.id FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.name = ?
                """, Long.class, Long.valueOf(gameId), name);
    }

    private String answerIn(String gameId, Account person) {
        return jdbcTemplate.queryForObject("""
                SELECT gp.answer FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.user_id = ?
                """, String.class, Long.valueOf(gameId), person.id());
    }

    private int waitingIn(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_athlete WHERE game_id = ? AND answer = 'WAITING'",
                Integer.class,
                Long.valueOf(gameId));
    }
}
