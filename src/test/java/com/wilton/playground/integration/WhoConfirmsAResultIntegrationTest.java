package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class WhoConfirmsAResultIntegrationTest extends AbstractIntegrationTest {

    private static final String CONFIRMED = "ConfirmGameResultResponse";
    private static final String NOT_ALLOWED = "InsufficientLeagueRoleError";
    private static final String REPORTER_NOT_ALLOWED = "SelfConfirmBlockedError";

    private HttpGraphQlTester owner;
    private HttpGraphQlTester redsCaptain;
    private HttpGraphQlTester redsPlayer;
    private HttpGraphQlTester bluesCaptain;
    private HttpGraphQlTester bluesPlayer;
    private HttpGraphQlTester member;
    private LeagueTestFixtures fixtures;

    private String leagueId;
    private String redsId;
    private String bluesId;
    private String gameId;
    private String redsSideId;
    private String bluesSideId;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("wc-owner");
        redsCaptain = provisionedTester("wc-reds-captain");
        redsPlayer = provisionedTester("wc-reds-player");
        bluesCaptain = provisionedTester("wc-blues-captain");
        bluesPlayer = provisionedTester("wc-blues-player");
        member = provisionedTester("wc-member");
        fixtures = new LeagueTestFixtures(owner);

        leagueId = fixtures.createLeague(fixtures.createOrganization("Confirm Org"), "Confirm League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        for (HttpGraphQlTester person :
                new HttpGraphQlTester[] {redsCaptain, redsPlayer, bluesCaptain, bluesPlayer, member}) {
            fixtures.addMember(leagueId, person, getCurrentUserId(person));
        }
        fixtures.rosterAndCaptain(redsId, playerId(redsCaptain), getCurrentUserId(redsCaptain));
        fixtures.addPlayerToTeam(redsId, playerId(redsPlayer));
        fixtures.rosterAndCaptain(bluesId, playerId(bluesCaptain), getCurrentUserId(bluesCaptain));
        fixtures.addPlayerToTeam(bluesId, playerId(bluesPlayer));
        gameId = fixtures.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
        redsSideId = fixtures.sideId(gameId, "Reds");
        bluesSideId = fixtures.sideId(gameId, "Blues");
    }

    @Test
    void reportedByACaptain_onlyTheOtherCaptainConfirms() {
        report(redsCaptain);

        assertThat(confirm(redsCaptain)).isEqualTo(REPORTER_NOT_ALLOWED);
        assertThat(confirm(redsPlayer)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesPlayer)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedByAPlayer_theirOwnCaptainIsRefused() {
        report(redsPlayer);

        assertThat(confirm(redsCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void aCaptainWhoTakesOverTheReportingTeam_isRefused_evenOnceTheReporterHasLeftIt() {
        report(redsCaptain);
        setCaptain(redsId, redsPlayer);
        fixtures.removePlayerFromTeam(redsId, playerId(redsCaptain));
        refreshTeamOfTheGame(redsSideId);

        assertThat(confirm(redsPlayer)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void aSubstituteOfTheGame_doesNotReport() {
        addToTeamOfTheGame(member, gameId, redsSideId);

        String report = LeagueTestFixtures.report(gameId, redsSideId, 3, bluesSideId, 1);
        member.document("mutation { " + report + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError");
    }

    @Test
    void reportedByAPlayerOfBothTeams_onlyAnAdminConfirms() {
        fixtures.addPlayerToTeam(bluesId, playerId(redsPlayer));
        report(redsPlayer);

        assertThat(confirm(redsCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(owner)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedByAnAdminOfNeitherTeam_eitherCaptainConfirms() {
        report(owner);

        assertThat(confirm(redsCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedByAnAdminWhoPlays_theirOwnCaptainIsRefused() {
        fixtures.changeRole(leagueId, getCurrentUserId(redsPlayer), "ADMIN");
        report(redsPlayer);

        assertThat(confirm(redsCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void anAdminWhoseTeamReported_isRefused() {
        fixtures.changeRole(leagueId, getCurrentUserId(redsCaptain), "ADMIN");
        fixtures.changeRole(leagueId, getCurrentUserId(redsPlayer), "ADMIN");
        report(redsCaptain);

        assertThat(confirm(redsCaptain)).isEqualTo(REPORTER_NOT_ALLOWED);
        assertThat(confirm(redsPlayer)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(owner)).isEqualTo(CONFIRMED);
    }

    @Test
    void anAdminOrAScorekeeperWhoReportedForTheirTeam_isRefused_evenOnceTheyHaveLeftIt() {
        for (String role : new String[] {"ADMIN", "SCOREKEEPER"}) {
            fixtures.changeRole(leagueId, getCurrentUserId(redsPlayer), role);
            fixtures.addPlayerToTeam(redsId, playerId(redsPlayer));
            report(redsPlayer);
            fixtures.removePlayerFromTeam(redsId, playerId(redsPlayer));

            assertThat(confirm(redsPlayer)).as(role).isEqualTo(REPORTER_NOT_ALLOWED);
        }
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void aScorekeeperWhoReportedAsASubstitute_isRefused() {
        fixtures.changeRole(leagueId, getCurrentUserId(member), "SCOREKEEPER");
        addToTeamOfTheGame(member, gameId, redsSideId);
        report(member);

        assertThat(confirm(member)).isEqualTo(REPORTER_NOT_ALLOWED);
        assertThat(confirm(owner)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedAgainByTheOtherTeam_theRuleFollowsTheLatestReport() {
        report(redsCaptain);
        report(bluesPlayer);

        assertThat(confirm(bluesCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(redsCaptain)).isEqualTo(CONFIRMED);
    }

    private void report(HttpGraphQlTester reporter) {
        fixtures.reportWithScore(reporter, gameId, redsSideId, 3, bluesSideId, 1);
    }

    private String confirm(HttpGraphQlTester person) {
        return person.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .get();
    }

    private void setCaptain(String teamId, HttpGraphQlTester captain) {
        fixtures.makeCaptain(fixtures.addPlayerToTeam(teamId, playerId(captain)));
    }

    private void refreshTeamOfTheGame(String sideId) {
        owner.document("mutation { %s { __typename } }".formatted(RosterMutations.refreshSide(sideId)))
                .execute()
                .path("refreshSideFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("RefreshSideResponse");
    }

    private void addToTeamOfTheGame(HttpGraphQlTester person, String gameId, String sideId) {
        owner.document("mutation { %s { __typename } }"
                        .formatted(RosterMutations.addToTeam(gameId, sideId, getCurrentUserId(person))))
                .execute()
                .path("addAthlete.__typename")
                .entity(String.class)
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
    }

    private String playerId(HttpGraphQlTester person) {
        return fixtures.memberId(leagueId, getCurrentUserId(person));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
