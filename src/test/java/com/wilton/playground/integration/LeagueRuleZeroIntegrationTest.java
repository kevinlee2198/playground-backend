package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueRuleZeroIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;
    private String unlistedLeagueId;
    private String unlistedGameId;
    private String publicGameId;

    @BeforeEach
    void seedUnlistedAndPublicLeagues() {
        admin = provisionedTester("rule0-admin");
        member = provisionedTester("rule0-member");
        stranger = provisionedTester("rule0-stranger");
        Long memberId = getCurrentUserId(member);
        fixtures = new LeagueTestFixtures(admin);

        String orgId = fixtures.createOrganization("Metro");

        unlistedLeagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");
        String unlistedSeasonId = fixtures.createSeason(unlistedLeagueId);
        String redsId = fixtures.createTeam(unlistedSeasonId, "Reds");
        String bluesId = fixtures.createTeam(unlistedSeasonId, "Blues");
        fixtures.addMember(unlistedLeagueId, member, memberId);
        unlistedGameId = fixtures.scheduleGame(unlistedLeagueId, unlistedSeasonId, redsId, bluesId, "PUBLIC");

        String publicLeagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        String publicSeasonId = fixtures.createSeason(publicLeagueId);
        String lionsId = fixtures.createTeam(publicSeasonId, "Lions");
        String tigersId = fixtures.createTeam(publicSeasonId, "Tigers");
        publicGameId = fixtures.scheduleGame(publicLeagueId, publicSeasonId, lionsId, tigersId, "PUBLIC");
    }

    @Test
    void updateLeague_strangerOnUnlisted_getsLeagueNotFound() {
        stranger.document("""
                        mutation { updateLeague(input: { leagueId: "%s", name: "Hijacked" }) {
                          __typename
                          ... on LeagueNotFoundError { leagueId }
                        } }
                        """.formatted(unlistedLeagueId))
                .execute()
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueNotFoundError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo(unlistedLeagueId);
    }

    @Test
    void archiveLeague_strangerOnUnlisted_getsLeagueNotFound() {
        stranger.document("""
                        mutation { archiveLeague(leagueId: "%s") { __typename } }
                        """.formatted(unlistedLeagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueNotFoundError");
    }

    @Test
    void updateLeague_memberOnUnlisted_getsInsufficientLeagueRole() {
        member.document("""
                        mutation { updateLeague(input: { leagueId: "%s", name: "Renamed" }) {
                          __typename
                          ... on InsufficientLeagueRoleError { leagueId }
                        } }
                        """.formatted(unlistedLeagueId))
                .execute()
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo(unlistedLeagueId);
    }

    @Test
    void report_strangerOnUnlisted_isRefused() {
        assertReportRefused(stranger, unlistedGameId, "Reds", "Blues");
    }

    @Test
    void report_casualGame_isRefused() {
        String casualGameId = admin.document("""
                        mutation { createGame(input: { basketball: {
                          requestId: "%s", localStart: "2026-04-01T18:00", timeZone: "UTC", metadata: { format: FIVE_ON_FIVE }
                        }}) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();

        for (String team : List.of("Hawks", "Owls")) {
            admin.document("""
                            mutation { addGameParticipant(input: { teamInstance: {
                              requestId: "%s", gameId: "%s", name: "%s"
                            }}) { __typename } }
                            """.formatted(UUID.randomUUID(), casualGameId, team))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
        }

        assertReportRefused(admin, casualGameId, "Hawks", "Owls");
    }

    @Test
    void report_readerWithoutRoleOnPublic_isRefused() {
        assertReportRefused(stranger, publicGameId, "Lions", "Tigers");
    }

    @Test
    void report_memberOnNeitherRoster_privateGame_isRefused() {
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Uptown"), "Closed Games", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        fixtures.addMember(leagueId, member, getCurrentUserId(member));
        String privateGameId = fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Bears"),
                fixtures.createTeam(seasonId, "Wolves"),
                "PRIVATE");

        assertReportRefused(member, privateGameId, "Bears", "Wolves");
    }

    private void assertReportRefused(HttpGraphQlTester caller, String gameId, String homeTeam, String awayTeam) {
        String homeId = fixtures.teamInstanceId(gameId, homeTeam);
        String awayId = fixtures.teamInstanceId(gameId, awayTeam);

        caller.document("mutation { " + LeagueTestFixtures.report(gameId, homeId, 90, awayId, 80) + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError");

        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game_result where id = ?", Integer.class, Long.valueOf(gameId)))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from points_score where team_instance_id in (?, ?)",
                        Integer.class,
                        Long.valueOf(homeId),
                        Long.valueOf(awayId)))
                .isZero();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
