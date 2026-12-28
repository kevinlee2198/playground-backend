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
    private String redsTi;
    private String bluesTi;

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
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        redsTi = fixtures.teamInstanceId(gameId, "Reds");
        bluesTi = fixtures.teamInstanceId(gameId, "Blues");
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
        fixtures.removePlayerFromTeam(redsId, playerId(redsCaptain));
        refreshTeamOfTheGame(redsTi);
        report(redsCaptain);
        setCaptain(redsId, redsPlayer);

        assertThat(confirm(redsPlayer)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedByASubstituteOfTheGame_thatTeamsCaptainIsRefused() {
        addToTeamOfTheGame(member, redsTi);
        report(member);

        assertThat(confirm(redsCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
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
        fixtures.promoteToAdmin(leagueId, getCurrentUserId(redsPlayer));
        report(redsPlayer);

        assertThat(confirm(redsCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(bluesCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void anAdminWhoCaptainsTheReportingTeam_confirms() {
        fixtures.promoteToAdmin(leagueId, getCurrentUserId(redsCaptain));
        report(redsCaptain);

        assertThat(confirm(redsCaptain)).isEqualTo(CONFIRMED);
    }

    @Test
    void reportedAgainByTheOtherTeam_theRuleFollowsTheLatestReport() {
        report(redsCaptain);
        report(bluesPlayer);

        assertThat(confirm(bluesCaptain)).isEqualTo(NOT_ALLOWED);
        assertThat(confirm(redsCaptain)).isEqualTo(CONFIRMED);
    }

    private void report(HttpGraphQlTester reporter) {
        fixtures.reportWithScore(reporter, gameId, redsTi, 3, bluesTi, 1);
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
        owner.document("""
                        mutation { setLeagueTeamCaptain(input: { teamId: "%s", captainUserId: "%d" }) { __typename } }
                        """.formatted(teamId, getCurrentUserId(captain)))
                .execute()
                .path("setLeagueTeamCaptain.__typename")
                .entity(String.class)
                .isEqualTo("SetLeagueTeamCaptainResponse");
    }

    private void refreshTeamOfTheGame(String teamInstanceId) {
        owner.document("""
                        mutation { refreshTeamInstanceFromTeam(input: { teamInstanceId: "%s" }) { __typename } }
                        """.formatted(teamInstanceId))
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("RefreshTeamInstanceResponse");
    }

    private void addToTeamOfTheGame(HttpGraphQlTester person, String teamInstanceId) {
        owner.document("""
                        mutation { addUserToTeamInstance(input: { teamInstanceId: "%s", userId: "%d" }) {
                          __typename
                        } }
                        """.formatted(teamInstanceId, getCurrentUserId(person)))
                .execute()
                .path("addUserToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddUserToTeamInstanceResponse");
    }

    private String playerId(HttpGraphQlTester person) {
        return fixtures.leaguePlayerId(leagueId, getCurrentUserId(person));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
