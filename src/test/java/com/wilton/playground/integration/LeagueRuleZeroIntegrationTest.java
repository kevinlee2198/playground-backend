package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    void anUnlistedLeague_isNotChangedByAStrangerOrAMember_whoGetTheSameAnswer() {
        for (HttpGraphQlTester caller : List.of(stranger, member)) {
            for (String call : List.of(
                    "updateLeague(input: { leagueId: %s, name: \"Hijacked\" })", "archiveLeague(leagueId: %s)")) {
                assertThat(typename(caller, call.formatted(unlistedLeagueId))).isEqualTo("RefusedError");
            }
        }

        assertThat(jdbcTemplate.queryForMap(
                        "select name, archived_at from community where id = ?", Long.valueOf(unlistedLeagueId)))
                .containsEntry("name", "Hidden")
                .containsEntry("archived_at", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "UNLISTED"})
    void theSeasonsOfALeague_areChangedByItsAdmin_notByAStrangerOrAMember(String visibility) {
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Uptown"), "Hoops", visibility);
        String seasonId = fixtures.createSeason(leagueId, "Spring");
        fixtures.addMember(leagueId, member, getCurrentUserId(member));
        List<String> calls = List.of(
                "createSeason(input: { requestId: \"%s\", leagueId: %s, name: \"Fall\" })"
                        .formatted(UUID.randomUUID(), leagueId),
                "updateSeason(input: { seasonId: %s, name: \"Hijacked\" })".formatted(seasonId),
                "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId),
                "deleteSeason(seasonId: %s)".formatted(seasonId));

        for (HttpGraphQlTester caller : List.of(stranger, member)) {
            for (String call : calls) {
                assertThat(typename(caller, call)).as(call).isEqualTo("RefusedError");
            }
        }

        assertThat(jdbcTemplate.queryForList(
                        "select name, status from season where league_id = ?", Long.valueOf(leagueId)))
                .containsExactly(Map.of("name", "Spring", "status", "ACTIVE"));
        for (String call : calls) {
            assertThat(typename(admin, call)).as(call).endsWith("Response");
        }
    }

    private static String typename(HttpGraphQlTester caller, String call) {
        return caller.document("mutation { answer: " + call + " { __typename } }")
                .execute()
                .path("answer.__typename")
                .entity(String.class)
                .get();
    }

    @Test
    void report_strangerOnUnlisted_isRefused() {
        assertReportRefused(stranger, unlistedGameId, "Reds", "Blues");
    }

    @Test
    void report_casualGame_isRefused() {
        String casualGameId = admin.document("""
                        mutation { createGame(input: {
                          requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } }, localStart: "2026-04-01T18:00", timeZone: "UTC"
                        }) { ... on CreateGameResponse { game { id } } } }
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
        assertThat(rosters.pointsOfTeams(Long.valueOf(homeId), Long.valueOf(awayId)))
                .isEmpty();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
