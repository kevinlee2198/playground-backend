package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LeagueTeamsIntegrationTest extends AbstractFollowIntegrationTest {

    private Account admin;
    private Account captain;
    private Account member;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String spring;
    private String autumn;
    private String reds;
    private String blues;

    @BeforeEach
    void twoTeamsInTheFirstOfTwoSeasons() {
        admin = account("teams-admin");
        captain = account("teams-captain");
        member = account("teams-member");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        spring = leagues.createSeason(leagueId, "Spring");
        autumn = leagues.createSeason(leagueId, "Autumn");
        reds = leagues.createTeam(spring, "Reds");
        blues = leagues.createTeam(spring, "Blues");
        for (Account account : List.of(captain, member)) {
            leagues.addMember(leagueId, account.tester(), account.id());
        }
        leagues.rosterAndCaptain(reds, memberIdOf(captain), captain.id());
    }

    @Nested
    class Changing {

        @Test
        void whatIsLeftOut_staysAsItIs() {
            assertThat(teamAfter("name: \" Scarlets \", color: \"#f00\"")).isEqualTo("Scarlets #f00");
            assertThat(teamAfter("name: \"Reds\"")).isEqualTo("Reds #f00");
            assertThat(teamAfter("color: null")).isEqualTo("Reds null");
        }

        @Test
        void aTeamAlwaysHasAName() {
            assertThat(answer(admin, update("name: \" \""))).isEqualTo("InputError");
            assertThat(answer(admin, update("name: null"))).isEqualTo(REFUSED);
            assertThat(answer(admin, LeagueTestFixtures.createTeamCall(spring, " ", UUID.randomUUID())))
                    .isEqualTo("InputError");
        }
    }

    @Nested
    class Deleting {

        @Test
        void aTeamWithoutAGame_isGone_andOneWithAGame_isArchived() {
            String greens = leagues.createTeam(spring, "Greens");
            leagues.scheduleGame(spring, reds, blues, "PUBLIC");

            assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(greens)))
                    .isEqualTo("HardDeletedLeagueTeamResponse");
            assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(reds)))
                    .isEqualTo("ArchivedLeagueTeamResponse");

            assertThat(jdbcTemplate.queryForList("select name from league_team order by id", String.class))
                    .containsExactly("Reds", "Blues");
            assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(reds)))
                    .isEqualTo(REFUSED);
        }

        @Test
        void whileAScoreOfItsGamesWaits_isRefused_andPossibleOnceNoneDoes() {
            String greens = leagues.createTeam(spring, "Greens");
            String gameId = leagues.scheduleGameThatHasBegun(spring, reds, blues, "PUBLIC");
            assertThat(teamsTheAdminMayDelete()).containsExactlyInAnyOrder("Reds", "Blues", "Greens");

            change(captain, scoreOf(gameId));

            assertThat(teamsTheAdminMayDelete()).containsExactly("Greens");
            for (String team : List.of(reds, blues)) {
                assertThat(answer(admin, delete(team))).isEqualTo(REFUSED);
            }
            assertThat(answer(admin, delete(greens))).isEqualTo("HardDeletedLeagueTeamResponse");

            change(captain, LeagueTestFixtures.withdraw(gameId));
            assertThat(teamsTheAdminMayDelete()).containsExactlyInAnyOrder("Reds", "Blues");
            change(captain, scoreOf(gameId));
            change(admin, confirmed(gameId));
            assertThat(teamsTheAdminMayDelete()).containsExactlyInAnyOrder("Reds", "Blues");
            assertThat(answer(admin, delete(blues))).isEqualTo("ArchivedLeagueTeamResponse");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void atTheSameMomentAsAScore_isRefusedAfterIt_andBeforeItTheAdminsAreTold(boolean scoreFirst) throws Exception {
            leagues.rosterAndCaptain(blues, memberIdOf(member), member.id());
            String gameId = leagues.scheduleGameThatHasBegun(spring, reds, blues, "PUBLIC");
            Callable<String> send = () -> answer(captain, scoreOf(gameId));
            Callable<String> delete = () -> answer(admin, delete(blues));

            try (GameRowLockGate gate =
                    GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
                Runnable bothWaitForTheLeague = () -> {
                    gate.awaitWaiterOn("from community where id = $1 for share");
                    gate.awaitWaiterOn("from community where id = $1 for no key update");
                };
                if (scoreFirst) {
                    assertThat(gate.runInQueueOrder(send, delete, bothWaitForTheLeague))
                            .containsExactly("ReportGameResultResponse", REFUSED);
                } else {
                    assertThat(gate.runInQueueOrder(delete, send, bothWaitForTheLeague))
                            .containsExactly("ArchivedLeagueTeamResponse", "ReportGameResultResponse");
                }
            }

            awaitEventPublicationsDrained();
            assertThat(jdbcTemplate.queryForList(
                            "select user_id from notification where template = 'GAME_RESULT_REPORTED'", Long.class))
                    .containsExactly(scoreFirst ? member.id() : admin.id());
        }

        private String scoreOf(String gameId) {
            return LeagueTestFixtures.report(
                    gameId, leagues.sideId(gameId, "Reds"), 3, leagues.sideId(gameId, "Blues"), 1);
        }

        private String confirmed(String gameId) {
            return LeagueTestFixtures.confirm(
                    gameId, leagues.sideId(gameId, "Reds"), 3, leagues.sideId(gameId, "Blues"), 1);
        }

        private static String delete(String teamId) {
            return "deleteLeagueTeam(teamId: %s)".formatted(teamId);
        }

        private static void change(Account caller, String call) {
            assertThat(answer(caller, call)).endsWith("Response");
        }

        private List<String> teamsTheAdminMayDelete() {
            return admin
                    .tester()
                    .document("""
                            { league(idOrSlug: %s) { teams(seasonId: %s, first: 10) { edges { node {
                              name can(action: DELETE)
                            } } } } }
                            """.formatted(leagueId, spring))
                    .execute()
                    .path("league.teams.edges[*].node")
                    .entityList(MAP)
                    .get()
                    .stream()
                    .filter(team -> (boolean) team.get("can"))
                    .map(team -> (String) team.get("name"))
                    .toList();
        }
    }

    @Nested
    class Copying {

        @Test
        void takesThePeopleAndTheCaptain_andWhoIsMissingOnly() {
            leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            leagues.createTeam(autumn, "BLUES");

            assertThat(namesOf(copy())).containsExactly("Reds");
            assertThat(playersIn(autumn, "Reds")).containsExactly("teams-captain true", "Sam false");
            assertThat(playersIn(autumn, "BLUES")).isEmpty();
            assertThat(playersIn(spring, "Reds")).hasSize(2);

            assertThat(namesOf(copy())).isEmpty();
        }

        @Test
        void aNameThatAMemberHasTaken_isCopiedAsThatMember_andOnce() {
            String sam = leagues.addTypedName(leagueId, "Sam");
            leagues.addPlayerToTeam(blues, sam);
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            jdbcTemplate.update("update membership set ended_at = now() where id = ?", Long.valueOf(sam));
            jdbcTemplate.update("update person set user_id = ? where name = 'Sam'", member.id());

            copy();

            assertThat(playersIn(autumn, "Blues")).containsExactly("teams-member false");
        }

        @Test
        void aCaptainWhoLeftTheLeague_isNotCopied() {
            leagues.removeMember(leagueId, captain.id());

            copy();

            assertThat(playersIn(autumn, "Reds")).isEmpty();
        }

        @Test
        void isForAdmins_andWithinOneLeague() {
            String elsewhere = leagues.createSeason(leagues.createLeague(null, "Other", "PUBLIC"), "Spring");

            assertThat(answer(captain, copyCall(spring, autumn))).isEqualTo(REFUSED);
            assertThat(answer(admin, copyCall(elsewhere, autumn))).isEqualTo(REFUSED);
            assertThat(answer(admin, copyCall(spring, elsewhere))).isEqualTo(REFUSED);
            assertThat(answer(admin, copyCall(spring, autumn))).isEqualTo("CopyTeamsResponse");
        }

        @Test
        void outOfASeasonThatIsOver_isAllowed_andIntoOne_isNot() {
            complete(spring);
            assertThat(answer(admin, copyCall(spring, autumn))).isEqualTo("CopyTeamsResponse");

            complete(autumn);
            assertThat(answer(admin, copyCall(spring, autumn))).isEqualTo(REFUSED);
        }

        private void complete(String seasonId) {
            MemberTestFixtures.does(
                    admin.tester(), "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
        }
    }

    private String memberIdOf(Account account) {
        return leagues.memberId(leagueId, account.id());
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private String update(String fields) {
        return "updateLeagueTeam(input: { teamId: %s, %s })".formatted(reds, fields);
    }

    private String teamAfter(String fields) {
        Map<?, ?> team =
                (Map<?, ?>) mutation(admin, update(fields), "... on UpdateLeagueTeamResponse { team { name color } }")
                        .get("team");
        return team.get("name") + " " + team.get("color");
    }

    private static String copyCall(String fromSeasonId, String toSeasonId) {
        return "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(fromSeasonId, toSeasonId);
    }

    private Map<String, Object> copy() {
        return mutation(admin, copyCall(spring, autumn), "... on CopyTeamsResponse { teams { name } }");
    }

    private static List<Object> namesOf(Map<String, Object> copied) {
        return ((List<?>) copied.get("teams"))
                .stream().<Object>map(team -> ((Map<?, ?>) team).get("name")).toList();
    }

    private List<String> playersIn(String seasonId, String team) {
        return jdbcTemplate.queryForList("""
                        select coalesce(p.name, u.username) || ' ' || tp.captain
                        from league_team_player tp
                        join league_team t on t.id = tp.team_id
                        join person p on p.id = tp.person_id
                        left join playground_user u on u.id = p.user_id
                        where t.season_id = ? and t.name = ? and tp.ended_at is null
                        order by tp.joined_at, tp.id
                        """, String.class, Long.valueOf(seasonId), team);
    }
}
