package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class TeamCannotPlayIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SENT = "ReportGameIssueResponse";
    private static final String NOTE = "Four of us are ill";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account admin;
    private Account organizationAdmin;
    private Account redsCaptain;
    private Account redsPlayer;
    private Account bluesCaptain;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;
    private String gameId;

    @BeforeEach
    void aComingGameOfTheRedsAndTheBlues() {
        admin = account("cannot-play-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        String organizationId = leagues.createOrganization("Cannot Play Org");
        organizationAdmin = account("cannot-play-org-admin");
        leagues.addOrgAdmin(organizationId, organizationAdmin.tester(), organizationAdmin.id());
        leagueId = leagues.createLeague(organizationId, "Cannot Play League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        redsId = leagues.createTeam(seasonId, "Reds");
        bluesId = leagues.createTeam(seasonId, "Blues");
        redsCaptain = captainOf(redsId, "cannot-play-reds-captain");
        redsPlayer = memberOfTheLeague("cannot-play-reds-player");
        leagues.addPlayerToTeam(redsId, leagues.memberId(leagueId, redsPlayer.id()));
        bluesCaptain = captainOf(bluesId, "cannot-play-blues-captain");
        gameId = leagues.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
    }

    @Nested
    class WhoMaySayIt {

        @Test
        void theCaptainsOfTheTwoTeams() {
            for (Account captain : List.of(redsCaptain, bluesCaptain)) {
                assertThat(canSayIt(captain)).isTrue();
                assertThat(mutationTypename(captain, cannotPlay())).isEqualTo(SENT);
            }
        }

        @Test
        void nobodyElse() {
            Account captainOfAnotherTeam = captainOf(leagues.createTeam(seasonId, "Greens"), "cannot-play-greens");

            for (Account person : List.of(redsPlayer, captainOfAnotherTeam, admin, organizationAdmin)) {
                assertThat(canSayIt(person)).isFalse();
                assertRefused(person, cannotPlay());
            }
            assertThat(toldWith("GAME_ISSUE_REPORTED")).isEmpty();
        }

        @Test
        void onlyBeforeTheStart_andNotOnceTheGameIsOff() {
            String begun = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
            String startedEarly = leagues.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), "startGame(input: { id: %s })".formatted(startedEarly));
            String cancelled = leagues.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
            MemberTestFixtures.does(admin.tester(), cancel(cancelled));

            for (String game : List.of(begun, startedEarly, cancelled)) {
                assertThat(canSayIt(redsCaptain, game)).isFalse();
                assertRefused(redsCaptain, cannotPlay(game));
            }
            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);
        }

        @Test
        void inAGameOfNoLeague_nobody() {
            String pickup = plannedTeams(redsCaptain, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC")
                    .gameId();

            assertThat(canSayIt(redsCaptain, pickup)).isFalse();
            assertRefused(redsCaptain, cannotPlay(pickup));
        }

        @Test
        void whenTheGameIsCancelledJustBefore_nobodyIsTold() throws Exception {
            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
                assertThat(gate.runInQueueOrder(
                                () -> mutationTypename(admin, cancel(gameId)),
                                () -> mutationTypename(redsCaptain, cannotPlay())))
                        .containsExactly("CancelGameResponse", "RefusedError");
            }

            assertThat(toldWith("GAME_ISSUE_REPORTED")).isEmpty();
        }
    }

    @Nested
    class WhoIsTold {

        @Test
        void whoeverRunsTheLeagueAndTheOtherCaptain_onceEach_andTheGameStaysAsItIs() {
            Map<Long, String> answers = answersOf(gameId);
            String call = LeagueTestFixtures.reportIssue(UUID.randomUUID(), gameId, "TEAM_CANNOT_PLAY", NOTE);

            assertThat(mutationTypename(redsCaptain, call)).isEqualTo(SENT);
            assertTold(admin, organizationAdmin, bluesCaptain);
            assertThat(mutationTypename(redsCaptain, call)).isEqualTo(SENT);
            assertTold(admin, organizationAdmin, bluesCaptain);

            for (Account told : List.of(admin, organizationAdmin, bluesCaptain)) {
                Map<String, Object> message = messageTo(told);
                assertThat(message)
                        .containsEntry("game", Map.of("id", gameId))
                        .containsEntry("concernType", "TEAM_CANNOT_PLAY")
                        .containsEntry("team", Map.of("id", redsId, "name", "Reds"))
                        .containsEntry("note", NOTE);
                assertThat(map(message.get("reporter")))
                        .containsEntry("user", Map.of("id", redsCaptain.id().toString()));
            }
            assertThat(answersOf(gameId)).isEqualTo(answers);
            assertThat(jdbcTemplate.queryForObject(
                            "SELECT game_status FROM game WHERE id = ?", String.class, Long.valueOf(gameId)))
                    .isEqualTo("SCHEDULED");
        }

        @Test
        void whenTheOtherTeamHasNoCaptain_onlyWhoeverRunsTheLeague() {
            gameId = leagues.scheduleGame(seasonId, redsId, leagues.createTeam(seasonId, "Greens"), "PUBLIC");

            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);

            assertTold(admin, organizationAdmin);
        }

        @Test
        void anAdminWhoCaptainsTheOtherTeam_once_andAnAdminWhoSentIt_never() {
            leagues.changeRole(leagueId, redsCaptain.id(), "ADMIN");
            leagues.changeRole(leagueId, bluesCaptain.id(), "ADMIN");

            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);

            assertTold(admin, organizationAdmin, bluesCaptain);
        }

        @Test
        void acrossABlock_theTeamIsNamed_butNeitherThePersonNorTheirNote() {
            block(redsCaptain, admin);
            block(bluesCaptain, redsCaptain);

            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);

            assertTold(admin, organizationAdmin, bluesCaptain);
            for (Account inABlock : List.of(admin, bluesCaptain)) {
                Map<String, Object> message = messageTo(inABlock);
                assertThat(isNameless(map(message.get("reporter")))).isTrue();
                assertThat(message)
                        .containsEntry("note", null)
                        .containsEntry("team", Map.of("id", redsId, "name", "Reds"));
            }
            assertThat(messageTo(organizationAdmin)).containsEntry("note", NOTE);
        }
    }

    @Nested
    class HowOften {

        @Test
        void threeReportsOfAnyKindADay_andARefusedOneDoesNotCount() {
            String begun = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
            assertRefused(redsCaptain, cannotPlay(begun));
            assertThat(mutationTypename(redsCaptain, LeagueTestFixtures.reportIssue(gameId, "OTHER", NOTE)))
                    .isEqualTo(SENT);
            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);
            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo(SENT);

            assertThat(mutationTypename(redsCaptain, cannotPlay())).isEqualTo("RateLimitedError");
            assertThat(mutationTypename(bluesCaptain, cannotPlay())).isEqualTo(SENT);
        }

        @Test
        void whatArrived_isSentAgainWithSuccess_afterTheThirdOfTheDay_andOnceTheGameIsOff() {
            String third = LeagueTestFixtures.reportIssue(UUID.randomUUID(), gameId, "TEAM_CANNOT_PLAY", NOTE);
            for (String call : List.of(cannotPlay(), cannotPlay(), third)) {
                assertThat(mutationTypename(redsCaptain, call)).isEqualTo(SENT);
            }
            List<Long> told = toldWith("GAME_ISSUE_REPORTED");

            assertThat(mutationTypename(redsCaptain, third)).isEqualTo(SENT);
            MemberTestFixtures.does(admin.tester(), cancel(gameId));
            assertThat(mutationTypename(redsCaptain, third)).isEqualTo(SENT);

            assertThat(toldWith("GAME_ISSUE_REPORTED")).isEqualTo(told);
        }

        @Test
        void aNoteThatIsTooLong_isNotAccepted() {
            assertThat(mutationTypename(
                            redsCaptain, LeagueTestFixtures.reportIssue(gameId, "TEAM_CANNOT_PLAY", "x".repeat(1001))))
                    .isEqualTo("InputError");
            assertThat(mutationTypename(
                            redsCaptain, LeagueTestFixtures.reportIssue(gameId, "TEAM_CANNOT_PLAY", "x".repeat(1000))))
                    .isEqualTo(SENT);
        }
    }

    private Account memberOfTheLeague(String sub) {
        Account person = account(sub);
        leagues.addMember(leagueId, person.tester(), person.id());
        return person;
    }

    private Account captainOf(String teamId, String sub) {
        Account person = memberOfTheLeague(sub);
        leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, person.id()), person.id());
        return person;
    }

    private String cannotPlay() {
        return cannotPlay(gameId);
    }

    private static String cannotPlay(String game) {
        return LeagueTestFixtures.reportIssue(game, "TEAM_CANNOT_PLAY", NOTE);
    }

    private static String cancel(String game) {
        return "cancelGame(input: { gameId: %s })".formatted(game);
    }

    private boolean canSayIt(Account person) {
        return canSayIt(person, gameId);
    }

    private static boolean canSayIt(Account person, String game) {
        return (boolean)
                field(body(person, "{ game(id: %s) { can(action: REPORT_CANNOT_PLAY) } }".formatted(game)), "game")
                        .get("can");
    }

    private void assertTold(Account... people) {
        assertThat(toldWith("GAME_ISSUE_REPORTED"))
                .containsExactlyInAnyOrder(
                        List.of(people).stream().map(Account::id).toArray(Long[]::new));
    }

    private static Map<String, Object> messageTo(Account person) {
        Map<String, Object> notifications = field(body(person, """
                        { notifications(first: 50) { edges { node {
                          __typename
                          ... on GameIssueReportedNotification {
                            game { id } reporter { name user { id } } concernType team { id name } note
                          }
                        } } } }
                        """), "notifications");
        List<Map<String, Object>> messages = listOf(notifications.get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .filter(node -> "GameIssueReportedNotification".equals(node.get("__typename")))
                .toList();
        assertThat(messages).hasSize(1);
        return messages.getFirst();
    }
}
