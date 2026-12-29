package com.wilton.playground.integration;

import com.wilton.playground.common.util.TimeZones;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class LeagueTestFixtures {

    private final HttpGraphQlTester admin;

    LeagueTestFixtures(HttpGraphQlTester admin) {
        this.admin = admin;
    }

    static LocalDateTime newYorkClockTime(Instant moment) {
        return TimeZones.clockTimeOf(moment, "America/New_York");
    }

    String createOrganization(String name) {
        return admin.document("""
                        mutation { createOrganization(input: { requestId: "%s", name: "%s" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(UUID.randomUUID(), name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    String createLeague(String orgId, String name, String visibility) {
        return createLeague(orgId, name, visibility, "basketball: { format: FIVE_ON_FIVE, periods: 4 }");
    }

    String createLeague(String orgId, String name, String visibility, String gameDefaults) {
        return admin.document("""
                        mutation { createLeague(input: {
                          requestId: "%s", organizationId: %s, name: "%s",
                          gameDefaults: { %s },
                          visibility: %s, timezone: "America/New_York"
                        }) { ... on CreateLeagueResponse { league { id } } } }
                        """.formatted(UUID.randomUUID(), orgId, name, gameDefaults, visibility))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
    }

    String createSeason(String leagueId) {
        return createSeason(leagueId, "Spring");
    }

    String createSeason(String leagueId, String name) {
        return admin.document("""
                        mutation { createSeason(input: { requestId: "%s", leagueId: %s, name: "%s" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(UUID.randomUUID(), leagueId, name))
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

    String scheduleGame(String leagueId, String seasonId, String homeTeamId, String awayTeamId, String visibility) {
        return scheduleGame(
                leagueId,
                seasonId,
                homeTeamId,
                awayTeamId,
                visibility,
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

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
                          localStart: "%s", visibility: %s
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(
                                leagueId, seasonId, homeTeamId, awayTeamId, newYorkClockTime(startDate), visibility))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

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

    void promoteToAdmin(String leagueId, Long userId) {
        admin.document("""
                        mutation { promoteToLeagueAdmin(input: { leagueId: "%s", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("promoteToLeagueAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToLeagueAdminResponse");
    }

    void reportWithScore(
            HttpGraphQlTester reporter, String gameId, String homeTiId, int home, String awayTiId, int away) {
        reporter.document("mutation { " + report(gameId, homeTiId, home, awayTiId, away) + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    static String report(Object gameId, Object homeTiId, int home, Object awayTiId, int away) {
        return """
                reportGameResult(input: {
                  gameId: "%s",
                  totals: [{ teamInstanceId: "%s", total: %d }, { teamInstanceId: "%s", total: %d }]
                })""".formatted(gameId, homeTiId, home, awayTiId, away);
    }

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
