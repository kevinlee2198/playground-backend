package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WhatChangedForAPersonIntegrationTest extends AbstractSeriesIntegrationTest {

    private static final Duration IN_A_WEEK = Duration.ofDays(7);
    private static final Duration BEFORE_THE_LINE = Duration.ofHours(25);
    private static final Duration AFTER_THE_LINE = Duration.ofHours(23);

    private Account owner;
    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpPeople() {
        owner = account("changed-owner");
        ann = member("ann");
        ben = member("ben");
        cat = member("cat");
    }

    @Nested
    class TheirAnswer {

        @Test
        void whoMovesUp_isToldThatTheyAreIn_andNobodyElseIsToldAnything() {
            String gameId = fullWithTwoWaiting(BEFORE_THE_LINE);

            says(ann, sayCannot(gameId));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben));
            assertThat(newestAnswerNotice(ben)).isEqualTo(answerNotice("IN", null, gameId));
            assertThat(placeFree()).isEmpty();
            assertThat(cannotCome()).isEmpty();
        }

        @Test
        void morePlaces_letWhoWaitedIn_andTheyAreTold() {
            String gameId = fullWithTwoWaiting(IN_A_WEEK);

            setPlaces(gameId, 3);

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben, cat));
        }

        @Test
        void whoIsPutIn_isToldWhoDidIt_once_butNotWhoPutsInThemselves() {
            String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
            says(cat, sayIn(gameId));
            says(owner, sayIn(gameId));

            does(owner, addToSingles(gameId, ann.id()));
            does(owner, addSide(gameId, "Home", ann.id(), cat.id()));
            does(owner, addToTeam(gameId, rosters.teamNamed("Home", Long.valueOf(gameId)), owner.id()));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ann));
            assertThat(newestAnswerNotice(ann)).isEqualTo(answerNotice("IN", owner, gameId));
        }

        @Test
        void whoIsTakenOff_isToldWhoDidIt_butNotWhoCouldNotComeAnyway_norWhoLeaves() {
            String gameId = lastGame("places: 4");
            says(ann, sayIn(gameId));
            does(ann, addGuestToSingles(gameId, "Dave"));
            says(ben, sayIn(gameId));
            says(ben, sayCannot(gameId));
            says(cat, sayIn(gameId));

            does(admin, removeAthletes(gameId, placeOf(gameId, ann), placeOf(gameId, ben)));
            does(cat, removeAthletes(gameId, placeOf(gameId, cat)));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ann));
            assertThat(newestAnswerNotice(ann)).isEqualTo(answerNotice("OUT", admin, gameId));
        }

        @Test
        void whoIsTakenOffAGameTheyMayNotSeeAnyMore_isNotToldOfIt() {
            String open = comingGame(owner, TENNIS_SINGLES, "PUBLIC", IN_A_WEEK, null);
            says(ann, sayIn(open));
            String closed = comingGame(owner, TENNIS_SINGLES, "PRIVATE", IN_A_WEEK, null);
            does(owner, addToSingles(closed, ben.id()));
            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben));

            does(owner, removeAthletes(open, placeOf(open, ann)));
            does(owner, removeAthletes(closed, placeOf(closed, ben)));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ann, ben));
        }

        @Test
        void oneActInManyGames_isOneMessage() {
            for (String gameId : List.of(lastGame("places: 1"), lastGame("places: 1"))) {
                says(ann, sayIn(gameId));
                says(ben, sayIn(gameId));
            }

            does(ann, MemberTestFixtures.leave("groupId", groupId));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben));
            assertThat(listOf(newestAnswerNotice(ben).get("games"))).hasSize(2);
        }

        @Test
        void whoHearsOfAMoveOrOfOnAfterAll_isNotToldOnTopThatTheyAreIn() {
            String gameId = lastGame("places: 1");
            says(ann, sayIn(gameId));
            says(ben, sayIn(gameId));
            does(admin, "cancelGame(input: { gameId: %s })".formatted(gameId));
            does(ann, MemberTestFixtures.leave("groupId", groupId));

            does(admin, "resumeGame(input: { gameId: %s })".formatted(gameId));

            assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
            assertThat(toldWith("GAME_RESUMED")).containsExactlyElementsOf(ids(ben, cat));
            assertThat(answerChanged()).isEmpty();
        }

        @Test
        void moreRoomAtAnotherTime_isOneMessage_inOneGameAndInASeries() {
            String gameId = lastGame("places: 1");
            String seriesId = weekly("places: 1");
            String gameOfTheSeries = groups.comingGames(seriesId).getLast();
            for (String full : List.of(gameId, gameOfTheSeries)) {
                says(ann, sayIn(full));
                says(ben, sayIn(full));
            }
            LocalDateTime anHourLater = datesOf(seriesId).getLast().atTime(LocalTime.of(20, 0));

            does(admin, "updateGame(input: { id: %s, localStart: \"%s\", places: 2 })".formatted(gameId, anHourLater));
            does(
                    admin,
                    "updateGameSeries(input: { seriesId: %s, startTime: \"20:00\", places: 2 })".formatted(seriesId));

            assertThat(answersOf(gameId)).isEqualTo(Map.of(ann.id(), "IN", ben.id(), "IN"));
            assertThat(answersOf(gameOfTheSeries)).isEqualTo(Map.of(ann.id(), "IN", ben.id(), "IN"));
            assertThat(answerChanged()).isEmpty();
        }

        @Test
        void morePlacesInASeries_letWhoWaitedIn_andTheyAreTold() {
            String seriesId = weekly("places: 1");
            String gameId = groups.comingGames(seriesId).getLast();
            says(ann, sayIn(gameId));
            says(ben, sayIn(gameId));

            does(admin, "updateGameSeries(input: { seriesId: %s, places: 2 })".formatted(seriesId));

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben));
        }

        @Test
        void whoMakesRoomForThemselves_isNotTold() {
            String early = comingGame(owner, TENNIS_SINGLES, "PUBLIC", BEFORE_THE_LINE, 1);
            String late = comingGame(owner, TENNIS_SINGLES, "PUBLIC", AFTER_THE_LINE, 1);
            for (String gameId : List.of(early, late)) {
                says(ann, sayIn(gameId));
                says(owner, sayIn(gameId));
                says(ben, sayIn(gameId));

                setPlaces(gameId, 3);
            }

            assertThat(answerChanged()).containsExactlyElementsOf(ids(ben));
            assertThat(placeFree()).containsExactlyElementsOf(ids(ben));
        }
    }

    @Nested
    class APlaceThatCameFree {

        @Test
        void isNotOneThatWasTooMany() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", AFTER_THE_LINE, 2);
            for (Account person : List.of(ann, ben, cat)) {
                says(person, sayIn(gameId));
            }
            setPlaces(gameId, 1);

            says(ann, sayCannot(gameId));

            assertThat(placeFree()).isEmpty();
        }

        @Test
        void afterTheLine_isToldToEverybodyWhoWaits_andNobodyIsMovedUp() {
            String gameId = fullWithTwoWaiting(AFTER_THE_LINE);

            says(ann, sayCannot(gameId));

            assertThat(placeFree()).containsExactlyElementsOf(ids(ben, cat));
            assertThat(answerChanged()).isEmpty();
            assertThat(newestNotice(ben, "... on PlaceFreeNotification { game { id viewerAthlete { answer } } }"))
                    .isEqualTo(Map.of(
                            "game",
                            Map.of("id", gameId, "viewerAthlete", Map.<String, Object>of("answer", "WAITING"))));
        }

        @Test
        void afterTheLine_becauseThereAreMorePlaces_isToldToo_butNotAfterAnotherChange() {
            String gameId = fullWithTwoWaiting(AFTER_THE_LINE);

            setPlaces(gameId, 2);
            assertThat(placeFree()).containsExactlyElementsOf(ids(ben, cat));

            does(owner, "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(gameId));
            says(cat, sayCannot(gameId));
            assertThat(placeFree()).containsExactlyElementsOf(ids(ben, cat));
        }
    }

    @Nested
    class APlayerWhoCannotComeAfterAll {

        @Test
        void afterTheLine_isToldToTheOrganizers_andBeforeItToNobody() {
            String late = comingGame(owner, TENNIS_SINGLES, "PUBLIC", AFTER_THE_LINE, null);
            String early = comingGame(owner, TENNIS_SINGLES, "PUBLIC", BEFORE_THE_LINE, null);
            for (String gameId : List.of(late, early)) {
                does(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, cat.id()));
                says(ann, sayIn(gameId));
                says(ann, sayCannot(gameId));
            }

            assertThat(cannotCome()).containsExactlyElementsOf(ids(owner, cat));
            assertThat(newestNotice(owner, "... on AthleteCannotComeNotification { game { id } user { id } }"))
                    .isEqualTo(Map.of(
                            "game",
                            Map.of("id", late),
                            "user",
                            Map.of("id", ann.id().toString())));
        }

        @Test
        void whoOnlyWaited_isNoNews_andAnOrganizerHearsNothingOfThemselves() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", AFTER_THE_LINE, 1);
            does(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, cat.id()));
            says(owner, sayIn(gameId));
            says(ann, sayIn(gameId));

            says(ann, sayCannot(gameId));
            assertThat(cannotCome()).isEmpty();

            does(owner, removeAthletes(gameId, placeOf(gameId, owner)));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(cat));
        }

        @Test
        void ofAGroupsGame_isToldToTheGroupsOrganizers_notToAnOwnerWhoLeftTheGroup() {
            String gameId = lastGame("places: 4");
            does(admin, "transferGameOwnership(input: { gameId: %s, userId: %d })".formatted(gameId, cat.id()));
            groups.changeRole(groupId, ben.id(), "ADMIN");
            groups.removeMember(groupId, cat.id());
            rosters.startIn(gameId, AFTER_THE_LINE);
            says(ann, sayIn(gameId));

            says(ann, sayCannot(gameId));

            assertThat(cannotCome()).containsExactlyElementsOf(ids(admin, ben));
        }

        @Test
        void whoWasInvited_isToldToTheInviter_atAnyTime_once() {
            String early = comingGame(owner, TENNIS_SINGLES, "PRIVATE", IN_A_WEEK, null);
            String late = comingGame(owner, TENNIS_SINGLES, "PRIVATE", AFTER_THE_LINE, null);
            for (String gameId : List.of(early, late)) {
                does(owner, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, ann.id()));
            }

            says(ann, sayCannot(early));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(owner));

            says(ann, sayIn(late));
            says(ann, sayCannot(late));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(owner, owner));
        }

        @Test
        void whoWasInvited_isToldToTheInviterAlone_andOnlyWhileTheyMaySeeTheGame() {
            String gameId = comingGame(owner, TENNIS_SINGLES, "PRIVATE", IN_A_WEEK, null);
            does(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, cat.id()));
            does(
                    cat,
                    "sendGameInvitations(input: { gameId: %s, userIds: [%d, %d] })"
                            .formatted(gameId, ann.id(), ben.id()));

            says(ann, sayCannot(gameId));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(cat));

            does(owner, "removeGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, cat.id()));
            says(ben, sayCannot(gameId));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(cat));
        }

        @Test
        void inALeague_isToldToTheCaptainOfTheirSide_only() {
            LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
            String leagueId = leagues.createLeague(leagues.createOrganization("Late Org"), "Late League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String home = leagues.createTeam(seasonId, "Home");
            String away = leagues.createTeam(seasonId, "Away");
            Account dan = account("changed-dan");
            for (Account player : List.of(ann, ben, cat, dan)) {
                leagues.addMember(leagueId, player.tester(), player.id());
            }
            leagues.rosterAndCaptain(home, leagues.memberId(leagueId, ann.id()), ann.id());
            leagues.addPlayerToTeam(home, leagues.memberId(leagueId, ben.id()));
            leagues.addPlayerToTeam(home, leagues.memberId(leagueId, dan.id()));
            leagues.rosterAndCaptain(away, leagues.memberId(leagueId, cat.id()), cat.id());
            String gameId = leagues.scheduleGame(
                    seasonId,
                    home,
                    away,
                    "PUBLIC",
                    Instant.now().plus(AFTER_THE_LINE).truncatedTo(ChronoUnit.SECONDS));

            says(ben, sayCannot(gameId));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(ann));

            says(cat, sayCannot(gameId));
            assertThat(cannotCome()).containsExactlyElementsOf(ids(ann));
        }
    }

    @Test
    void somebodyInABlock_isNotNamedInANotice() {
        String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", AFTER_THE_LINE, null);
        does(owner, addToSingles(gameId, ann.id()));
        says(ben, sayIn(gameId));
        says(ben, sayCannot(gameId));
        String whoCannotCome = "... on AthleteCannotComeNotification { user { id } }";
        assertThat(newestAnswerNotice(ann)).isEqualTo(answerNotice("IN", owner, gameId));
        assertThat(newestNotice(owner, whoCannotCome))
                .isEqualTo(Map.of("user", Map.of("id", ben.id().toString())));

        block(owner, ann);
        block(ben, owner);

        assertThat(newestAnswerNotice(ann)).isEqualTo(answerNotice("IN", null, gameId));
        assertThat(newestNotice(owner, whoCannotCome)).containsEntry("user", null);
    }

    private String fullWithTwoWaiting(Duration untilTheStart) {
        String gameId = comingGame(owner, TENNIS_SINGLES, "PUBLIC", untilTheStart, 1);
        for (Account person : List.of(ann, ben, cat)) {
            says(person, sayIn(gameId));
        }
        return gameId;
    }

    private String lastGame(String fields) {
        return groups.comingGames(weekly(fields)).getLast();
    }

    private void setPlaces(String gameId, int places) {
        does(owner, "updateGame(input: { id: %s, places: %d })".formatted(gameId, places));
    }

    private Long placeOf(String gameId, Account person) {
        return rosters.placeOf(gameId, person.id());
    }

    private List<Long> answerChanged() {
        return toldWith("YOUR_ANSWER_CHANGED");
    }

    private List<Long> placeFree() {
        return toldWith("PLACE_FREE");
    }

    private List<Long> cannotCome() {
        return toldWith("ATHLETE_CANNOT_COME");
    }

    private static Map<String, Object> newestAnswerNotice(Account reader) {
        return newestNotice(reader, "... on YourAnswerChangedNotification { answer changedBy { id } games { id } }");
    }

    private static Map<String, Object> answerNotice(String answer, Account changedBy, String gameId) {
        Map<String, Object> notice = new HashMap<>();
        notice.put("answer", answer);
        notice.put(
                "changedBy",
                changedBy == null ? null : Map.of("id", changedBy.id().toString()));
        notice.put("games", List.of(Map.of("id", gameId)));
        return notice;
    }

    private static Map<String, Object> newestNotice(Account reader, String fields) {
        return reader.tester()
                .document("query { notifications(first: 1) { edges { node { %s } } } }".formatted(fields))
                .execute()
                .path("notifications.edges[0].node")
                .entity(MAP)
                .get();
    }

    private static List<Long> ids(Account... people) {
        return Arrays.stream(people).map(Account::id).sorted().toList();
    }
}
