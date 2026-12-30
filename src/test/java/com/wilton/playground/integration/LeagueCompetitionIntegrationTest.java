package com.wilton.playground.integration;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueCompetitionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void copyTeamsFromPreviousSeasonDryRun_doesNotPersist_followupSeasonTeamsQueryIsEmpty() {
        HttpGraphQlTester admin = authenticatedTester("copy-dryrun-admin");
        provisionUser(admin);
        Long organizationId = Long.parseLong(createOrganization(admin, "Copy Org"));
        Long leagueId = Long.parseLong(createLeague(admin, organizationId, "Copy League"));

        Long sourceSeasonId = Long.parseLong(createSeason(admin, leagueId, "2025"));
        Long targetSeasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));

        createLeagueTeam(admin, sourceSeasonId, "Reds");

        admin.document("""
                mutation { copyTeamsFromPreviousSeason(input: {
                  sourceSeasonId: "%d", targetSeasonId: "%d", dryRun: true, carryCaptains: true
                }) {
                  __typename
                  ... on PlannedCopyResponse { previews { sourceTeamId name } }
                } }
                """.formatted(sourceSeasonId, targetSeasonId))
                .execute()
                .path("copyTeamsFromPreviousSeason.__typename")
                .entity(String.class)
                .isEqualTo("PlannedCopyResponse")
                .path("copyTeamsFromPreviousSeason.previews")
                .entityList(Object.class)
                .hasSize(1);

        assert countTeamsInSeason(targetSeasonId) == 0
                : "Dry-run must not persist. Target season teams found: " + countTeamsInSeason(targetSeasonId);
    }

    @Test
    void leagueTeamsFieldResolver_crossLeagueSeasonIdReturnsEmpty() {
        HttpGraphQlTester admin = authenticatedTester("cross-league-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Cross Org"));

        Long leagueA = Long.parseLong(createLeague(admin, orgId, "League A"));
        Long leagueB = Long.parseLong(createLeague(admin, orgId, "League B"));

        Long seasonInB = Long.parseLong(createSeason(admin, leagueB, "2026"));
        createLeagueTeam(admin, seasonInB, "B-Team");

        admin.document("""
                        query { league(idOrSlug: "%d") {
                          teams(seasonId: "%d") { edges { node { id } } }
                        } }
                        """.formatted(leagueA, seasonInB))
                .execute()
                .path("league.teams.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    private String createOrganization(HttpGraphQlTester tester, String name) {
        return new LeagueTestFixtures(tester).createOrganization(name);
    }

    private String createLeague(HttpGraphQlTester tester, Long organizationId, String name) {
        return new LeagueTestFixtures(tester).createLeague(organizationId.toString(), name, "PUBLIC");
    }

    private String createSeason(HttpGraphQlTester tester, Long leagueId, String name) {
        return new LeagueTestFixtures(tester).createSeason(leagueId.toString(), name);
    }

    private String createLeagueTeam(HttpGraphQlTester tester, Long seasonId, String name) {
        return tester.document("""
                        mutation { createLeagueTeam(input: { seasonId: "%d", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    private long countTeamsInSeason(Long seasonId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT COUNT(*) FROM league_team WHERE season_id = ?")) {
                stmt.setLong(1, seasonId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection conn) throws SQLException;
    }

    private <T> T runInSession(SqlWork<T> work) {
        try (StatelessSession session = emf.unwrap(SessionFactory.class).openStatelessSession()) {
            AtomicReference<T> result = new AtomicReference<>();
            session.doWork(conn -> result.set(work.run(conn)));
            return result.get();
        }
    }
}
