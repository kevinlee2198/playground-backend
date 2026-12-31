package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_MOVED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.moveAthlete;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AnsweringInsteadOfJoiningIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Duration IN_A_WEEK = Duration.ofDays(7);

    private Account maker;
    private Account ann;
    private Account ben;

    @BeforeEach
    void setUpPeople() {
        maker = account("maker");
        ann = account("maker-ann");
        ben = account("maker-ben");
    }

    @Nested
    class TheMakerOfAGame {

        @Test
        void isIn_withoutATeam() {
            String gameId = gameInAWeek(BASKETBALL, null);

            assertThat(answerIn(gameId, maker)).isEqualTo("IN");
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
            assertThat(can(maker, gameId, "ANSWER")).isFalse();
        }

        @Test
        void takesOneOfThePlaces() {
            String gameId = gameInAWeek(BASKETBALL, 1);

            answers(ann, sayIn(gameId));
            assertThat(answerIn(gameId, ann)).isEqualTo("WAITING");

            answers(maker, sayCannot(gameId));
            assertThat(answerIn(gameId, maker)).isEqualTo("OUT");
            assertThat(answerIn(gameId, ann)).isEqualTo("IN");
        }

        @Test
        void inSinglesForTwo_hasASide_andTheNextPersonGetsTheOther() {
            String gameId = gameInAWeek(TENNIS_SINGLES, 2);
            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(maker.id());

            answers(ann, sayIn(gameId));

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(maker.id(), ann.id());
        }

        @Test
        void sendingTheSameGameTwice_isInItOnce() {
            String call = createGame(BASKETBALL, "PUBLIC", IN_A_WEEK, null);

            String first = createdGame(maker, call);
            String second = createdGame(maker, call);

            assertThat(second).isEqualTo(first);
            assertThat(peopleIn(first)).containsExactly(maker.id());
        }

        @Test
        void hasNoPlaceInAGameThatHasStarted_andJoinsIt() {
            String gameId = createdGame(maker, createGame(BASKETBALL, "PUBLIC", Duration.ofHours(-1), null));
            assertThat(peopleIn(gameId)).isEmpty();

            assertThat(mutationTypename(maker, addToTeam(gameId, teamIn(gameId, "Home"), maker.id())))
                    .isEqualTo(ATHLETE_ADDED);

            assertThat(peopleIn(gameId)).containsExactly(maker.id());
        }

        @Test
        void isAskedLikeEverybodyElse_inAGameOfAGroupOrALeague() {
            GroupTestFixtures groups = new GroupTestFixtures(maker.tester());
            String ofAGroup =
                    groups.firstGameOwnedBy(maker.id(), groups.createGameSeries(groups.createGroup("Asked Group")));

            assertThat(peopleIn(ofAGroup)).isEmpty();
            assertThat(peopleIn(leagueGameOfAnn().gameId())).containsExactly(ann.id());
        }
    }

    @Nested
    class BeforeTheStart {

        @Test
        void aStranger_answers_andDoesNotAddThemselves() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");

            assertThat(canOnTeam(ann, gameId, home, "JOIN")).isFalse();
            assertThat(canOnTeam(ann, gameId, home, "ANSWER")).isTrue();
            assertRefused(ann, addToTeam(gameId, home, ann.id()));
            assertThat(peopleIn(gameId)).containsExactly(maker.id());

            answers(ann, sayIn(gameId, home));
            assertThat(rosterOf(home)).containsExactly(ann.id());
        }

        @Test
        void inSingles_aStrangerAnswers_andDoesNotAddThemselves() {
            String gameId = gameInAWeek(TENNIS_SINGLES, 2);

            assertThat(can(ann, gameId, "JOIN")).isFalse();
            assertThat(can(ann, gameId, "ANSWER")).isTrue();
            assertRefused(ann, addToSingles(gameId, ann.id()));

            answers(ann, sayIn(gameId));
            assertThat(rosters.sideOrNull(ann.id(), Long.valueOf(gameId))).isNotNull();
        }

        @Test
        void anOrganizerWhoSaidCannot_answers_andDoesNotAddThemselves() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");
            answers(maker, sayCannot(gameId));

            assertRefused(maker, addToTeam(gameId, home, maker.id()));
            assertRefused(maker, addSide(gameId, "Away", maker.id()));
            assertThat(answerIn(gameId, maker)).isEqualTo("OUT");

            answers(maker, sayIn(gameId, home));
            assertThat(rosterOf(home)).containsExactly(maker.id());
        }

        @Test
        void anEditorWhoHasNotAnswered_doesNotAddThemselves() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");
            assertThat(mutationTypename(
                            maker, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, ann.id())))
                    .isEqualTo("AddGameEditorResponse");

            assertRefused(ann, addToTeam(gameId, home, ann.id()));

            answers(ann, sayIn(gameId, home));
            assertThat(rosterOf(home)).containsExactly(ann.id());
        }

        @Test
        void anOrganizer_putsInOthersAndGuests_andPicksATeamForThemselves() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");

            assertThat(mutationTypename(maker, addToTeam(gameId, home, ann.id())))
                    .isEqualTo(ATHLETE_ADDED);
            assertThat(mutationTypename(maker, addGuestToTeam(gameId, home, "Dave")))
                    .isEqualTo(ATHLETE_ADDED);
            assertThat(mutationTypename(maker, addSide(gameId, "Away", maker.id(), ben.id())))
                    .isEqualTo(SIDE_ADDED);

            assertThat(rosterOf(home)).contains(ann.id());
            assertThat(rosterOf(rosters.teamNamed("Away", Long.valueOf(gameId)).toString()))
                    .containsExactly(maker.id(), ben.id());
        }

        @Test
        void whoIsIn_changesTeamsByAnswering() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");
            String away = teamIn(gameId, "Away");
            answers(ann, sayIn(gameId, home));

            assertRefused(ann, moveAthlete(rosters.placeOf(gameId, ann.id()), away));
            answers(ann, sayIn(gameId, away));

            assertThat(rosterOf(home)).isEmpty();
            assertThat(rosterOf(away)).containsExactly(ann.id());
        }

        @Test
        void whoIsIn_isNotToldToLeave_andStillTakesThemselvesOff() {
            String gameId = gameInAWeek(BASKETBALL, null);
            answers(ann, sayIn(gameId));

            assertThat(can(ann, gameId, "LEAVE")).isFalse();
            takesThemselvesOff(ann, gameId);

            assertThat(answerIn(gameId, ann)).isEqualTo("OUT");
        }

        @Test
        void inALeague_aPlayerIsNotToldToLeave_andAnAdminStillAddsThemselves() {
            Sides game = leagueGameOfAnn();

            assertThat(can(ann, game.gameId(), "LEAVE")).isFalse();
            takesThemselvesOff(ann, game.gameId());
            assertThat(answerIn(game.gameId(), ann)).isEqualTo("OUT");

            assertThat(mutationTypename(maker, addToTeam(game.gameId(), game.first(), maker.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }
    }

    @Nested
    class FromTheStartOn {

        @Test
        void aStrangerJoinsATeam_changesIt_andLeaves() {
            String gameId = gameInAWeek(BASKETBALL, null);
            String home = teamIn(gameId, "Home");
            String away = teamIn(gameId, "Away");
            rosters.letTheStartPass(gameId);

            assertThat(canOnTeam(ann, gameId, home, "JOIN")).isTrue();
            assertThat(canOnTeam(ann, gameId, home, "ANSWER")).isFalse();
            assertThat(mutationTypename(ann, addToTeam(gameId, home, ann.id()))).isEqualTo(ATHLETE_ADDED);
            assertThat(mutationTypename(ann, moveAthlete(rosters.placeOf(gameId, ann.id()), away)))
                    .isEqualTo(ATHLETE_MOVED);

            assertThat(can(ann, gameId, "LEAVE")).isTrue();
            takesThemselvesOff(ann, gameId);
        }

        @Test
        void aStrangerJoinsSingles() {
            String gameId = gameInAWeek(TENNIS_SINGLES, 2);
            rosters.letTheStartPass(gameId);

            assertThat(can(ann, gameId, "JOIN")).isTrue();
            assertThat(mutationTypename(ann, addToSingles(gameId, ann.id()))).isEqualTo(ATHLETE_ADDED);
        }
    }

    @Test
    void aCancelledGame_isLeft_becauseNobodyAnswersItAnyMore() {
        String gameId = gameInAWeek(BASKETBALL, null);
        answers(ann, sayIn(gameId));
        assertThat(mutationTypename(maker, "cancelGame(input: { gameId: %s })".formatted(gameId)))
                .isEqualTo("CancelGameResponse");

        assertThat(can(ann, gameId, "JOIN")).isFalse();
        assertThat(can(ann, gameId, "LEAVE")).isTrue();
        takesThemselvesOff(ann, gameId);
    }

    private Sides leagueGameOfAnn() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(maker.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Asked Org"), "Asked League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeam = leagues.createTeam(seasonId, "Home");
        leagues.addMember(leagueId, ann.tester(), ann.id());
        leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
        return sidesOf(leagues.scheduleGame(seasonId, homeTeam, leagues.createTeam(seasonId, "Away"), "PUBLIC"));
    }

    private String gameInAWeek(String sport, Integer places) {
        return createdGame(maker, createGame(sport, "PUBLIC", IN_A_WEEK, places));
    }

    private String teamIn(String gameId, String name) {
        return RosterMutations.sideFrom(maker.tester(), addSide(gameId, name));
    }

    private void takesThemselvesOff(Account person, String gameId) {
        assertThat(mutationTypename(person, removeAthletes(gameId, rosters.placeOf(gameId, person.id()))))
                .isEqualTo(ATHLETES_REMOVED);
    }

    private List<Long> peopleIn(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT p.user_id FROM game_athlete a JOIN person p ON p.id = a.person_id WHERE a.game_id = ? ORDER BY a.id",
                Long.class,
                Long.valueOf(gameId));
    }

    private static void answers(Account person, String call) {
        assertThat(mutationTypename(person, call)).isEqualTo(ANSWERED);
    }

    private static Object answerIn(String gameId, Account person) {
        Map<String, Object> place =
                map(field(body(person, RosterQueries.ofGame(gameId, "viewerAthlete { answer }")), "game")
                        .get("viewerAthlete"));
        return place == null ? null : place.get("answer");
    }

    private static boolean can(Account viewer, String gameId, String action) {
        return (boolean) field(body(viewer, RosterQueries.ofGame(gameId, "can(action: %s)".formatted(action))), "game")
                .get("can");
    }

    private static boolean canOnTeam(Account viewer, String gameId, String teamId, String action) {
        Map<String, Object> game = field(
                body(viewer, RosterQueries.ofGame(gameId, "sides { id can(action: %s) }".formatted(action))), "game");
        return listOf(game.get("sides")).stream()
                .filter(side -> teamId.equals(side.get("id")))
                .anyMatch(side -> (boolean) side.get("can"));
    }
}
