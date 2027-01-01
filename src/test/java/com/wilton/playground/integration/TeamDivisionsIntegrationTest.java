package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_UPDATE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class TeamDivisionsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CREATED = "CreateLeagueTeamResponse";
    private static final String UPDATED = "UpdateLeagueTeamResponse";
    private static final String COPIED = "CopyTeamsResponse";
    private static final String INPUT = "InputError";

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String spring;
    private String autumn;
    private String monday;
    private String tuesday;
    private String reds;

    @BeforeEach
    void aTeamInOneOfTwoDivisions() {
        admin = account("team-division-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        spring = leagues.createSeason(leagueId, "Spring");
        autumn = leagues.createSeason(leagueId, "Autumn");
        monday = leagues.createDivision(spring, "Monday");
        tuesday = leagues.createDivision(spring, "Tuesday");
        reds = leagues.createTeam(spring, "Reds");
        LeagueTestFixtures.putInDivision(jdbcTemplate, reds, monday);
    }

    @Nested
    class Creating {

        @Test
        void aTeamStartsInADivision_ofItsOwnSeasonOnly() {
            assertThat(answer(admin, create("Blues", monday))).isEqualTo(CREATED);
            assertThat(answer(admin, create("Greens", leagues.createDivision(autumn, "Monday"))))
                    .isEqualTo(INPUT);
            assertThat(answer(admin, create("Greens", "999999999"))).isEqualTo(INPUT);

            assertThat(teamsIn(spring)).containsExactly("Reds in Monday", "Blues in Monday");
        }

        private String create(String name, String divisionId) {
            return "createLeagueTeam(input: { requestId: \"%s\", seasonId: %s, name: \"%s\", divisionId: %s })"
                    .formatted(UUID.randomUUID(), spring, name, divisionId);
        }
    }

    @Nested
    class Moving {

        @Test
        void isAPatch_andNullTakesTheTeamOut() {
            assertThat(answer(admin, move(tuesday))).isEqualTo(UPDATED);
            assertThat(teamsIn(spring)).containsExactly("Reds in Tuesday");

            assertThat(answer(admin, rename())).isEqualTo(UPDATED);
            assertThat(teamsIn(spring)).containsExactly("Scarlets in Tuesday");

            assertThat(answer(admin, move(null))).isEqualTo(UPDATED);
            assertThat(teamsIn(spring)).containsExactly("Scarlets in none");
        }

        @Test
        void intoADivisionOfAnotherSeason_mustBeFixed() {
            assertThat(answer(admin, move(leagues.createDivision(autumn, "Monday"))))
                    .isEqualTo(INPUT);
            assertThat(teamsIn(spring)).containsExactly("Reds in Monday");
        }

        @Test
        void withAComingGame_isRefused_untilItIsCancelled() {
            String game = leagues.scheduleGame(spring, reds, leagues.createTeam(spring, "Blues"), "PUBLIC");

            assertThat(canMove(admin)).isFalse();
            assertThat(answer(admin, move(tuesday))).isEqualTo(REFUSED);
            assertThat(answer(admin, move(null))).isEqualTo(REFUSED);
            assertThat(answer(admin, move(monday))).isEqualTo(UPDATED);
            assertThat(answer(admin, rename())).isEqualTo(UPDATED);
            assertThat(teamsIn(spring)).containsExactly("Scarlets in Monday", "Blues in none");

            MemberTestFixtures.does(admin.tester(), "cancelGame(input: { gameId: %s })".formatted(game));
            assertThat(canMove(admin)).isTrue();
            assertThat(answer(admin, move(tuesday))).isEqualTo(UPDATED);
        }

        @Test
        void afterTheLastGame_keepsTheRecord() {
            String game = leagues.scheduleGame(spring, reds, leagues.createTeam(spring, "Blues"), "PUBLIC");
            MemberTestFixtures.does(
                    admin.tester(),
                    "forfeitGame(input: { gameId: %s, winnerSideId: %s })"
                            .formatted(game, leagues.sideId(game, "Reds")));

            assertThat(canMove(admin)).isTrue();
            assertThat(answer(admin, move(tuesday))).isEqualTo(UPDATED);

            assertThat(winsOf("Reds")).isOne();
        }

        @Test
        void isForOrganizers_notForTheCaptain() {
            Account captain = account("team-division-captain");
            leagues.addMember(leagueId, captain.tester(), captain.id());
            leagues.rosterAndCaptain(reds, leagues.memberId(leagueId, captain.id()), captain.id());

            assertThat(canMove(captain)).isFalse();
            assertThat(answer(captain, move(tuesday))).isEqualTo(REFUSED);
            assertThat(canMove(admin)).isTrue();
        }

        @Test
        void inASeasonThatIsOver_isRefused() {
            MemberTestFixtures.does(
                    admin.tester(), "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(spring));

            assertThat(canMove(admin)).isFalse();
            assertThat(answer(admin, move(tuesday))).isEqualTo(REFUSED);
        }

        @Test
        void whileAGameIsScheduled_waitsForIt_andIsRefused() throws Exception {
            String blues = leagues.createTeam(spring, "Blues");

            assertThat(inQueueOrder(
                            () -> leagues.scheduleGame(spring, reds, blues, "PUBLIC") == null ? "none" : "scheduled",
                            () -> answer(admin, move(tuesday))))
                    .containsExactly("scheduled", REFUSED);
            assertThat(teamsIn(spring)).containsExactly("Reds in Monday", "Blues in none");
        }

        @Test
        void aTeamRenamedMeanwhile_keepsItsNewDivision() throws Exception {
            String answer = ArchiveRaceSupport.waiterBehind(
                    transactionManager,
                    jdbcTemplate,
                    "move team " + reds,
                    () -> {
                        jdbcTemplate.queryForObject(
                                "select id from community where id = ? for no key update",
                                Long.class,
                                Long.valueOf(leagueId));
                        LeagueTestFixtures.putInDivision(jdbcTemplate, reds, tuesday);
                    },
                    LEAGUE_UPDATE,
                    () -> answer(admin, rename()));

            assertThat(answer).isEqualTo(UPDATED);
            assertThat(teamsIn(spring)).containsExactly("Scarlets in Tuesday");
        }
    }

    @Nested
    class Copying {

        @Test
        void makesTheMissingDivisionsInTheirOrder_andUsesTheOneThatDiffersInCapitalsOnly() {
            leagues.createDivision(spring, "Co-ed");
            LeagueTestFixtures.putInDivision(jdbcTemplate, leagues.createTeam(spring, "Blues"), tuesday);
            leagues.createTeam(spring, "Greens");
            leagues.createDivision(autumn, "TUESDAY");

            assertThat(answer(admin, copy())).isEqualTo(COPIED);

            assertThat(divisionsOf(autumn)).containsExactly("TUESDAY", "Monday", "Co-ed");
            assertThat(teamsIn(autumn)).containsExactly("Reds in Monday", "Blues in TUESDAY", "Greens in none");
            assertThat(jdbcTemplate.queryForObject(
                            "select count(distinct created_date) from division where season_id = ?",
                            Integer.class,
                            Long.valueOf(autumn)))
                    .isEqualTo(3);
        }

        @Test
        void aTwentyFirstDivision_refusesAll() {
            for (int number = 1; number <= 19; number++) {
                leagues.createDivision(autumn, "Division " + number);
            }
            assertThat(answer(admin, copy())).isEqualTo(REFUSED);
            assertThat(divisionsOf(autumn)).hasSize(19);
            assertThat(teamsIn(autumn)).isEmpty();

            MemberTestFixtures.does(admin.tester(), "deleteDivision(divisionId: %s)".formatted(tuesday));
            assertThat(answer(admin, copy())).isEqualTo(COPIED);
            assertThat(divisionsOf(autumn)).hasSize(20);
        }

        @Test
        void teamsThatAreThere_areLeftAsTheyAre_alsoInAnotherDivision() {
            LeagueTestFixtures.putInDivision(jdbcTemplate, leagues.createTeam(spring, "Blues"), monday);
            leagues.createTeam(autumn, "REDS");
            leagues.createTeam(autumn, "Whites");

            assertThat(answer(admin, copy())).isEqualTo(COPIED);
            List<String> all = List.of("REDS in none", "Whites in none", "Blues in Monday");
            assertThat(teamsIn(autumn)).containsExactlyElementsOf(all);

            assertThat(answer(admin, copy())).isEqualTo(COPIED);
            assertThat(teamsIn(autumn)).containsExactlyElementsOf(all);
        }

        @Test
        void aTeamThatChangedItsDivision_isNotMadeAgain() {
            assertThat(answer(admin, copy())).isEqualTo(COPIED);
            jdbcTemplate.update("update league_team set division_id = null where season_id = ?", Long.valueOf(autumn));

            assertThat(answer(admin, copy())).isEqualTo(COPIED);

            assertThat(teamsIn(autumn)).containsExactly("Reds in none");
        }

        @Test
        void twoTeamsOfOneNameInTwoDivisions_areBothCopied_andOnceWhenPressedTwice() throws Exception {
            LeagueTestFixtures.putInDivision(jdbcTemplate, leagues.createTeam(spring, "Reds"), tuesday);

            assertThat(inQueueOrder(() -> answer(admin, copy()), () -> answer(admin, copy())))
                    .containsExactly(COPIED, COPIED);

            assertThat(teamsIn(autumn)).containsExactly("Reds in Monday", "Reds in Tuesday");
            assertThat(divisionsOf(autumn)).containsExactly("Monday", "Tuesday");
        }

        private String copy() {
            return "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(spring, autumn);
        }
    }

    private List<String> inQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private String move(String divisionId) {
        return "updateLeagueTeam(input: { teamId: %s, divisionId: %s })".formatted(reds, divisionId);
    }

    private String rename() {
        return "updateLeagueTeam(input: { teamId: %s, name: \"Scarlets\" })".formatted(reds);
    }

    private boolean canMove(Account viewer) {
        return viewer.tester()
                .document("{ league(idOrSlug: %s) { team(id: %s) { can(action: MOVE) } } }".formatted(leagueId, reds))
                .execute()
                .path("league.team.can")
                .entity(Boolean.class)
                .get();
    }

    private int winsOf(String team) {
        return admin.tester()
                .document("{ league(idOrSlug: %s) { season(id: %s) { tables { rows { team { name } wins } } } } }"
                        .formatted(leagueId, spring))
                .execute()
                .path("league.season.tables[*].rows[?(@.team.name == '%s')].wins".formatted(team))
                .entityList(Integer.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private List<String> teamsIn(String seasonId) {
        return admin
                .tester()
                .document(
                        "{ league(idOrSlug: %s) { teams(seasonId: %s, first: 50) { edges { node { name division { name } } } } } }"
                                .formatted(leagueId, seasonId))
                .execute()
                .path("league.teams.edges[*].node")
                .entityList(MAP)
                .get()
                .stream()
                .map(team -> team.get("name") + " in "
                        + (team.get("division") == null ? "none" : ((Map<?, ?>) team.get("division")).get("name")))
                .toList();
    }

    private List<String> divisionsOf(String seasonId) {
        return admin.tester()
                .document("{ league(idOrSlug: %s) { season(id: %s) { divisions { name } } } }"
                        .formatted(leagueId, seasonId))
                .execute()
                .path("league.season.divisions[*].name")
                .entityList(String.class)
                .get();
    }
}
