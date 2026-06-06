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

/**
 * Integration coverage for PR 6: LeagueTeam + LeaguePlayer roster flows, the copy-from-previous-season
 * mutation, the `LeaguePlayerFacade` takeover that auto-creates a LeaguePlayer on invitation accept,
 * and the {@code League.teams(seasonId)} cross-league visibility guard (critical #1 from PR review).
 */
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

        // Seed one team on the source season.
        createLeagueTeam(admin, sourceSeasonId, "Reds");

        // Dry-run the copy. Expect a PlannedCopyResponse; writes must not happen.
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

        // Followup: targetSeason.teams must be empty — dry run wrote no rows.
        assert countTeamsInSeason(targetSeasonId) == 0
                : "Dry-run must not persist. Target season teams found: " + countTeamsInSeason(targetSeasonId);
    }

    @Test
    void acceptInvitation_createsLeaguePlayerViaFacadeWithDisplayNameFromPlaygroundUser() {
        HttpGraphQlTester admin = authenticatedTester("lp-facade-admin");
        provisionUser(admin);
        Long organizationId = Long.parseLong(createOrganization(admin, "Facade Org"));
        Long leagueId = Long.parseLong(createLeague(admin, organizationId, "Facade League"));

        // Invitee provisions first so we can direct-add by internal userId.
        HttpGraphQlTester invitee = authenticatedTester("lp-facade-invitee", "Alice Invitee");
        provisionUser(invitee);
        Long inviteeUserId = getCurrentUserId(invitee);

        String invitationId = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d },
                          recipients: [{ userId: %d }]
                        }) {
                          ... on SendInvitationsResponse { invitations { id } }
                        } }
                        """.formatted(leagueId, inviteeUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();

        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          __typename
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse");

        // Facade should have created the LeaguePlayer row with status=ACTIVE and a displayName
        // derived from PlaygroundUser.displayName (not null, because the facade bridge threads
        // inviteeDisplayName through).
        String status = queryLeaguePlayerStatus(leagueId, inviteeUserId);
        assert "ACTIVE".equals(status) : "Expected ACTIVE LeaguePlayer after accept, got: " + status;
        String displayName = queryLeaguePlayerDisplayName(leagueId, inviteeUserId);
        assert displayName != null && !displayName.isBlank()
                : "Facade must populate LeaguePlayer.displayName, got: " + displayName;
    }

    @Test
    void reinviteAfterRemoveLeaguePlayer_flipsSameRowBackToActiveNoDuplicate() {
        HttpGraphQlTester admin = authenticatedTester("reinvite-admin");
        provisionUser(admin);
        Long organizationId = Long.parseLong(createOrganization(admin, "Reinvite Org"));
        Long leagueId = Long.parseLong(createLeague(admin, organizationId, "Reinvite League"));

        HttpGraphQlTester invitee = authenticatedTester("reinvite-invitee");
        provisionUser(invitee);
        Long inviteeUserId = getCurrentUserId(invitee);

        // Round 1: send + accept → LeaguePlayer(ACTIVE)
        String invitationId1 = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, inviteeUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) { __typename } }
                        """.formatted(invitationId1)).execute();
        Long firstPlayerId = queryLeaguePlayerId(leagueId, inviteeUserId);
        assert firstPlayerId != null : "LeaguePlayer must exist after first accept";

        // Remove the LeaguePlayer (sets status=REMOVED on the same row).
        admin.document("""
                        mutation { removeLeaguePlayer(input: { playerId: "%d" }) {
                          __typename
                          ... on RemoveLeaguePlayerResponse { player { id status } }
                        } }
                        """.formatted(firstPlayerId))
                .execute()
                .path("removeLeaguePlayer.player.status")
                .entity(String.class)
                .isEqualTo("REMOVED");

        // Round 2: re-invite + accept → facade should flip the SAME row back to ACTIVE, not insert
        // a duplicate (the DB unique index on league_id, user_id would reject a second insert
        // anyway, but this asserts the facade goes through the reactivate branch).
        String invitationId2 = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, inviteeUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) { __typename } }
                        """.formatted(invitationId2)).execute();

        Long secondPlayerId = queryLeaguePlayerId(leagueId, inviteeUserId);
        assert firstPlayerId.equals(secondPlayerId)
                : "Re-invite must flip the SAME LeaguePlayer row, got old=" + firstPlayerId + " new=" + secondPlayerId;
        String finalStatus = queryLeaguePlayerStatus(leagueId, inviteeUserId);
        assert "ACTIVE".equals(finalStatus) : "Reactivated row must be ACTIVE, got: " + finalStatus;
    }

    @Test
    void leagueTeamsFieldResolver_crossLeagueSeasonIdReturnsEmpty() {
        // Critical #1: League.teams(seasonId) must not leak teams when the seasonId belongs to a
        // different league than the source League.
        HttpGraphQlTester admin = authenticatedTester("cross-league-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Cross Org"));

        Long leagueA = Long.parseLong(createLeague(admin, orgId, "League A"));
        Long leagueB = Long.parseLong(createLeague(admin, orgId, "League B"));

        Long seasonInB = Long.parseLong(createSeason(admin, leagueB, "2026"));
        createLeagueTeam(admin, seasonInB, "B-Team"); // team owned by league B

        // Query league A for teams in league B's season — expect empty.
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

    // -------------------------------------------------------------------------
    // Helpers — GraphQL seeds
    // -------------------------------------------------------------------------

    private String createOrganization(HttpGraphQlTester tester, String name) {
        return tester.document("""
                        mutation { createOrganization(input: { name: "%s" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    private String createLeague(HttpGraphQlTester tester, Long organizationId, String name) {
        return tester.document("""
                        mutation { createLeague(input: {
                          organizationId: %d, name: "%s",
                          sportType: BASKETBALL, visibility: PUBLIC, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id } }
                        } }
                        """.formatted(organizationId, name))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
    }

    private String createSeason(HttpGraphQlTester tester, Long leagueId, String name) {
        return tester.document("""
                        mutation { createSeason(input: { leagueId: %d, name: "%s" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId, name))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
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

    // -------------------------------------------------------------------------
    // Helpers — raw SQL assertions
    // -------------------------------------------------------------------------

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

    private String queryLeaguePlayerStatus(Long leagueId, Long userId) {
        return runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("SELECT status FROM league_player WHERE league_id = ? AND user_id = ?")) {
                stmt.setLong(1, leagueId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getString(1);
                }
            }
        });
    }

    private String queryLeaguePlayerDisplayName(Long leagueId, Long userId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(
                    "SELECT display_name FROM league_player WHERE league_id = ? AND user_id = ?")) {
                stmt.setLong(1, leagueId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getString(1);
                }
            }
        });
    }

    private Long queryLeaguePlayerId(Long leagueId, Long userId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT id FROM league_player WHERE league_id = ? AND user_id = ?")) {
                stmt.setLong(1, leagueId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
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
