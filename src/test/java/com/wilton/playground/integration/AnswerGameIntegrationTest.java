package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_MOVED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_REMOVED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.moveAthlete;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.removeSide;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AnswerGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String THREES = "{ basketball: { format: THREE_ON_THREE } }";
    private static final Duration IN_A_WEEK = Duration.ofDays(7);
    private static final String ANSWERS = """
            answers {
              count { in notAnswered cannot }
              waitingCount
              withoutSide { person { name user { id } } }
              waiting { person { name user { id } } }
              cannot { person { name user { id } } }
              notAnswered(first: 10) { edges { node { person { name user { id } } } } }
            }
            """;
    private static final String PLACES = """
            viewerAthlete { answer waitingPosition }
            sides { athletes { answer waitingPosition } }
            answers {
              withoutSide { answer waitingPosition }
              waiting { answer waitingPosition }
              cannot { answer waitingPosition }
            }
            """;
    private static final int STATEMENTS_OF_A_LIST_WITH_ANSWERS = 10;

    private Account owner;
    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpPeople() {
        owner = account("answer-owner");
        ann = account("answer-ann");
        ben = account("answer-ben");
        cat = account("answer-cat");
    }

    @Nested
    class PlacesAndTheWaitingList {

        @Test
        void aPlaceThatComesFree25HoursBefore_goesToTheFirstInLine() {
            String gameId = fullGameWithTwoWaiting(Duration.ofHours(25));

            answers(ann, sayCannot(gameId));

            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");
            assertThat(answerOf(ben, gameId)).isEqualTo("IN");
            assertThat(viewerAthlete(cat, gameId)).containsEntry("answer", "WAITING");
            assertThat(viewerAthlete(cat, gameId)).containsEntry("waitingPosition", 1);
        }

        @Test
        void aPlaceFreedByTheOrganizer_goesToTheFirstInLine() {
            String gameId = fullGameWithTwoWaiting(Duration.ofHours(25));

            takesOff(gameId, ann);

            assertThat(viewerAthlete(ann, gameId)).isNull();
            assertThat(answerOf(ben, gameId)).isEqualTo("IN");
            assertThat(answerOf(cat, gameId)).isEqualTo("WAITING");
        }

        @Test
        void aPlaceThatComesFree23HoursBefore_goesToWhoeverSaysInFirst() {
            String gameId = fullGameWithTwoWaiting(Duration.ofHours(23));

            answers(ann, sayCannot(gameId));

            assertThat(answerOf(ben, gameId)).isEqualTo("WAITING");
            answers(cat, sayIn(gameId));
            assertThat(answerOf(cat, gameId)).isEqualTo("IN");
            assertThat(answerOf(ben, gameId)).isEqualTo("WAITING");
        }

        @Test
        void whoWaits_keepsTheirPlaceInLine_whenTheySayInAgain() {
            String gameId = fullGameWithTwoWaiting(IN_A_WEEK);
            assertThat(viewerAthlete(ben, gameId)).containsEntry("waitingPosition", 1);

            answers(ben, sayIn(gameId));

            assertThat(viewerAthlete(ben, gameId)).containsEntry("waitingPosition", 1);
            assertThat(viewerAthlete(cat, gameId)).containsEntry("waitingPosition", 2);
        }

        @Test
        void joiningATeam_passesNobodyInLine() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            String team = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));

            assertThat(can(cat, gameId, team, "JOIN")).isFalse();
            assertThat(can(cat, gameId, team, "ANSWER")).isFalse();
            assertRefused(cat, addToTeam(gameId, team, cat.id()));
            answers(cat, sayIn(gameId, team));
            assertThat(viewerAthlete(cat, gameId))
                    .containsEntry("answer", "WAITING")
                    .containsEntry("waitingPosition", 2);
            assertThat(rosterOf(team)).isEmpty();
        }

        @Test
        void placesRaisedByTwo_letsTheFirstTwoIn_andLowered_nobodyIsOut() {
            Account dan = account("answer-dan");
            String gameId = fullGameWithTwoWaiting(IN_A_WEEK);
            answers(dan, sayIn(gameId));

            setPlaces(gameId, 3);

            assertThat(List.of(answerOf(ben, gameId), answerOf(cat, gameId), answerOf(dan, gameId)))
                    .containsExactly("IN", "IN", "WAITING");

            setPlaces(gameId, 1);

            assertThat(List.of(answerOf(ann, gameId), answerOf(ben, gameId), answerOf(cat, gameId)))
                    .containsOnly("IN");
            assertThat(answerOf(dan, gameId)).isEqualTo("WAITING");
            setPlaces(gameId, null);
            assertThat(answerOf(dan, gameId)).isEqualTo("IN");
        }

        @Test
        void theOrganizer_addsNobodyBeyondThePlaces() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            String team = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId));

            assertRefused(owner, addToTeam(gameId, team, ben.id()));
            assertRefused(owner, addGuestToTeam(gameId, team, "Dave"));
            assertRefused(owner, addSide(gameId, "Away", ben.id()));

            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(mutationTypename(owner, addToTeam(gameId, team, ben.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }

        private String fullGameWithTwoWaiting(Duration untilTheStart) {
            String gameId = comingGame(owner, THREES, "PUBLIC", untilTheStart, 1);
            for (Account person : List.of(ann, ben, cat)) {
                answers(person, sayIn(gameId));
            }
            return gameId;
        }
    }

    @Nested
    class Sides {

        @Test
        void singlesForTwo_givesEverybodyASideOfTheirOwn_andForEightNobody() {
            String forTwo = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, 2);
            String forEight = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, 8);
            for (Account person : List.of(ann, ben)) {
                answers(person, sayIn(forTwo));
                answers(person, sayIn(forEight));
            }

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(forTwo)))
                    .containsExactly(ann.id(), ben.id());
            assertThat(rosters.sidesOf(Long.valueOf(forEight))).isEmpty();
            assertThat(countOf(owner, forEight)).containsEntry("in", 2);

            setPlaces(forTwo, 8);
            assertThat(rosters.sidesOf(Long.valueOf(forTwo))).isEmpty();
            assertThat(countOf(owner, forTwo)).containsEntry("in", 2);
        }

        @Test
        void singlesWithoutALimit_fourSayIn_allAreInWithoutASide() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, null);
            for (Account person : List.of(owner, ann, ben, cat)) {
                answers(person, sayIn(gameId));
            }

            assertThat(countOf(owner, gameId)).containsEntry("in", 4);
            assertThat(listOf(answersOf(owner, gameId).get("withoutSide"))).hasSize(4);
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        }

        @Test
        void inSinglesForTwo_theNextInLineGetsTheFreeSide() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, 2);
            for (Account person : List.of(ann, ben, cat)) {
                answers(person, sayIn(gameId));
            }

            answers(ann, sayCannot(gameId));

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(ben.id(), cat.id());
        }

        @Test
        void inSinglesForTwo_whoIsTakenOff_leavesNoEmptySide() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, 2);
            for (Account person : List.of(ann, ben, cat)) {
                answers(person, sayIn(gameId));
            }

            takesOff(gameId, ann);

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(ben.id(), cat.id());
            Long sideOfBen = rosters.sideOrNull(ben.id(), Long.valueOf(gameId));
            assertThat(mutationTypename(owner, removeSide(sideOfBen))).isEqualTo(SIDE_REMOVED);
            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(cat.id());
            assertThat(viewerAthlete(ann, gameId)).isNull();
            assertThat(viewerAthlete(ben, gameId)).isNull();
        }

        @Test
        void inSinglesWithoutALimit_onceItHasStarted_theOrganizerGivesTwoOfThemASide() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, null);
            for (Account person : List.of(ann, ben, cat)) {
                answers(person, sayIn(gameId));
            }
            assertThat(mutationTypename(owner, addToSingles(gameId, ann.id()))).isEqualTo(ATHLETE_ADDED);
            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(mutationTypename(ann, addToSingles(gameId, ann.id()))).isEqualTo(ATHLETE_ADDED);
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();

            for (Account person : List.of(ann, ben, cat, ann)) {
                assertThat(mutationTypename(owner, addToSingles(gameId, person.id())))
                        .isEqualTo(ATHLETE_ADDED);
            }

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactly(ann.id(), ben.id());
            assertThat(countOf(owner, gameId)).containsEntry("in", 3);
        }

        @Test
        void aTeamThatIsRemoved_leavesItsPlayersInAndOnNoTeam() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home", ann.id());
            answers(ben, sayIn(gameId, home));

            assertThat(mutationTypename(owner, removeSide(home))).isEqualTo(SIDE_REMOVED);

            assertThat(userIdsIn(answersOf(owner, gameId).get("withoutSide")))
                    .containsExactly(ann.id().toString(), ben.id().toString());
            assertThat(countOf(owner, gameId)).containsEntry("in", 2);
        }

        @Test
        void whoIsIn_changesTeams_butNotToAFullOne() {
            String gameId = comingGame(owner, "{ tennis: { format: DOUBLES } }", "PUBLIC", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home");
            String full = teamIn(gameId, "Full", ben.id(), cat.id());
            answers(ann, sayIn(gameId));

            assertRefused(ann, sayIn(gameId, full));
            answers(ann, sayIn(gameId, home));

            assertThat(rosterOf(home)).containsExactly(ann.id());
            assertThat(can(ann, gameId, home, "ANSWER")).isFalse();
        }

        @Test
        void onlySomebodyWhoIsIn_canBePlacedOnATeam() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            String home = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            saysInAndThenCannot(cat, gameId);

            assertRefused(owner, moveAthlete(placeOf(ben, gameId), home));
            assertRefused(owner, moveAthlete(placeOf(cat, gameId), home));
            assertThat(mutationTypename(owner, moveAthlete(placeOf(ann, gameId), home)))
                    .isEqualTo(ATHLETE_MOVED);
            assertThat(rosterOf(home)).containsExactly(ann.id());
        }

        @Test
        void withoutATeam_nobodyHasStatistics_untilTheyArePlaced() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home");
            answers(ann, sayIn(gameId));
            starts(gameId);

            assertThat(savesAssistsOf(ann, gameId)).isEqualTo(StatsTestClient.REFUSAL);
            assertThat(mutationTypename(owner, moveAthlete(placeOf(ann, gameId), home)))
                    .isEqualTo(ATHLETE_MOVED);
            assertThat(savesAssistsOf(ann, gameId)).containsEntry("__typename", StatsTestClient.SAVED);
        }

        @Test
        void whoWaitsOrCannotCome_hasNoStatistics() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            saysInAndThenCannot(cat, gameId);
            starts(gameId);

            assertThat(answerOf(ben, gameId)).isEqualTo("WAITING");
            assertThat(savesAssistsOf(ben, gameId)).isEqualTo(StatsTestClient.REFUSAL);
            assertThat(answerOf(cat, gameId)).isEqualTo("OUT");
            assertThat(savesAssistsOf(cat, gameId)).isEqualTo(StatsTestClient.REFUSAL);
        }
    }

    @Nested
    class CannotCome {

        @Test
        void anOrganizer_cannotTurnItIntoIn_beforeTheStart_andCanAfterIt() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home");
            saysInAndThenCannot(ann, gameId);

            assertRefused(owner, addToTeam(gameId, home, ann.id()));
            assertRefused(owner, addSide(gameId, "Away", ann.id()));
            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");

            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(mutationTypename(owner, addToTeam(gameId, home, ann.id())))
                    .isEqualTo(ATHLETE_ADDED);
            assertThat(rosterOf(home)).containsExactly(ann.id());
            assertThat(answerOf(ann, gameId)).isEqualTo("IN");
        }

        @Test
        void saidByAStranger_keepsNoPlaceForThem_andNoRightToReadTheGame() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            block(owner, ben);
            long before = gameRevision(owner.tester(), gameId);

            for (Account stranger : List.of(ann, ben)) {
                Map<String, Object> answered = mutation(
                        stranger,
                        sayCannot(gameId),
                        "... on AnswerGameResponse { game { id viewerAthlete { answer } } }");
                assertThat(answered.get("__typename")).isEqualTo(ANSWERED);
                assertThat(map(answered.get("game")))
                        .containsEntry("id", gameId)
                        .containsEntry("viewerAthlete", null);
            }

            assertThat(countOf(owner, gameId)).containsEntry("cannot", 0);
            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before);
            assertThat(gamesListedTo(ben)).isEmpty();
            setVisibility(gameId, "PRIVATE");
            for (Account stranger : List.of(ann, ben)) {
                assertThat(reads(stranger, gameId)).isFalse();
                assertThat(gamesListedTo(stranger)).isEmpty();
                assertRefused(stranger, sayCannot(gameId));
            }
        }

        @Test
        void inAGroupsGame_isRecordedForAMember_andNotForSomebodyElse() {
            String gameId = publicGroupGameWithAnn();

            answers(ann, sayCannot(gameId));
            answers(ben, sayCannot(gameId));

            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");
            assertThat(viewerAthlete(ben, gameId)).isNull();
            assertThat(countOf(owner, gameId)).containsEntry("cannot", 1).containsEntry("notAnswered", 1);
        }

        @Test
        void onAPrivateGame_theyKeepReadingIt() {
            String gameId = comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, null);
            teamIn(gameId, "Home", ann.id());
            assertThat(reads(ann, gameId)).isTrue();

            answers(ann, sayCannot(gameId));

            assertThat(reads(ann, gameId)).isTrue();
            assertThat(reads(ben, gameId)).isFalse();
            assertThat(gamesListedTo(ben)).isEmpty();
            assertRefused(ben, sayIn(gameId));
            answers(ann, sayIn(gameId));
        }

        @Test
        void anInvitation_isNotSentToThem_andTellsThemNothing() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            saysInAndThenCannot(ann, gameId);

            Map<String, Object> sent = mutation(
                    owner,
                    "sendGameInvitations(input: { gameId: %s, userIds: [%d, %d] })"
                            .formatted(gameId, ann.id(), ben.id()),
                    "... on SendGameInvitationsResponse { invitations { invitee { id } } }");

            assertThat(listOf(sent.get("invitations")))
                    .containsExactly(Map.of("invitee", Map.of("id", ben.id().toString())));
            awaitNotificationCount(ben.tester(), 1);
            awaitEventPublicationsDrained();
            assertThat(jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM notification WHERE user_id = ?", Integer.class, ann.id()))
                    .isZero();
        }

        @Test
        void theSameAnswerAgain_changesNothing() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            answers(ann, sayIn(gameId));
            long afterIn = gameRevision(owner.tester(), gameId);
            answers(ann, sayIn(gameId));
            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(afterIn);

            answers(ann, sayCannot(gameId));
            long afterOut = gameRevision(owner.tester(), gameId);
            answers(ann, sayCannot(gameId));
            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(afterOut).isGreaterThan(afterIn);
        }
    }

    @Nested
    class TakenOff {

        @Test
        void aPrivateGame_isClosedToThem_untilTheOrganizerAddsThemAgain() {
            String gameId = comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home", ann.id());
            assertThat(gamesListedTo(ann)).containsExactly(gameId);

            takesOff(gameId, ann);

            assertThat(refusal(body(ann, RosterQueries.ofGame(gameId, "")), "game"))
                    .as("the answer for somebody who never had a place")
                    .isEqualTo(refusal(body(ben, RosterQueries.ofGame(gameId, "")), "game"));
            assertThat(gamesListedTo(ann)).isEmpty();
            assertThat(refusalWithoutReference(ann, sayIn(gameId)))
                    .isEqualTo(refusalWithoutReference(ann, sayIn(999_999_999L)));

            assertThat(mutationTypename(owner, addToTeam(gameId, home, ann.id())))
                    .isEqualTo(ATHLETE_ADDED);
            assertThat(rosterOf(home)).containsExactly(ann.id());
            assertThat(reads(ann, gameId)).isTrue();
        }

        @Test
        void aPublicGame_canStillBeAnswered() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home", ann.id());

            takesOff(gameId, ann);

            assertThat(viewerAthlete(ann, gameId)).isNull();
            assertThat(field(body(ann, RosterQueries.ofGame(gameId, "can(action: ANSWER)")), "game"))
                    .containsEntry("can", true);
            assertThat(can(ann, gameId, home, "ANSWER")).isTrue();
            answers(ann, sayIn(gameId, home));
            assertThat(rosterOf(home)).containsExactly(ann.id());
        }

        @Test
        void whoSaidTheyCannotCome_losesThePlaceToo_soTheOrganizerCanAddThem() {
            String gameId = comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, null);
            String home = teamIn(gameId, "Home", ann.id());
            assertThat(mutationTypename(ann, removeAthletes(gameId, placeOf(ann, gameId))))
                    .isEqualTo(ATHLETES_REMOVED);
            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");
            assertRefused(owner, addToTeam(gameId, home, ann.id()));

            takesOff(gameId, ann);

            assertThat(reads(ann, gameId)).isFalse();
            assertThat(mutationTypename(owner, addToTeam(gameId, home, ann.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }

        @Test
        void anOrganizerWhoTakesThemselvesOffWithOthers_keepsTheirOwnAnswer() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            answers(owner, sayIn(gameId));
            teamIn(gameId, "Home", owner.id(), ann.id());

            assertThat(mutationTypename(owner, removeAthletes(gameId, placeOf(owner, gameId), placeOf(ann, gameId))))
                    .isEqualTo(ATHLETES_REMOVED);

            assertThat(answerOf(owner, gameId)).isEqualTo("OUT");
            assertThat(viewerAthlete(ann, gameId)).isNull();
        }

        @Test
        void inAGroupsGame_aMemberKeepsReadingAsSomebodyWhoCannotCome_andSomebodyElseIsGone() {
            String gameId = publicGroupGameWithAnn();
            String home = teamIn(gameId, "Home", ann.id(), ben.id());
            setVisibility(gameId, "PRIVATE");
            assertThat(reads(ben, gameId)).isTrue();

            takesOff(gameId, ann);
            takesOff(gameId, ben);

            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");
            assertThat(countOf(owner, gameId)).containsEntry("cannot", 1);
            assertRefused(owner, addToTeam(gameId, home, ann.id()));
            assertThat(reads(ben, gameId)).isFalse();
            assertThat(gamesListedTo(ben)).isEmpty();
            assertThat(mutationTypename(owner, addToTeam(gameId, home, ben.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }

        @Test
        void inALeaguesGame_theTeamKeepsTheirName() {
            LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
            String leagueId = leagues.createLeague(leagues.createOrganization("Off Org"), "Off League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String homeTeam = leagues.createTeam(seasonId, "Home");
            leagues.addMember(leagueId, ann.tester(), ann.id());
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            String gameId = leagues.scheduleGame(seasonId, homeTeam, leagues.createTeam(seasonId, "Away"), "PRIVATE");
            String place = placeOf(ann, gameId);

            takesOff(gameId, ann);

            assertThat(answerOf(ann, gameId)).isEqualTo("OUT");
            assertThat(rosters.placeOn(Long.valueOf(leagues.sideId(gameId, "Home")), ann.id()))
                    .isEqualTo(Long.valueOf(place));
            assertThat(countOf(owner, gameId)).containsEntry("cannot", 1);
        }
    }

    @Nested
    class WhoSeesWhat {

        @Test
        void aStranger_getsNoSignOfWhoWaitsAndWhoCannot() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            saysInAndThenCannot(cat, gameId);

            Map<String, Object> forTheOwner = answersOf(owner, gameId);
            assertThat(userIdsIn(forTheOwner.get("waiting")))
                    .containsExactly(ben.id().toString());
            assertThat(userIdsIn(forTheOwner.get("cannot")))
                    .containsExactly(cat.id().toString());
            assertThat(map(forTheOwner.get("count"))).isEqualTo(Map.of("in", 1, "notAnswered", 0, "cannot", 1));

            Map<String, Object> forAStranger = answersOf(account("answer-stranger"), gameId);
            assertThat(map(forAStranger.get("count")))
                    .containsEntry("in", 1)
                    .containsEntry("notAnswered", null)
                    .containsEntry("cannot", null);
            assertThat(forAStranger)
                    .containsEntry("waiting", null)
                    .containsEntry("cannot", null)
                    .containsEntry("notAnswered", null)
                    .containsEntry("waitingCount", 1);
        }

        @Test
        void aVisitor_readsWhoIsInWithoutASide_asAStrangerDoes_untilTheGameIsPrivate() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            Account visitor = new Account(graphQlTester, null);

            Object forAVisitor = answersOf(visitor, gameId).get("withoutSide");

            assertThat(userIdsIn(forAVisitor))
                    .containsExactly(ann.id().toString(), ben.id().toString());
            assertThat(forAVisitor)
                    .isEqualTo(answersOf(account("answer-stranger"), gameId).get("withoutSide"));
            setVisibility(gameId, "PRIVATE");
            assertThat(reads(visitor, gameId)).isFalse();
        }

        @Test
        void membersOfTheGroup_seeWhoHasNotAnswered_untilTheGameWasPlayed() {
            GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
            String groupId = groups.createGroup("Answering Group");
            groups.addMember(groupId, ann.tester(), ann.id());
            groups.addMember(groupId, ben.tester(), ben.id());
            String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
            moveStart(gameId, Instant.now().plus(IN_A_WEEK));
            answers(ann, sayIn(gameId));

            Map<String, Object> answers = answersOf(ann, gameId);
            assertThat(map(answers.get("count")))
                    .containsEntry("in", 1)
                    .containsEntry("notAnswered", 2)
                    .containsEntry("cannot", 0);
            assertThat(listOf(map(answers.get("notAnswered")).get("edges")).stream()
                            .map(edge -> map(edge.get("node")))
                            .map(AnswerGameIntegrationTest::userIdOf))
                    .containsExactly(owner.id().toString(), ben.id().toString());

            moveStart(gameId, Instant.now().minusSeconds(60));
            assertThat(answersOf(ann, gameId)).containsEntry("notAnswered", null);
            assertThat(countOf(ann, gameId)).containsEntry("notAnswered", null);
        }

        @Test
        void somebodyHiddenByABlock_isCounted_andHasNoName() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            answers(ann, sayIn(gameId));
            saysInAndThenCannot(cat, gameId);
            block(ben, ann);
            answers(ben, sayIn(gameId));

            Map<String, Object> answers = answersOf(ben, gameId);

            assertThat(map(answers.get("count"))).containsEntry("in", 2);
            List<Map<String, Object>> withoutATeam = listOf(answers.get("withoutSide"));
            assertThat(withoutATeam).hasSize(2);
            assertThat(isNameless(map(withoutATeam.getLast().get("person")))).isTrue();
        }

        @Test
        void inALeague_whoRunsItAndThePersonThemselves_readAnAnswer_andAStrangerDoesNot() {
            LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
            String leagueId = leagues.createLeague(leagues.createOrganization("Answer Org"), "Answer League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String homeTeam = leagues.createTeam(seasonId, "Home");
            leagues.addMember(leagueId, ann.tester(), ann.id());
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            String gameId = leagues.scheduleGame(seasonId, homeTeam, leagues.createTeam(seasonId, "Away"), "PUBLIC");
            assertThat(countOf(owner, gameId)).containsEntry("in", 0).containsEntry("notAnswered", 1);

            answers(ann, sayIn(gameId));

            assertThat(answerOnTheFirstSide(owner, gameId)).isEqualTo("IN");
            assertThat(answerOnTheFirstSide(ann, gameId)).isEqualTo("IN");
            assertThat(answerOnTheFirstSide(ben, gameId)).isNull();
            assertRefused(ben, sayIn(gameId));

            answers(ann, sayCannot(gameId));
            assertThat(rosters.placeOn(Long.valueOf(leagues.sideId(gameId, "Home")), ann.id()))
                    .as("the league's roster stays")
                    .isEqualTo(Long.valueOf(placeOf(ann, gameId)));
            assertThat(countOf(owner, gameId)).containsEntry("cannot", 1);
        }

        @Test
        void whereSomebodyWaits_isToldToThemAndToWhoRunsTheGame_andToNobodyElse() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 1);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            answers(cat, sayIn(gameId));
            Account stranger = account("answer-stranger");

            try (GameEventFeed ofTheOwner = placesFeed("answer-owner", gameId);
                    GameEventFeed ofBen = placesFeed("answer-ben", gameId);
                    GameEventFeed ofTheStranger = placesFeed("answer-stranger", gameId)) {
                answers(cat, sayCannot(gameId));

                List<String> forTheOwner = List.of("IN null", "WAITING 1", "OUT null");
                assertThat(answersShown(map(ofTheOwner.next().get("game")))).containsExactlyElementsOf(forTheOwner);
                assertThat(answersShown(owner, gameId)).containsExactlyElementsOf(forTheOwner);
                assertThat(answersShown(map(ofBen.next().get("game")))).containsExactly("WAITING 1", "IN null");
                assertThat(answersShown(ben, gameId)).containsExactly("WAITING 1", "IN null");
                assertThat(answersShown(map(ofTheStranger.next().get("game")))).containsExactly("IN null");
                assertThat(answersShown(stranger, gameId)).containsExactly("IN null");
                assertThat(answersShown(new Account(graphQlTester, null), gameId))
                        .containsExactly("IN null");
            }
        }

        @Test
        void inALeague_thePlayersOfTheOtherTeam_areToldNoAnswerAndNoPlaceInLine() {
            LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
            String leagueId = leagues.createLeague(leagues.createOrganization("Line Org"), "Line League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String homeTeam = leagues.createTeam(seasonId, "Home");
            String awayTeam = leagues.createTeam(seasonId, "Away");
            for (Account player : List.of(ann, ben, cat)) {
                leagues.addMember(leagueId, player.tester(), player.id());
            }
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, cat.id()));
            leagues.addPlayerToTeam(awayTeam, leagues.memberId(leagueId, ben.id()));
            String gameId = leagues.scheduleGame(seasonId, homeTeam, awayTeam, "PUBLIC");
            answers(ann, sayIn(gameId));
            jdbcTemplate.update(
                    "UPDATE game_athlete SET answer = 'WAITING', waiting_since = now(), side_id = NULL WHERE id = ?",
                    Long.valueOf(placeOf(cat, gameId)));

            assertThat(answersShown(ben, gameId)).isEmpty();
            assertThat(answersShown(account("answer-stranger"), gameId)).isEmpty();
            assertThat(answersShown(cat, gameId))
                    .as("their own, and that of somebody on their own team")
                    .containsExactly("WAITING 1", "IN null");
            assertThat(answersShown(owner, gameId)).containsExactly("IN null", "WAITING 1");
        }

        private GameEventFeed placesFeed(String sub, String gameId) {
            return GameEventFeed.listening(
                    authenticatedWsTester(sub), gameId, "... on GameChangedEvent { game { %s } }".formatted(PLACES));
        }

        private List<String> answersShown(Account viewer, String gameId) {
            return answersShown(field(body(viewer, RosterQueries.ofGame(gameId, PLACES)), "game"));
        }

        private List<String> answersShown(Map<String, Object> game) {
            List<Map<String, Object>> places = new ArrayList<>();
            if (game.get("viewerAthlete") != null) {
                places.add(map(game.get("viewerAthlete")));
            }
            listOf(game.get("sides")).forEach(side -> places.addAll(listOf(side.get("athletes"))));
            for (String list : List.of("withoutSide", "waiting", "cannot")) {
                Object athletes = map(game.get("answers")).get(list);
                if (athletes != null) {
                    places.addAll(listOf(athletes));
                }
            }
            return places.stream()
                    .filter(place -> place.get("answer") != null || place.get("waitingPosition") != null)
                    .map(place -> place.get("answer") + " " + place.get("waitingPosition"))
                    .toList();
        }

        @Test
        void inALeague_aRowOfStatistics_tellsAnAnswerOnlyToWhoMayReadIt_andNobodyWhoCannotCome() {
            LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
            String leagueId = leagues.createLeague(leagues.createOrganization("Rows Org"), "Rows League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String homeTeam = leagues.createTeam(seasonId, "Home");
            leagues.addMember(leagueId, ann.tester(), ann.id());
            leagues.addPlayerToTeam(homeTeam, leagues.memberId(leagueId, ann.id()));
            String gameId = leagues.scheduleGame(seasonId, homeTeam, leagues.createTeam(seasonId, "Away"), "PUBLIC");
            answers(ann, sayIn(gameId));
            Long home = rosters.teamNamed("Home", Long.valueOf(gameId));
            Long away = rosters.teamNamed("Away", Long.valueOf(gameId));
            assertThat(mutationTypename(owner, LeagueTestFixtures.report(gameId, home, 3, away, 1)))
                    .isEqualTo("ReportGameResultResponse");
            assertThat(savesAssistsOf(ann, gameId)).containsEntry("__typename", StatsTestClient.SAVED);

            assertThat(answersOnRows(owner, gameId)).containsExactly("IN", "IN");
            assertThat(answersOnRows(ann, gameId)).containsExactly("IN", "IN");
            assertThat(answersOnRows(ben, gameId)).containsExactly(null, null);

            answers(ann, sayCannot(gameId));

            for (Account viewer : List.of(owner, ann, ben)) {
                assertThat(answersOnRows(viewer, gameId)).isEmpty();
            }

            answers(ann, sayIn(gameId));

            assertThat(answersOnRows(ben, gameId)).containsExactly(null, null);
        }

        @Test
        void outsideALeague_aRowOfStatistics_tellsEverybodyWhoIsIn() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            answers(ann, sayIn(gameId, teamIn(gameId, "Home")));
            starts(gameId);
            assertThat(savesAssistsOf(ann, gameId)).containsEntry("__typename", StatsTestClient.SAVED);

            assertThat(answersOnRows(ben, gameId)).containsExactly("IN", "IN");
        }

        private List<Object> answersOnRows(Account viewer, String gameId) {
            String row = "athlete { answer waitingPosition }";
            Map<String, Object> page = field(
                    body(viewer, RosterQueries.ofGame(gameId, "stats { basketball { %s } }".formatted(row))), "game");
            Map<String, Object> list = field(
                    body(
                            viewer,
                            "query { basketballStats(input: { gameIds: [%s] }, first: 5) { edges { node { %s } } } }"
                                    .formatted(gameId, row)),
                    "basketballStats");
            List<Map<String, Object>> rows =
                    new ArrayList<>(listOf(map(page.get("stats")).get("basketball")));
            listOf(list.get("edges")).forEach(edge -> rows.add(map(edge.get("node"))));
            return rows.stream()
                    .map(shown -> map(shown.get("athlete")).get("answer"))
                    .toList();
        }

        private Object answerOnTheFirstSide(Account viewer, String gameId) {
            Map<String, Object> game =
                    field(body(viewer, RosterQueries.ofGame(gameId, "sides { name athletes { answer } }")), "game");
            return athletesOfTeamNamed(game, "Home").getFirst().get("answer");
        }
    }

    @Test
    void aBlockWithAnAdmin_stopsAStrangerFromSayingIn_butNotAMember_andNobodyFromSayingOut() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Blocking Group");
        groups.addMember(groupId, ann.tester(), ann.id());
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
        moveStart(gameId, Instant.now().plus(IN_A_WEEK));
        setVisibility(gameId, "PUBLIC");
        block(owner, ann);
        block(owner, ben);

        answers(ann, sayIn(gameId));
        assertRefused(ben, sayIn(gameId));
        answers(ben, sayCannot(gameId));
        answers(cat, sayIn(gameId));
    }

    @Test
    void anOpenInvitation_isAnsweredWithTheGame() {
        String gameId = comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, null);
        assertThat(mutationTypename(
                        owner,
                        "sendGameInvitations(input: { gameId: %s, userIds: [%d, %d] })"
                                .formatted(gameId, ann.id(), ben.id())))
                .isEqualTo("SendGameInvitationsResponse");

        answers(ann, sayIn(gameId));
        answers(ben, sayCannot(gameId));

        assertThat(jdbcTemplate.queryForList(
                        "SELECT invitee_id, status FROM game_invitation WHERE game_id = ?", Long.valueOf(gameId)))
                .extracting(row -> row.get("invitee_id"), row -> row.get("status"))
                .containsExactly(tuple(ann.id(), "ACCEPTED"));
        assertThat(reads(ann, gameId)).isTrue();
        assertThat(reads(ben, gameId)).isFalse();
    }

    @Test
    void aStartedOrArchivedGame_isAnsweredByNobody() {
        String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
        moveStart(gameId, Instant.now().minusSeconds(60));

        assertRefused(ann, sayIn(gameId));
        assertRefused(ann, sayCannot(gameId));
        assertRefused(ann, sayIn(999_999_999L));
        assertThat(viewerAthlete(ann, gameId)).isNull();
    }

    @Test
    void waitingInLine_isNoAnswerSomebodyCanGive() {
        String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);

        assertRefused(ann, "answerGame(input: { gameId: %s, answer: WAITING })".formatted(gameId));

        assertThat(viewerAthlete(ann, gameId)).isNull();
    }

    @Test
    void aListOfGames_costsTheSame_howeverManyGamesAndAnswersItHas() {
        for (int number = 0; number < 6; number++) {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, 2);
            teamIn(gameId, "Home");
            for (Account person : List.of(ann, ben, cat).subList(0, 1 + number % 3)) {
                answers(person, sayIn(gameId));
            }
        }

        Statements one = listOfAnswers(1);
        Statements many = listOfAnswers(6);

        assertThat(many.count()).as("%s\n%s", one, many).isEqualTo(one.count());
        assertThat(many.count()).as("%s", many).isEqualTo(STATEMENTS_OF_A_LIST_WITH_ANSWERS);
    }

    private Statements listOfAnswers(int games) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                .document("""
                        query {
                          games(input: { organizedByMe: true }, first: %d) {
                            edges { node { places viewerAthlete { answer } answers { count { in notAnswered cannot } waitingCount } } }
                          }
                        }
                        """.formatted(games))
                .execute()
                .path("games.edges[*].node.answers.count.in")
                .entityList(Integer.class)
                .hasSize(games));
    }

    @Test
    void addingToSingles_withoutALimit_stillMakesTwoSides() {
        String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, null);

        assertThat(mutationTypename(owner, addToSingles(gameId, ann.id()))).isEqualTo(ATHLETE_ADDED);
        assertThat(mutationTypename(owner, addToSingles(gameId, ben.id()))).isEqualTo(ATHLETE_ADDED);
        assertRefused(owner, addToSingles(gameId, cat.id()));
    }

    private void starts(String gameId) {
        moveStart(gameId, Instant.now().minusSeconds(60));
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
    }

    private Map<String, Object> savesAssistsOf(Account person, String gameId) {
        return StatsTestClient.answer(
                StatsTestClient.save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        StatsTestClient.row(placeOf(person, gameId), "assists: 2")),
                StatsMutation.BASKETBALL);
    }

    private static void answers(Account person, String call) {
        assertThat(mutationTypename(person, call)).isEqualTo(ANSWERED);
    }

    private static void saysInAndThenCannot(Account person, String gameId) {
        answers(person, sayIn(gameId));
        answers(person, sayCannot(gameId));
    }

    private void takesOff(String gameId, Account person) {
        assertThat(mutationTypename(owner, removeAthletes(gameId, placeOf(person, gameId))))
                .isEqualTo(ATHLETES_REMOVED);
    }

    private String publicGroupGameWithAnn() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Expecting Group");
        groups.addMember(groupId, ann.tester(), ann.id());
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
        moveStart(gameId, Instant.now().plus(IN_A_WEEK));
        setVisibility(gameId, "PUBLIC");
        return gameId;
    }

    private void setVisibility(String gameId, String visibility) {
        assertThat(mutationTypename(
                        owner, "updateGame(input: { id: %s, visibility: %s })".formatted(gameId, visibility)))
                .isEqualTo("UpdateGameResponse");
    }

    private void setPlaces(String gameId, Integer places) {
        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, places: %s })".formatted(gameId, places)))
                .isEqualTo("UpdateGameResponse");
    }

    private String teamIn(String gameId, String name, Object... userIds) {
        assertThat(mutationTypename(owner, addSide(gameId, name, userIds))).isEqualTo(SIDE_ADDED);
        return rosters.teamNamed(name, Long.valueOf(gameId)).toString();
    }

    private void moveStart(String gameId, Instant start) {
        jdbcTemplate.update("UPDATE game SET start_date = ? WHERE id = ?", Timestamp.from(start), Long.valueOf(gameId));
    }

    private static List<String> gamesListedTo(Account viewer) {
        return viewer.tester()
                .document("query { games(input: { myGames: true }, first: 10) { edges { node { id } } } }")
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static boolean reads(Account viewer, String gameId) {
        Map<String, Object> data =
                map(body(viewer, RosterQueries.ofGame(gameId, "")).get("data"));
        return data != null && data.get("game") != null;
    }

    private static boolean can(Account viewer, String gameId, String teamId, String action) {
        Map<String, Object> game = field(
                body(viewer, RosterQueries.ofGame(gameId, "sides { id can(action: %s) }".formatted(action))), "game");
        return listOf(game.get("sides")).stream()
                .filter(side -> teamId.equals(side.get("id")))
                .anyMatch(side -> (boolean) side.get("can"));
    }

    private static Object answerOf(Account person, String gameId) {
        return viewerAthlete(person, gameId).get("answer");
    }

    private static String placeOf(Account person, String gameId) {
        return (String) viewerAthlete(person, gameId).get("id");
    }

    private static Map<String, Object> viewerAthlete(Account person, String gameId) {
        return map(
                field(body(person, RosterQueries.ofGame(gameId, "viewerAthlete { id answer waitingPosition }")), "game")
                        .get("viewerAthlete"));
    }

    private static Map<String, Object> answersOf(Account viewer, String gameId) {
        return map(field(body(viewer, RosterQueries.ofGame(gameId, ANSWERS)), "game")
                .get("answers"));
    }

    private static Map<String, Object> countOf(Account viewer, String gameId) {
        return map(answersOf(viewer, gameId).get("count"));
    }

    private static List<Object> userIdsIn(Object athletes) {
        return listOf(athletes).stream()
                .map(AnswerGameIntegrationTest::userIdOf)
                .toList();
    }

    private static Object userIdOf(Map<String, Object> athlete) {
        return map(map(athlete.get("person")).get("user")).get("id");
    }
}
