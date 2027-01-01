package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class OneGameOnlyIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NOT_ACCEPTED = "InputError";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private Account captain;
    private Account standIn;

    @BeforeEach
    void setUpPeople() {
        admin = account("one-game-admin");
        captain = account("one-game-captain");
        standIn = account("one-game-stand-in");
    }

    @Nested
    class InALeague {

        private LeagueTestFixtures leagues;
        private String leagueId;
        private String homeTeamId;
        private String awayTeamId;
        private Account opponent;
        private Account teammate;
        private Sides sides;

        @BeforeEach
        void aGameOfTheCaptainsTeam() {
            leagues = new LeagueTestFixtures(admin.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("One Game Org"), "One Game League", "PUBLIC");
            opponent = account("one-game-opponent");
            teammate = account("one-game-teammate");
            for (Account account : List.of(captain, standIn, opponent, teammate)) {
                leagues.addMember(leagueId, account.tester(), account.id());
            }
            String seasonId = leagues.createSeason(leagueId);
            homeTeamId = leagues.createTeam(seasonId, "Home");
            awayTeamId = leagues.createTeam(seasonId, "Away");
            leagues.rosterAndCaptain(homeTeamId, memberId(captain), captain.id());
            leagues.addPlayerToTeam(awayTeamId, memberId(opponent));
            sides = sidesOf(leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC"));
        }

        @Test
        void aCaptain_addsSomebodyOfTheLeague_withOrWithoutAnAccount_andNobodyIsPutOnTheTeam() {
            String typed = leagues.addTypedName(leagueId, "Sam");

            assertAdded(captain, sides.first(), member(memberId(standIn)));
            assertAdded(captain, sides.first(), member(typed));

            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(captain.id(), standIn.id());
            assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).containsExactly(rosters.guestNamed("Sam"));
            assertThat(peopleOnHomeTeam()).isOne();
        }

        @Test
        void aNameTypedForOneGame_isNotInTheLeague() {
            assertAdded(captain, sides.first(), RosterMutations.guestName("Dave"));

            assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).hasSize(1);
            assertThat(jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM membership m JOIN person p ON p.id = m.person_id"
                                    + " WHERE p.name = 'Dave'",
                            Long.class))
                    .isZero();
            assertThat(peopleOnHomeTeam()).isOne();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void aCaptain_changesNothingOnTheOtherSide(boolean theGameHasBegun) {
            if (theGameHasBegun) {
                rosters.letTheStartPass(sides.gameId());
            }

            assertRefused(captain, add(sides.second(), member(memberId(standIn))));
            assertRefused(captain, add(sides.second(), RosterMutations.guestName("Dave")));
            assertRefused(captain, add(sides.second(), RosterMutations.userId(standIn.id())));
            assertRefused(captain, add(sides.first(), member(memberId(opponent))));
            assertRefused(captain, rosters.takeOff(sides.second(), opponent.id()));

            assertThat(rosters.membersOfTeam(sides.second())).containsExactly(opponent.id());
            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(captain.id());
        }

        @Test
        void somebodyWhoCannotCome_andPlaysForTheOtherTeam_isNotTheCaptainsToTake() {
            assertThat(mutationTypename(opponent, RosterMutations.sayCannot(sides.gameId())))
                    .isEqualTo(RosterMutations.ANSWERED);
            rosters.letTheStartPass(sides.gameId());

            assertRefused(captain, add(sides.first(), member(memberId(opponent))));

            assertThat(rosters.sideOrNull(opponent.id(), Long.valueOf(sides.gameId())))
                    .isEqualTo(sides.second());
        }

        @Test
        void nobodyAddsSomebodyOfAnotherLeague() {
            String otherLeagueId =
                    leagues.createLeague(leagues.createOrganization("Other Org"), "Other League", "PUBLIC");
            String elsewhere = leagues.addTypedName(otherLeagueId, "Lee");
            Account stranger = account("one-game-stranger");

            for (Account caller : List.of(captain, admin)) {
                assertRefused(caller, add(sides.first(), member(elsewhere)));
            }
            assertRefused(captain, add(sides.first(), RosterMutations.userId(stranger.id())));

            assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).isEmpty();
        }

        @Test
        void somebodyWhoIsInAlready_countsAsAdded_andOnTheOtherSideIsNotAccepted() {
            String typed = leagues.addTypedName(leagueId, "Sam");
            assertAdded(admin, sides.first(), member(typed));
            assertAdded(admin, sides.first(), member(typed));

            assertThat(mutationTypename(admin, add(sides.second(), member(typed))))
                    .isEqualTo(NOT_ACCEPTED);
            assertThat(mutationTypename(admin, add(sides.second(), member(memberId(captain)))))
                    .isEqualTo(NOT_ACCEPTED);

            assertThat(rosters.guestIdsIn(Long.valueOf(sides.gameId()))).hasSize(1);
        }

        @Test
        void fromTheStartOn_aCaptainCorrectsWhoPlayed_themselvesIncluded_untilTheResultIsFinal() {
            rosters.letTheStartPass(sides.gameId());
            assertThat(mayChangeTheirSide()).isTrue();

            assertAdded(captain, sides.first(), member(memberId(standIn)));
            assertThat(mutationTypename(captain, rosters.takeOff(sides.first(), captain.id())))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);
            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(standIn.id());

            assertThat(mutationTypename(
                            opponent, LeagueTestFixtures.report(sides.gameId(), sides.first(), 3, sides.second(), 1)))
                    .isEqualTo("ReportGameResultResponse");
            assertAdded(captain, sides.first(), member(memberId(captain)));
            assertThat(mutationTypename(
                            admin, LeagueTestFixtures.confirm(sides.gameId(), sides.first(), 3, sides.second(), 1)))
                    .isEqualTo("ConfirmGameResultResponse");

            assertThat(mayChangeTheirSide()).isFalse();
            assertRefused(captain, rosters.takeOff(sides.first(), standIn.id()));
            assertRefused(captain, add(sides.first(), RosterMutations.guestName("Dave")));
        }

        @Test
        void twoCaptainsWantTheSameStandIn_theFirstHasThem() throws Exception {
            leagues.rosterAndCaptain(awayTeamId, memberId(opponent), opponent.id());
            String wanted = member(memberId(standIn));

            List<String> answers;
            try (GameRowLockGate gate = GameRowLockGate.holding(
                    transactionManager, jdbcTemplate, "game", () -> rosters.lockGameOf(sides.first()))) {
                answers = gate.runInQueueOrder(
                        () -> mutationTypename(captain, add(sides.first(), wanted)),
                        () -> mutationTypename(opponent, add(sides.second(), wanted)));
            }

            assertThat(answers).containsExactly(RosterMutations.ATHLETE_ADDED, "RefusedError");
            assertThat(rosters.sideOrNull(standIn.id(), Long.valueOf(sides.gameId())))
                    .isEqualTo(sides.first());
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whoIsCaptainNoLonger_whenTheirTurnComes_changesNothing(boolean adds) throws Exception {
            leagues.addPlayerToTeam(homeTeamId, memberId(teammate));
            String place = leagues.addPlayerToTeam(homeTeamId, memberId(captain));
            String change = adds
                    ? add(sides.first(), member(memberId(standIn)))
                    : rosters.takeOff(sides.first(), teammate.id());

            List<String> answers;
            try (GameRowLockGate gate =
                    GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
                answers = gate.runInQueueOrder(
                        () -> mutationTypename(admin, "endLeagueTeamCaptaincy(teamPlayerId: %s)".formatted(place)),
                        () -> mutationTypename(captain, change));
            }

            assertThat(answers).containsExactly("EndLeagueTeamCaptaincyResponse", "RefusedError");
            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(captain.id(), teammate.id());
        }

        private boolean mayChangeTheirSide() {
            return listOf(field(
                                    body(
                                            captain,
                                            RosterQueries.ofGame(
                                                    sides.gameId(), "sides { can(action: ADD_PARTICIPANTS) }")),
                                    "game")
                            .get("sides"))
                    .getFirst()
                    .get("can")
                    .equals(true);
        }

        private String memberId(Account account) {
            return leagues.memberId(leagueId, account.id());
        }

        private long peopleOnHomeTeam() {
            return jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM league_team_player WHERE team_id = ? AND ended_at IS NULL",
                    Long.class,
                    Long.valueOf(homeTeamId));
        }

        private String add(Long sideId, String athlete) {
            return RosterMutations.addAthlete(UUID.randomUUID(), sides.gameId(), sideId, athlete);
        }

        private void assertAdded(Account caller, Long sideId, String athlete) {
            assertThat(mutationTypename(caller, add(sideId, athlete))).isEqualTo(RosterMutations.ATHLETE_ADDED);
        }
    }

    @Nested
    class InAGroup {

        private GroupTestFixtures groups;
        private String groupId;
        private String sam;

        @BeforeEach
        void aGroupWithATypedName() {
            groups = new GroupTestFixtures(admin.tester());
            groupId = groups.createGroup("One Game Group");
            groups.addMember(groupId, standIn.tester(), standIn.id());
            sam = groups.addTypedName(groupId, "Sam");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void anOrganizerPutsATypedNameIn_andNobodyElseDoes(boolean played) {
            String gameId = game();
            if (played) {
                rosters.letTheStartPass(gameId);
            }

            assertRefused(standIn, add(gameId, sam));
            assertThat(mutationTypename(admin, add(gameId, sam))).isEqualTo(RosterMutations.ATHLETE_ADDED);
            assertThat(mutationTypename(admin, add(gameId, sam))).isEqualTo(RosterMutations.ATHLETE_ADDED);

            assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).containsExactly(rosters.guestNamed("Sam"));
        }

        @Test
        void somebodyOfAnotherGroup_andAMemberOfNoGroupsGame_areRefused() {
            String elsewhere = groups.addTypedName(groups.createGroup("Other Group"), "Lee");

            assertRefused(admin, add(game(), elsewhere));
            assertRefused(admin, add(createdGame(admin, plan("")), sam));
        }

        @Test
        void aTypedNameThatIsRemoved_isInNoGameAhead_andStaysInTheOnesBefore() {
            String before = game();
            String ahead = game();
            for (String gameId : List.of(before, ahead)) {
                assertThat(mutationTypename(admin, add(gameId, sam))).isEqualTo(RosterMutations.ATHLETE_ADDED);
            }
            rosters.letTheStartPass(before);

            MemberTestFixtures.does(admin.tester(), MemberTestFixtures.remove(sam));

            assertThat(rosters.guestIdsIn(Long.valueOf(before))).containsExactly(rosters.guestNamed("Sam"));
            assertThat(rosters.guestIdsIn(Long.valueOf(ahead))).isEmpty();
        }

        @Test
        void aLoggedGame_takesMembersWithAndWithoutAnAccount() {
            String gameId = loggedGameId(logGameRaw(
                    admin, logged(sideOf(sam), sideOf(groups.memberId(groupId, standIn.id())), inTheGroup())));

            assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).containsExactly(rosters.guestNamed("Sam"));
            assertThat(answersOf(gameId)).containsOnlyKeys(standIn.id());
            assertThat(toldWith("ADDED_TO_GAME")).containsExactly(standIn.id());
        }

        @Test
        void aLoggedGame_takesNobodyOfAnotherGroup_nobodyWhoLeft_andNobodyWithoutAGroup() {
            String elsewhere = groups.addTypedName(groups.createGroup("Other Group"), "Lee");
            String gone = groups.addTypedName(groupId, "Kim");
            MemberTestFixtures.does(admin.tester(), MemberTestFixtures.remove(gone));

            for (String refused : List.of(
                    logged(sideOf(sam), sideOf(elsewhere), inTheGroup()),
                    logged(sideOf(sam), sideOf(gone), inTheGroup()),
                    logged(sideOf(sam), "{ athletes: [], name: \"Them\" }", ""))) {
                assertThat(logGameRaw(admin, refused)).containsEntry("__typename", "RefusedError");
            }
        }

        private String logged(String one, String two, String extra) {
            return input(BASKETBALL, yesterdayInChicago(), one, two, extra);
        }

        private String sideOf(String memberId) {
            return "{ athletes: [{ %s }] }".formatted(member(memberId));
        }

        private String inTheGroup() {
            return "groupId: " + groupId;
        }

        private String game() {
            return createdGame(admin, plan(inTheGroup()));
        }

        private String plan(String extra) {
            return """
                    createGame(input: {
                      sport: %s, requestId: "%s", localStart: "2030-04-01T18:00", timeZone: "UTC", visibility: PRIVATE, %s
                    })""".formatted(BASKETBALL, UUID.randomUUID(), extra);
        }

        private String add(String gameId, String memberId) {
            String sideId = rosters.sidesOf(Long.valueOf(gameId)).stream()
                    .findFirst()
                    .map(String::valueOf)
                    .orElseGet(() -> RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Home")));
            return RosterMutations.addAthlete(UUID.randomUUID(), gameId, sideId, member(memberId));
        }
    }

    private static String member(String memberId) {
        return "memberId: " + memberId;
    }
}
