package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueRuleZeroIntegrationTest extends AbstractIntegrationTest {

    private static final String UNKNOWN_TEAM_INSTANCE_ID = "999999";

    @Autowired
    private EntityManagerFactory emf;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private String unlistedLeagueId;
    private String unlistedGameId;
    private String unlistedRedsInstanceId;
    private String unlistedBluesInstanceId;
    private String publicGameId;

    @BeforeEach
    void seedUnlistedAndPublicLeagues() {
        admin = provisionedTester("rule0-admin");
        member = provisionedTester("rule0-member");
        stranger = provisionedTester("rule0-stranger");
        Long memberId = getCurrentUserId(member);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);

        String orgId = fixtures.createOrganization("Metro");

        unlistedLeagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");
        String unlistedSeasonId = fixtures.createSeason(unlistedLeagueId);
        String redsId = fixtures.createTeam(unlistedSeasonId, "Reds");
        String bluesId = fixtures.createTeam(unlistedSeasonId, "Blues");
        fixtures.addMember(unlistedLeagueId, member, memberId);
        unlistedGameId = fixtures.scheduleGame(unlistedLeagueId, unlistedSeasonId, redsId, bluesId, "PUBLIC");
        unlistedRedsInstanceId = fixtures.teamInstanceId(unlistedGameId, "Reds");
        unlistedBluesInstanceId = fixtures.teamInstanceId(unlistedGameId, "Blues");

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
    void report_strangerOnUnlisted_getsGameNotFound() {
        stranger.document("""
                        mutation { reportGameResult(input: { gameId: "%s" }) {
                          __typename
                          ... on GameNotFoundError { gameId }
                        } }
                        """.formatted(unlistedGameId))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("reportGameResult.gameId")
                .entity(String.class)
                .isEqualTo(unlistedGameId);
    }

    @Test
    void report_casualGameId_getsGameNotFound() {
        String casualGameId = admin.document("""
                        mutation { createGame(input: { basketball: {
                          requestId: "%s", startDate: "2026-04-01T18:00:00Z", metadata: { format: FIVE_ON_FIVE }
                        }}) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();

        admin.document("""
                        mutation { reportGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(casualGameId))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");
    }

    @Test
    void report_readerWithoutRoleOnPublic_getsInsufficientLeagueRole() {
        stranger.document("""
                        mutation { reportGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(publicGameId))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
    }

    @Test
    void report_memberOnNeitherRoster_privateGame_getsGameNotFound() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Uptown"), "Closed Games", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        fixtures.addMember(leagueId, member, getCurrentUserId(member));
        String privateGameId = fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Bears"),
                fixtures.createTeam(seasonId, "Wolves"),
                "PRIVATE");

        member.document("""
                        mutation { reportGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(privateGameId))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");
    }

    @Test
    void reportWithScore_strangerWithForeignTeamId_getsGameNotFound() {
        reportWithScore(stranger, unlistedGameId, UNKNOWN_TEAM_INSTANCE_ID, unlistedBluesInstanceId)
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");
    }

    @Test
    void reportWithScore_readerWithoutRoleOnPublic_getsInsufficientRoleBeforeValidation() {
        reportWithScore(stranger, publicGameId, UNKNOWN_TEAM_INSTANCE_ID, "999998")
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
    }

    @Test
    void reportWithScore_deniedCaller_writesNoScore() {
        reportWithScore(stranger, unlistedGameId, unlistedRedsInstanceId, unlistedBluesInstanceId)
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");

        assertThat(queryBasketballScore(unlistedRedsInstanceId)).isZero();
        assertThat(queryBasketballScore(unlistedBluesInstanceId)).isZero();
    }

    private GraphQlTester.Response reportWithScore(
            HttpGraphQlTester caller, String gameId, String homeTeamInstanceId, String awayTeamInstanceId) {
        return caller.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 90 },
                            { teamInstanceId: "%s", value: 80 }
                          ] } }
                        }) { __typename } }
                        """.formatted(gameId, homeTeamInstanceId, awayTeamInstanceId))
                .execute();
    }

    private long queryBasketballScore(String teamInstanceId) {
        AtomicReference<Long> score = new AtomicReference<>();
        try (StatelessSession session = emf.unwrap(SessionFactory.class).openStatelessSession()) {
            session.doWork(conn -> {
                try (var stmt = conn.prepareStatement(
                        "SELECT score FROM basketball_team_metadata WHERE team_instance_id = ?")) {
                    stmt.setLong(1, Long.parseLong(teamInstanceId));
                    try (var rs = stmt.executeQuery()) {
                        score.set(rs.next() ? rs.getLong(1) : null);
                    }
                }
            });
        }
        assertThat(score.get())
                .as("basketball_team_metadata row for team instance " + teamInstanceId)
                .isNotNull();
        return score.get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
