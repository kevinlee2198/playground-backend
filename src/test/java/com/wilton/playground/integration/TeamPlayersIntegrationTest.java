package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;

class TeamPlayersIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String ADDED = "AddTeamPlayerResponse";
    private static final String REMOVED = "RemoveTeamPlayerResponse";
    private static final String MOVED = "MoveTeamPlayerResponse";
    private static final String CAPTAIN_SET = "SetLeagueTeamCaptainResponse";
    private static final String CAPTAINCY_ENDED = "EndLeagueTeamCaptaincyResponse";
    private static final String CAPTAIN_SUB = "team-captain";

    @Autowired
    private LeagueTeamPlayerService playerService;

    private Account admin;
    private Account captain;
    private Account otherCaptain;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String reds;
    private String blues;
    private String captainOnReds;

    @BeforeEach
    void twoTeamsWithACaptainEach() {
        admin = account("team-admin");
        captain = account(CAPTAIN_SUB);
        otherCaptain = account("team-other-captain");
        member = account("team-member");
        stranger = account("team-stranger");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        reds = leagues.createTeam(seasonId, "Reds");
        blues = leagues.createTeam(seasonId, "Blues");
        for (Account account : List.of(captain, otherCaptain, member)) {
            leagues.addMember(leagueId, account.tester(), account.id());
        }
        captainOnReds = leagues.addPlayerToTeam(reds, memberIdOf(captain));
        leagues.makeCaptain(captainOnReds);
        leagues.makeCaptain(leagues.addPlayerToTeam(blues, memberIdOf(otherCaptain)));
    }

    @Nested
    class TheCaptain {

        @Test
        void runsTheOwnTeam() {
            assertThat(teamActions(captain, reds)).containsExactlyInAnyOrder("ADD_PLAYER");

            assertThat(answer(captain, addMember(reds, memberIdOf(member)))).isEqualTo(ADDED);
            assertThat(answer(captain, addName(reds, "Sam", UUID.randomUUID()))).isEqualTo(ADDED);
            assertThat(playersOf(reds)).hasSize(3).last().extracting("person").hasToString("{name=Sam}");

            String sam = memberIdOnTeam(reds, "Sam");
            assertThat(answer(captain, MemberTestFixtures.rename(sam, "Samuel")))
                    .isEqualTo("RenameMemberResponse");

            String memberOnReds = placeOf(reds, member);
            assertThat(playerActions(captain, reds, memberOnReds)).containsExactlyInAnyOrder("REMOVE", "MAKE_CAPTAIN");
            assertThat(answer(captain, remove(memberOnReds))).isEqualTo(REMOVED);
            assertThat(playersOf(reds)).hasSize(2);
        }

        @Test
        void doesNothingForAnotherTeam() {
            String kim = leagues.addTypedName(leagueId, "Kim");
            leagues.addPlayerToTeam(blues, kim);
            String memberOnBlues = leagues.addPlayerToTeam(blues, memberIdOf(member));

            assertThat(teamActions(captain, blues)).isEmpty();
            assertThat(playerActions(captain, blues, memberOnBlues)).isEmpty();
            for (String call : List.of(
                    addMember(blues, memberIdOf(admin)),
                    addName(blues, "Sam", UUID.randomUUID()),
                    MemberTestFixtures.rename(kim, "Kimberly"),
                    remove(memberOnBlues),
                    makeCaptain(memberOnBlues))) {
                assertThat(answer(captain, call)).as(call).isEqualTo(REFUSED);
            }
            assertThat(playersOf(blues)).hasSize(3);
        }

        @Test
        void neitherChangesTheTeamItself_norMovesAnybody() {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            for (String call : List.of(
                    "updateLeagueTeam(input: { teamId: %s, name: \"Whites\" })".formatted(reds),
                    "deleteLeagueTeam(teamId: %s)".formatted(reds),
                    move(memberOnReds, blues))) {
                assertThat(answer(captain, call)).as(call).isEqualTo(REFUSED);
            }
        }

        @Test
        void addsNobodyWhoIsOnAnotherTeamOfTheSeason_butAnOrganizerDoes() {
            String memberId = memberIdOf(member);
            leagues.addPlayerToTeam(blues, memberId);

            assertThat(answer(captain, addMember(reds, memberId))).isEqualTo(REFUSED);
            assertThat(playersOf(reds)).hasSize(1);

            assertThat(answer(admin, addMember(reds, memberId))).isEqualTo(ADDED);
            assertThat(playersOf(reds)).hasSize(2);
            assertThat(playersOf(blues)).hasSize(2);
        }

        @Test
        void addsWhoIsOnATeamOfAnotherSeason() {
            leagues.addPlayerToTeam(
                    leagues.createTeam(leagues.createSeason(leagueId, "Autumn"), "Greens"), memberIdOf(member));

            assertThat(answer(captain, addMember(reds, memberIdOf(member)))).isEqualTo(ADDED);
        }

        @Test
        void addsNoNameOfTheirOwnToTheLeague() {
            assertThat(answer(captain, MemberTestFixtures.add("leagueId", leagueId, "Sam", UUID.randomUUID())))
                    .isEqualTo(REFUSED);
        }

        @Test
        void handsTheTeamOn_andRunsItNoLonger() {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            Map<String, Object> answer = mutation(
                    captain,
                    makeCaptain(memberOnReds),
                    "... on SetLeagueTeamCaptainResponse { team { captain { id } can(action: ADD_PLAYER) } }");

            assertThat(answer.get("team")).hasToString("{captain={id=%s}, can=false}".formatted(memberOnReds));
            assertThat(answer(captain, addName(reds, "Sam", UUID.randomUUID()))).isEqualTo(REFUSED);
            assertThat(answer(member, addName(reds, "Sam", UUID.randomUUID()))).isEqualTo(ADDED);
        }

        @Test
        void whoLosesIt_getsTheOpenGameAnew() {
            String gameId = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            try (GameEventFeed feed = GameEventFeed.listening(authenticatedWsTester(CAPTAIN_SUB), gameId, "")) {
                assertThat(answer(admin, makeCaptain(memberOnReds))).isEqualTo(CAPTAIN_SET);
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);

                assertThat(answer(admin, makeCaptain(captainOnReds))).isEqualTo(CAPTAIN_SET);
                assertThat(answer(admin, remove(captainOnReds))).isEqualTo(REMOVED);
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            }
        }

        @Test
        void whoseTeamIsArchived_getsTheOpenGameAnew() {
            String gameId = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");

            try (GameEventFeed feed = GameEventFeed.listening(authenticatedWsTester(CAPTAIN_SUB), gameId, "")) {
                assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(reds)))
                        .isEqualTo("ArchivedLeagueTeamResponse");
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            }
        }

        @Test
        void isToldThatTheyMayCorrectANameOnTheOwnTeamOnly() {
            leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));
            leagues.addPlayerToTeam(blues, leagues.addTypedName(leagueId, "Kim"));

            assertThat(mayCorrect(captain, reds, "Sam")).isTrue();
            assertThat(mayCorrect(captain, blues, "Kim")).isFalse();
            assertThat(mayCorrect(member, reds, "Sam")).isFalse();
        }
    }

    @Nested
    class EndingACaptaincy {

        @Test
        void theCaptainStepsDown_andStaysOnTheTeam() {
            String gameId = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            assertThat(playerActions(captain, reds, captainOnReds)).contains("END_CAPTAINCY");

            try (GameEventFeed feed = GameEventFeed.listening(authenticatedWsTester(CAPTAIN_SUB), gameId, "")) {
                assertThat(mutation(
                                        captain,
                                        endCaptaincy(captainOnReds),
                                        "... on EndLeagueTeamCaptaincyResponse { team { captain { id } can(action: ADD_PLAYER) } }")
                                .get("team"))
                        .hasToString("{captain=null, can=false}");
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            }

            assertThat(playersOf(reds)).extracting(player -> player.get("id")).containsExactly(captainOnReds);
            assertThat(answer(captain, addName(reds, "Sam", UUID.randomUUID()))).isEqualTo(REFUSED);
            assertThat(playerActions(captain, reds, captainOnReds)).containsExactly("REMOVE");
            assertThat(answer(captain, endCaptaincy(captainOnReds)))
                    .as("already so")
                    .isEqualTo(CAPTAINCY_ENDED);
        }

        @Test
        void anOrganizerDoesItToo_andNobodyElse() {
            leagues.addPlayerToTeam(reds, memberIdOf(member));
            for (Account other : List.of(member, otherCaptain, stranger)) {
                assertThat(playerActions(other, reds, captainOnReds)).doesNotContain("END_CAPTAINCY");
                assertThat(answer(other, endCaptaincy(captainOnReds))).isEqualTo(REFUSED);
            }
            assertThat(captainOf(reds)).isEqualTo(captainOnReds);

            assertThat(playerActions(admin, reds, captainOnReds)).contains("END_CAPTAINCY");
            assertThat(answer(admin, endCaptaincy(captainOnReds))).isEqualTo(CAPTAINCY_ENDED);
            assertThat(captainOf(reds)).isNull();
        }

        @Test
        void steppingDownBesideBeingRemoved_leavesNoCaptain_inEitherOrder() throws Exception {
            assertThat(inQueueOrder(
                            () -> answer(captain, endCaptaincy(captainOnReds)),
                            () -> answer(admin, remove(captainOnReds))))
                    .containsExactly(CAPTAINCY_ENDED, REMOVED);
            assertThat(playersOf(reds)).isEmpty();

            String onBlues = captainOf(blues);
            assertThat(inQueueOrder(
                            () -> answer(admin, remove(onBlues)), () -> answer(otherCaptain, endCaptaincy(onBlues))))
                    .containsExactly(REMOVED, REFUSED);
            assertThat(playersOf(blues)).isEmpty();
        }

        @Test
        void steppingDownBesideANewCaptain_leavesTheNewOne() throws Exception {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            assertThat(inQueueOrder(
                            () -> answer(admin, makeCaptain(memberOnReds)),
                            () -> answer(captain, endCaptaincy(captainOnReds))))
                    .containsExactly(CAPTAIN_SET, CAPTAINCY_ENDED);
            assertThat(captainOf(reds)).isEqualTo(memberOnReds);
        }

        @Test
        void endingAllOfSomebody_leavesThemOnEveryTeam_alsoInAnArchivedLeagueAndUnderATakenName() {
            String elsewhere = leagues.createLeague(null, "Closed", "PUBLIC");
            leagues.addMember(elsewhere, captain.tester(), captain.id());
            String greens = leagues.createTeam(leagues.createSeason(elsewhere), "Greens");
            leagues.makeCaptain(leagues.addPlayerToTeam(greens, leagues.memberId(elsewhere, captain.id())));
            MemberTestFixtures.does(admin.tester(), "archiveLeague(leagueId: %s)".formatted(elsewhere));
            String whites = leagues.createTeam(seasonId, "Whites");
            leagues.addPlayerToTeam(whites, leagues.addTypedName(leagueId, "Sam"));
            jdbcTemplate.update("update person set user_id = ? where name = 'Sam'", captain.id());
            jdbcTemplate.update("update league_team_player set captain = true where team_id = ?", Long.valueOf(whites));

            playerService.endCaptaincies(jdbcTemplate.queryForObject(
                    "select id from person where user_id = ? and source is null", Long.class, captain.id()));

            assertThat(jdbcTemplate.queryForList(
                            "select p.captain from league_team_player p join person q on q.id = p.person_id"
                                    + " where q.user_id = ? and p.ended_at is null",
                            Boolean.class,
                            captain.id()))
                    .containsExactly(false, false, false);
            assertThat(captainOf(blues)).isNotNull();
        }
    }

    @Test
    void anArchivedTeam_keepsItsPlayers_andTakesNobody() {
        leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
        assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(blues)))
                .isEqualTo("ArchivedLeagueTeamResponse");

        assertThat(answer(admin, move(captainOnReds, blues))).isEqualTo(REFUSED);
        assertThat(captainOf(reds)).isEqualTo(captainOnReds);

        assertThat(teamActions(admin, blues)).isEmpty();
        assertThat(playerActions(admin, blues, captainOf(blues))).isEmpty();
        assertThat(answer(admin, remove(captainOf(blues)))).isEqualTo(REFUSED);
    }

    @Nested
    class AnOrganizer {

        @Test
        void mayDoEverything_andThePageIsToldSo() {
            String sam = leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));

            assertThat(teamActions(admin, reds)).contains("UPDATE", "DELETE", "ADD_PLAYER");
            assertThat(playerActions(admin, reds, sam)).containsExactlyInAnyOrder("REMOVE", "MOVE");
            assertThat(playerActions(admin, reds, captainOnReds))
                    .containsExactlyInAnyOrder("REMOVE", "MOVE", "END_CAPTAINCY");
        }

        @Test
        void movesSomebodyToAnotherTeam_andTheirCaptaincyStaysBehind() {
            assertThat(answer(admin, move(captainOnReds, blues))).isEqualTo(MOVED);

            assertThat(playersOf(reds)).isEmpty();
            assertThat(captainOf(reds)).isNull();
            assertThat(playersOf(blues))
                    .extracting(player -> player.get("captain"))
                    .containsExactly(true, false);
            assertThat(endReasonOf(captainOnReds)).isEqualTo("REMOVED");
        }

        @Test
        void movesSomebodyWhoIsOnBothTeams_toTheOne() {
            leagues.addPlayerToTeam(blues, memberIdOf(captain));

            assertThat(answer(admin, move(captainOnReds, blues))).isEqualTo(MOVED);
            assertThat(playersOf(reds)).isEmpty();
            assertThat(playersOf(blues)).hasSize(2);
        }

        @Test
        void movesNobodyIntoAnotherSeason_norOffATeamTheyLeft() {
            String greens = leagues.createTeam(leagues.createSeason(leagueId, "Autumn"), "Greens");

            assertThat(answer(admin, move(captainOnReds, greens))).isEqualTo(REFUSED);
            assertThat(playersOf(reds)).hasSize(1);

            leagues.removeTeamPlayer(captainOnReds);
            assertThat(answer(admin, move(captainOnReds, blues))).isEqualTo(REFUSED);
        }
    }

    @Nested
    class SomebodyOnTheTeam {

        @Test
        void leavesIt_andStaysInTheLeague() {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            assertThat(playerActions(member, reds, memberOnReds)).containsExactly("REMOVE");
            assertThat(playerActions(member, reds, captainOnReds)).isEmpty();
            assertThat(answer(member, remove(captainOnReds))).isEqualTo(REFUSED);
            assertThat(answer(member, makeCaptain(memberOnReds))).isEqualTo(REFUSED);
            assertThat(answer(member, remove(memberOnReds))).isEqualTo(REMOVED);

            assertThat(endReasonOf(memberOnReds)).isNull();
            assertThat(memberIdOf(member)).isNotNull();
            assertThat(answer(member, remove(memberOnReds))).isEqualTo(REFUSED);
        }

        @Test
        void takesTheCaptaincyAlong_howeverTheyGo() {
            assertThat(answer(captain, remove(captainOnReds))).isEqualTo(REMOVED);
            assertThat(captainOf(reds)).isNull();

            leagues.removeMember(leagueId, otherCaptain.id());
            assertThat(captainOf(blues)).isNull();
            assertThat(playersOf(blues)).isEmpty();
        }

        @Test
        void whoIsTakenOffIt_getsTheOpenGameAnew() {
            String gameId = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            try (GameEventFeed feed = GameEventFeed.listening(authenticatedWsTester("team-member"), gameId, "")) {
                assertThat(answer(admin, remove(memberOnReds))).isEqualTo(REMOVED);
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);

                leagues.addPlayerToTeam(reds, memberIdOf(member));
                assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(reds)))
                        .isEqualTo("ArchivedLeagueTeamResponse");
                assertThat(feed.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            }
        }

        @Test
        void whoComesBack_isAPlayerLikeAnyOther() {
            leagues.removeTeamPlayer(captainOnReds);

            String again = leagues.addPlayerToTeam(reds, memberIdOf(captain));

            assertThat(again).isNotEqualTo(captainOnReds);
            assertThat(captainOf(reds)).isNull();
        }
    }

    @Nested
    class Adding {

        @Test
        void somebodyWhoIsOnTheTeam_answersWithTheirPlace() {
            assertThat(leagues.addPlayerToTeam(reds, memberIdOf(captain))).isEqualTo(captainOnReds);
        }

        @Test
        void aNameAgainWithTheSameRequest_isTheSamePlayer_untilTheyAreOffTheTeam() {
            String call = addName(reds, "Sam", UUID.randomUUID());
            assertThat(answer(admin, call)).isEqualTo(ADDED);
            assertThat(answer(admin, call)).isEqualTo(ADDED);
            assertThat(playersOf(reds)).hasSize(2);

            leagues.removeTeamPlayer((String) playersOf(reds).getLast().get("id"));
            assertThat(answer(admin, call)).isEqualTo(REFUSED);
            assertThat(playersOf(reds)).hasSize(1);
        }

        @Test
        void aNameNeedsLetters() {
            assertThat(answer(admin, addName(reds, "  ", UUID.randomUUID()))).isEqualTo("InputError");
        }

        @Test
        void aMemberOfAnotherLeague_orOneWhoIsOut_isRefused() {
            String elsewhere = leagues.addTypedName(leagues.createLeague(null, "Other", "PUBLIC"), "Kim");
            String out = memberIdOf(member);
            leagues.removeMember(leagueId, member.id());

            assertThat(answer(admin, addMember(reds, elsewhere))).isEqualTo(REFUSED);
            assertThat(answer(admin, addMember(reds, out))).isEqualTo(REFUSED);
        }

        @Test
        void aTypedName_isNoCaptain() {
            String sam = leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));

            assertThat(answer(admin, makeCaptain(sam))).isEqualTo(REFUSED);
            assertThat(captainOf(reds)).isEqualTo(captainOnReds);
        }
    }

    @Nested
    class AtTheSameTime {

        @Test
        void twoCaptainsAddTheSamePerson_oneHasThem() throws Exception {
            String memberId = memberIdOf(member);

            assertThat(inQueueOrder(
                            () -> answer(captain, addMember(reds, memberId)),
                            () -> answer(otherCaptain, addMember(blues, memberId))))
                    .containsExactly(ADDED, REFUSED);
            assertThat(playersOf(blues)).hasSize(1);
        }

        @Test
        void twoPeopleAddTheSamePersonToOneTeam_theyAreOnItOnce() throws Exception {
            String memberId = memberIdOf(member);

            assertThat(inQueueOrder(
                            () -> answer(captain, addMember(reds, memberId)),
                            () -> answer(admin, addMember(reds, memberId))))
                    .containsExactly(ADDED, ADDED);
            assertThat(playersOf(reds)).hasSize(2);
        }

        @Test
        void twoPeopleAreMadeCaptain_theLaterOneIs() throws Exception {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));
            String adminOnReds = leagues.addPlayerToTeam(reds, memberIdOf(admin));

            assertThat(inQueueOrder(
                            () -> answer(admin, makeCaptain(memberOnReds)),
                            () -> answer(admin, makeCaptain(adminOnReds))))
                    .containsExactly(CAPTAIN_SET, CAPTAIN_SET);
            assertThat(captainOf(reds)).isEqualTo(adminOnReds);
        }
    }

    @Test
    void aSeasonThatIsOver_keepsItsTeams() {
        String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));
        MemberTestFixtures.does(
                admin.tester(), "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));

        assertThat(teamActions(admin, reds)).isEmpty();
        assertThat(playerActions(admin, reds, memberOnReds)).isEmpty();
        assertThat(playerActions(member, reds, memberOnReds)).isEmpty();
        for (String call : List.of(
                LeagueTestFixtures.createTeamCall(seasonId, "Greens", UUID.randomUUID()),
                "updateLeagueTeam(input: { teamId: %s, name: \"Whites\" })".formatted(reds),
                "deleteLeagueTeam(teamId: %s)".formatted(reds),
                addName(reds, "Sam", UUID.randomUUID()),
                makeCaptain(memberOnReds),
                endCaptaincy(captainOnReds),
                move(memberOnReds, blues),
                remove(memberOnReds))) {
            assertThat(answer(admin, call)).as(call).isEqualTo(REFUSED);
        }
        assertThat(playersOf(reds)).hasSize(2);
    }

    @Test
    void aTeamMadeAgainWithTheSameRequest_isTheSameTeam() {
        String call = LeagueTestFixtures.createTeamCall(seasonId, "Greens", UUID.randomUUID());

        assertThat(answer(admin, call)).isEqualTo("CreateLeagueTeamResponse");
        assertThat(answer(admin, call)).isEqualTo("CreateLeagueTeamResponse");

        assertThat(jdbcTemplate.queryForObject("select count(*) from league_team where name = 'Greens'", Integer.class))
                .isOne();
    }

    @Test
    void everybodyReadsThePlayersOfAPublicLeague_butOnlyMembersTheirMembership() {
        leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));

        assertThat(namesAndMembers(member.tester()))
                .allSatisfy(player -> assertThat(player.get("member")).isNotNull());
        for (GraphQlTester outsider : List.of(stranger.tester(), graphQlTester)) {
            assertThat(namesAndMembers(outsider))
                    .hasSize(2)
                    .allSatisfy(player -> assertThat(player.get("member")).isNull())
                    .last()
                    .extracting("person")
                    .hasToString("{name=Sam}");
        }
        assertThat(teamActions(stranger, reds)).isEmpty();
    }

    @Test
    void aSeasonsTeamsWithTheirPlayers_costTheSame_howeverManyThereAre() {
        allTeamsWithTheirPlayers();
        long small = preparedStatements(this::allTeamsWithTheirPlayers).count();

        for (String team : List.of("Greens", "Whites")) {
            String teamId = leagues.createTeam(seasonId, team);
            leagues.makeCaptain(leagues.addPlayerToTeam(teamId, memberIdOf(member)));
            leagues.addPlayerToTeam(teamId, leagues.addTypedName(leagueId, team + " fan"));
        }

        Statements large = preparedStatements(this::allTeamsWithTheirPlayers);
        assertThat(large.count()).as("%s", large).isEqualTo(small);
    }

    private void allTeamsWithTheirPlayers() {
        admin.tester()
                .document("""
                        { league(idOrSlug: %s) { teams(seasonId: %s, first: 20) { edges { node {
                          can(action: ADD_PLAYER)
                          canMove: can(action: MOVE)
                          canDelete: can(action: DELETE)
                          captain { id }
                          players { person { name user { id } } member { id } can(action: MOVE) }
                        } } } } }
                        """.formatted(leagueId, seasonId))
                .execute()
                .path("league.teams.edges")
                .hasValue();
    }

    private List<String> inQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String memberIdOf(Account account) {
        return leagues.memberId(leagueId, account.id());
    }

    private String placeOf(String teamId, Account account) {
        return leagues.addPlayerToTeam(teamId, memberIdOf(account));
    }

    private String memberIdOnTeam(String teamId, String name) {
        return admin.tester()
                .document("{ league(idOrSlug: %s) { team(id: %s) { players { person { name } member { id } } } } }"
                        .formatted(leagueId, teamId))
                .execute()
                .path("league.team.players[?(@.person.name == '%s')].member.id".formatted(name))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private boolean mayCorrect(Account viewer, String teamId, String name) {
        return viewer.tester()
                .document(
                        "{ league(idOrSlug: %s) { team(id: %s) { players { person { name } member { can(action: UPDATE) } } } } }"
                                .formatted(leagueId, teamId))
                .execute()
                .path("league.team.players[?(@.person.name == '%s')].member.can".formatted(name))
                .entityList(Boolean.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private static String addMember(String teamId, String memberId) {
        return LeagueTestFixtures.addTeamPlayerCall(teamId, "memberId: %s".formatted(memberId), UUID.randomUUID());
    }

    private static String addName(String teamId, String name, UUID requestId) {
        return LeagueTestFixtures.addTeamPlayerCall(teamId, "name: \"%s\"".formatted(name), requestId);
    }

    private static String remove(String teamPlayerId) {
        return "removeTeamPlayer(teamPlayerId: %s)".formatted(teamPlayerId);
    }

    private static String move(String teamPlayerId, String teamId) {
        return "moveTeamPlayer(teamPlayerId: %s, teamId: %s)".formatted(teamPlayerId, teamId);
    }

    private static String endCaptaincy(String teamPlayerId) {
        return "endLeagueTeamCaptaincy(teamPlayerId: %s)".formatted(teamPlayerId);
    }

    private static String makeCaptain(String teamPlayerId) {
        return "setLeagueTeamCaptain(teamPlayerId: %s)".formatted(teamPlayerId);
    }

    private List<Map<String, Object>> namesAndMembers(GraphQlTester viewer) {
        return viewer.document("{ league(idOrSlug: %s) { team(id: %s) { players { person { name } member { id } } } } }"
                        .formatted(leagueId, reds))
                .execute()
                .path("league.team.players")
                .entityList(MAP)
                .get();
    }

    private List<Map<String, Object>> playersOf(String teamId) {
        return admin.tester()
                .document("{ league(idOrSlug: %s) { team(id: %s) { players { id captain person { name } } } } }"
                        .formatted(leagueId, teamId))
                .execute()
                .path("league.team.players")
                .entityList(MAP)
                .get();
    }

    private String captainOf(String teamId) {
        Map<String, Object> team = admin.tester()
                .document("{ league(idOrSlug: %s) { team(id: %s) { captain { id } } } }".formatted(leagueId, teamId))
                .execute()
                .path("league.team")
                .entity(MAP)
                .get();
        return team.get("captain") == null ? null : (String) ((Map<?, ?>) team.get("captain")).get("id");
    }

    private String endReasonOf(String teamPlayerId) {
        return jdbcTemplate.queryForObject(
                "select end_reason from league_team_player where id = ? and ended_at is not null",
                String.class,
                Long.valueOf(teamPlayerId));
    }

    private Set<String> teamActions(Account viewer, String teamId) {
        return allowed(viewer.tester()
                .document("""
                        { league(idOrSlug: %s) { team(id: %s) {
                          UPDATE: can(action: UPDATE)
                          DELETE: can(action: DELETE)
                          ADD_PLAYER: can(action: ADD_PLAYER)
                        } } }
                        """.formatted(leagueId, teamId))
                .execute()
                .path("league.team")
                .entity(MAP)
                .get());
    }

    private Set<String> playerActions(Account viewer, String teamId, String teamPlayerId) {
        return allowed(viewer.tester()
                .document("""
                        { league(idOrSlug: %s) { team(id: %s) { players {
                          id
                          REMOVE: can(action: REMOVE)
                          MOVE: can(action: MOVE)
                          MAKE_CAPTAIN: can(action: MAKE_CAPTAIN)
                          END_CAPTAINCY: can(action: END_CAPTAINCY)
                        } } } }
                        """.formatted(leagueId, teamId))
                .execute()
                .path("league.team.players[?(@.id == '%s')]".formatted(teamPlayerId))
                .entityList(MAP)
                .hasSize(1)
                .get()
                .getFirst());
    }

    private static Set<String> allowed(Map<String, Object> answers) {
        return answers.entrySet().stream()
                .filter(answer -> Boolean.TRUE.equals(answer.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }
}
