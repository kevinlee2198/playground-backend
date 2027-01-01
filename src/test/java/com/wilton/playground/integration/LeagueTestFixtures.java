package com.wilton.playground.integration;

import com.wilton.playground.common.util.TimeZones;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

final class LeagueTestFixtures {

    private final HttpGraphQlTester admin;

    LeagueTestFixtures(HttpGraphQlTester admin) {
        this.admin = admin;
    }

    static String reportIssue(Object gameId, String concernType, String note) {
        return reportIssue(UUID.randomUUID(), gameId, concernType, note);
    }

    static String reportIssue(UUID requestId, Object gameId, String concernType, String note) {
        return "reportGameIssue(input: { requestId: \"%s\", gameId: %s, concernType: %s, note: \"%s\" })"
                .formatted(requestId, gameId, concernType, note);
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
                          visibility: %s, timezone: "America/New_York", firstSeasonName: "Season 1"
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
        return admin.document("mutation { " + createTeamCall(seasonId, name, UUID.randomUUID())
                        + " { ... on CreateLeagueTeamResponse { team { id } } } }")
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    static String createTeamCall(String seasonId, String name, UUID requestId) {
        return "createLeagueTeam(input: { requestId: \"%s\", seasonId: \"%s\", name: \"%s\" })"
                .formatted(requestId, seasonId, name);
    }

    String createDivision(String seasonId, String name) {
        return admin.document("""
                        mutation { createDivision(input: { requestId: "%s", seasonId: "%s", name: "%s" }) {
                          ... on CreateDivisionResponse { division { id } }
                        } }
                        """.formatted(UUID.randomUUID(), seasonId, name))
                .execute()
                .path("createDivision.division.id")
                .entity(String.class)
                .get();
    }

    static void putInDivision(JdbcTemplate jdbcTemplate, String teamId, String divisionId) {
        jdbcTemplate.update(
                "update league_team set division_id = ? where id = ?", Long.valueOf(divisionId), Long.valueOf(teamId));
    }

    String scheduleGame(String seasonId, String homeTeamId, String awayTeamId, String visibility) {
        return scheduleGame(
                seasonId,
                homeTeamId,
                awayTeamId,
                visibility,
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    String scheduleGameThatHasBegun(String seasonId, String homeTeamId, String awayTeamId, String visibility) {
        return scheduleGame(
                seasonId,
                homeTeamId,
                awayTeamId,
                visibility,
                Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
    }

    String scheduleGame(String seasonId, String homeTeamId, String awayTeamId, String visibility, Instant startDate) {
        return admin.document("""
                        mutation { createScheduledGame(input: {
                          seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s",
                          localStart: "%s", visibility: %s
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(seasonId, homeTeamId, awayTeamId, newYorkClockTime(startDate), visibility))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    /** @param where the division and the place, each followed by a comma, or nothing */
    static String publishSchedule(Object seasonId, String where, List<String> rows) {
        return "publishSchedule(input: { seasonId: %s, %s games: [%s] })"
                .formatted(seasonId, where, String.join(", ", rows));
    }

    static String scheduleRow(Object homeTeamId, Object awayTeamId, LocalDateTime localStart) {
        return "{ homeTeamId: %s, awayTeamId: %s, localStart: \"%s\" }".formatted(homeTeamId, awayTeamId, localStart);
    }

    String sideId(String gameId, String teamName) {
        return admin.document(RosterQueries.ofGame(gameId, RosterQueries.TEAM_NAMES))
                .execute()
                .path("game.sides[?(@.name == '%s')].id".formatted(teamName))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    void addMember(String leagueId, HttpGraphQlTester member, Long memberUserId) {
        MemberTestFixtures.join(admin, "leagueId", leagueId, member, memberUserId);
    }

    String memberId(String leagueId, Long userId) {
        return MemberTestFixtures.memberId(admin, MemberTestFixtures.LEAGUE, leagueId, userId);
    }

    String addTypedName(String leagueId, String name) {
        return MemberTestFixtures.addTypedName(admin, "leagueId", leagueId, name);
    }

    void rosterAndCaptain(String teamId, String memberId, Long captainUserId) {
        String teamPlayerId = addPlayerToTeam(teamId, memberId);
        if (captainUserId != null) {
            makeCaptain(teamPlayerId);
        }
    }

    static String addTeamPlayerCall(String teamId, String player, UUID requestId) {
        return "addTeamPlayer(teamId: \"%s\", player: { %s }, requestId: \"%s\")".formatted(teamId, player, requestId);
    }

    String addPlayerToTeam(String teamId, String memberId) {
        String call = addTeamPlayerCall(teamId, "memberId: \"%s\"".formatted(memberId), UUID.randomUUID());
        return admin.document("mutation { " + call + " { ... on AddTeamPlayerResponse { player { id } } } }")
                .execute()
                .path("addTeamPlayer.player.id")
                .entity(String.class)
                .get();
    }

    void makeCaptain(String teamPlayerId) {
        MemberTestFixtures.does(admin, "setLeagueTeamCaptain(teamPlayerId: \"%s\")".formatted(teamPlayerId));
    }

    void removeTeamPlayer(String teamPlayerId) {
        MemberTestFixtures.does(admin, "removeTeamPlayer(teamPlayerId: \"%s\")".formatted(teamPlayerId));
    }

    void removePlayerFromTeam(String teamId, String memberId) {
        removeTeamPlayer(addPlayerToTeam(teamId, memberId));
    }

    void removeMember(String leagueId, Long userId) {
        MemberTestFixtures.does(admin, MemberTestFixtures.remove(memberId(leagueId, userId)));
    }

    void changeRole(String leagueId, Long userId, String role) {
        MemberTestFixtures.does(admin, MemberTestFixtures.changeRole(memberId(leagueId, userId), role));
    }

    void reportWithScore(
            HttpGraphQlTester reporter, String gameId, String homeSideId, int home, String awaySideId, int away) {
        reporter.document("mutation { " + report(gameId, homeSideId, home, awaySideId, away) + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    static String report(Object gameId, Object homeSideId, int home, Object awaySideId, int away) {
        return withTotals("reportGameResult", gameId, homeSideId, home, awaySideId, away);
    }

    static String confirm(Object gameId, Object homeSideId, int home, Object awaySideId, int away) {
        return withTotals("confirmGameResult", gameId, homeSideId, home, awaySideId, away);
    }

    private static String withTotals(
            String mutation, Object gameId, Object homeSideId, int home, Object awaySideId, int away) {
        return """
                %s(input: {
                  gameId: "%s",
                  totals: [{ sideId: "%s", total: %d }, { sideId: "%s", total: %d }]
                })""".formatted(mutation, gameId, homeSideId, home, awaySideId, away);
    }

    static String dispute(Object gameId) {
        return "disputeGameResult(input: { gameId: \"%s\" })".formatted(gameId);
    }

    static String withdraw(Object gameId) {
        return "withdrawGameResult(input: { gameId: \"%s\" })".formatted(gameId);
    }

    static String reopen(Object gameId) {
        return "reopenGameResult(input: { gameId: \"%s\", reason: \"Wrong score\" })".formatted(gameId);
    }

    static String forfeit(Object gameId, Object winnerSideId) {
        return "forfeitGame(input: { gameId: \"%s\", winnerSideId: %s })".formatted(gameId, winnerSideId);
    }

    String shareInviteLink(String refField, String communityId) {
        return admin.document("""
                        mutation { shareInviteLink(in: { %s: "%s" }) {
                          ... on ShareInviteLinkResponse { token }
                        } }
                        """.formatted(refField, communityId))
                .execute()
                .path("shareInviteLink.token")
                .entity(String.class)
                .get();
    }

    void addOrgAdmin(String orgId, HttpGraphQlTester person, Long userId) {
        MemberTestFixtures.join(admin, "organizationId", orgId, person, userId);
    }

    void removeOrgAdmin(String orgId, Long userId) {
        MemberTestFixtures.does(admin, MemberTestFixtures.remove(orgAdminId(orgId, userId)));
    }

    String orgAdminId(String orgId, Long userId) {
        return MemberTestFixtures.memberId(admin, MemberTestFixtures.ORGANIZATION, orgId, userId);
    }
}
