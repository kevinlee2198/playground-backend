package com.wilton.playground.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Shared league seeding for integration tests, all through GraphQL mutations issued by one league/org
 * admin. Extend this class with new methods rather than adding another league fixture.
 */
final class LeagueTestFixtures {

    private final HttpGraphQlTester admin;

    LeagueTestFixtures(HttpGraphQlTester admin) {
        this.admin = admin;
    }

    String createOrganization(String name) {
        return admin.document("""
                        mutation { createOrganization(input: { name: "%s" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    /** A BASKETBALL league (FIVE_ON_FIVE, 4 periods, America/New_York) with the given visibility. */
    String createLeague(String orgId, String name, String visibility) {
        return createLeague(orgId, name, visibility, "BASKETBALL", "basketball: { format: FIVE_ON_FIVE, periods: 4 }");
    }

    /**
     * A league of {@code sportType} with the given visibility; {@code gameDefaultsBranch} is the body of the
     * {@code gameDefaults} one-of, e.g. {@code tennis: { format: DOUBLES, bestOf: 3 }}.
     */
    String createLeague(String orgId, String name, String visibility, String sportType, String gameDefaultsBranch) {
        return admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "%s", sportType: %s,
                          gameDefaults: { %s },
                          visibility: %s, timezone: "America/New_York"
                        }) { ... on CreateLeagueResponse { league { id } } } }
                        """.formatted(orgId, name, sportType, gameDefaultsBranch, visibility))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
    }

    String createSeason(String leagueId) {
        return admin.document("""
                        mutation { createSeason(input: { leagueId: %s, name: "Spring" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
    }

    String createTeam(String seasonId, String name) {
        return admin.document("""
                        mutation { createLeagueTeam(input: { seasonId: "%s", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    /** Schedules a game three days out; each team's active roster is snapshotted onto its TeamInstance. */
    String scheduleGame(String leagueId, String seasonId, String homeTeamId, String awayTeamId, String visibility) {
        return scheduleGame(
                leagueId,
                seasonId,
                homeTeamId,
                awayTeamId,
                visibility,
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    /** Like the five-argument overload, but the game starts at {@code startDate}, which may be in the past. */
    String scheduleGame(
            String leagueId,
            String seasonId,
            String homeTeamId,
            String awayTeamId,
            String visibility,
            Instant startDate) {
        return admin.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s",
                          startDate: "%s", visibility: %s
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(leagueId, seasonId, homeTeamId, awayTeamId, startDate, visibility))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    /** The id of the game's TeamInstance named {@code teamName} (the snapshot of the scheduled team). */
    String teamInstanceId(String gameId, String teamName) {
        return admin.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          id ... on TeamInstance { name }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[?(@.node.name == '%s')].node.id".formatted(teamName))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    /** Invites {@code member} by user id and accepts; acceptance creates their LeaguePlayer. */
    void addMember(String leagueId, HttpGraphQlTester member, Long memberUserId) {
        String invitationId = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, memberUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    String leaguePlayerId(String leagueId, Long userId) {
        return admin.document("""
                        query { league(idOrSlug: "%s") { players(first: 50) { edges { node { id user { id } } } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.players.edges[?(@.node.user.id == '%d')].node.id".formatted(userId))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    /** Rosters {@code playerId} onto the team, then sets {@code captainUserId} as captain unless it is null. */
    void rosterAndCaptain(String teamId, String playerId, Long captainUserId) {
        admin.document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "%s", playerId: "%s" }) { __typename } }
                        """.formatted(teamId, playerId))
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("AddLeaguePlayerToTeamResponse");
        if (captainUserId == null) {
            return;
        }
        admin.document("""
                        mutation { setLeagueTeamCaptain(input: { teamId: "%s", captainUserId: "%d" }) {
                          __typename
                        } }
                        """.formatted(teamId, captainUserId))
                .execute()
                .path("setLeagueTeamCaptain.__typename")
                .entity(String.class)
                .isEqualTo("SetLeagueTeamCaptainResponse");
    }

    String createPlaceholderPlayer(String leagueId, String displayName) {
        return admin.document("""
                        mutation { createLeaguePlaceholderPlayer(input: { leagueId: "%s", displayName: "%s" }) {
                          ... on CreateLeaguePlaceholderPlayerResponse { player { id } }
                        } }
                        """.formatted(leagueId, displayName))
                .execute()
                .path("createLeaguePlaceholderPlayer.player.id")
                .entity(String.class)
                .get();
    }

    void addPlayerToTeam(String teamId, String playerId) {
        rosterAndCaptain(teamId, playerId, null);
    }

    void removePlayerFromTeam(String teamId, String playerId) {
        admin.document("""
                        mutation { removeLeaguePlayerFromTeam(input: { teamId: "%s", playerId: "%s" }) {
                          __typename
                        } }
                        """.formatted(teamId, playerId))
                .execute()
                .path("removeLeaguePlayerFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeaguePlayerFromTeamResponse");
    }

    void removeMember(String leagueId, Long userId) {
        admin.document("""
                        mutation { removeLeagueMember(input: { leagueId: "%s", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("removeLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeagueMemberResponse");
    }

    /** Promotes an existing league member to league ADMIN. */
    void promoteToAdmin(String leagueId, Long userId) {
        admin.document("""
                        mutation { promoteToLeagueAdmin(input: { leagueId: "%s", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("promoteToLeagueAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToLeagueAdminResponse");
    }

    /** Reports a BASKETBALL score as {@code reporter} and asserts the report was accepted. */
    void reportWithScore(
            HttpGraphQlTester reporter, String gameId, String homeTiId, int home, String awayTiId, int away) {
        reporter.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: %d },
                            { teamInstanceId: "%s", value: %d }
                          ] } }
                        }) { __typename } }
                        """.formatted(gameId, homeTiId, home, awayTiId, away))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    /**
     * Mints an unlimited, non-expiring invite link on the owner ({@code ownerField} is {@code leagueId} or
     * {@code groupId}) and returns its plaintext token.
     */
    String createInviteLinkToken(String ownerField, String ownerId) {
        return admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s } }) {
                          ... on CreateInviteLinkResponse { token }
                        } }
                        """.formatted(ownerField, ownerId))
                .execute()
                .path("createInviteLink.token")
                .entity(String.class)
                .get();
    }

    /** Like {@link #createInviteLinkToken(String, String)}, but the link can be redeemed {@code maxUses} times. */
    String createInviteLinkToken(String ownerField, String ownerId, int maxUses) {
        return admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s }, maxUses: %d }) {
                          ... on CreateInviteLinkResponse { token }
                        } }
                        """.formatted(ownerField, ownerId, maxUses))
                .execute()
                .path("createInviteLink.token")
                .entity(String.class)
                .get();
    }

    void addOrgAdmin(String orgId, Long userId) {
        admin.document("""
                        mutation { addOrganizationAdmin(input: {
                          organizationId: "%s", recipient: { userId: "%d" }
                        }) { __typename } }
                        """.formatted(orgId, userId))
                .execute()
                .path("addOrganizationAdmin.__typename")
                .entity(String.class)
                .isEqualTo("AddOrganizationAdminResponse");
    }
}
