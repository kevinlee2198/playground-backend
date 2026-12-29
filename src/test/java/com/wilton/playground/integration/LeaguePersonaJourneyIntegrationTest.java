package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.withUnknownGroupSlug;
import static com.wilton.playground.integration.CalendarFeedUrls.withUserId;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeaguePersonaJourneyIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final DateTimeFormatter ICAL_UTC =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    @Test
    void rick_runsALeagueAcrossTwoSeasons_andThePlayersCalendarFollows() {
        HttpGraphQlTester rick = provisionedTester("journey-rick");
        HttpGraphQlTester player = provisionedTester("journey-player");
        Long playerId = getCurrentUserId(player);
        HttpGraphQlTester stranger = provisionedTester("journey-stranger");

        LeagueTestFixtures ricksFixtures = new LeagueTestFixtures(rick);
        String orgId = ricksFixtures.createOrganization("Rick Rec");
        String leagueId = ricksFixtures.createLeague(orgId, "Rick Hoops", "UNLISTED");
        String season1 = createSeason(rick, leagueId, "Spring");
        String reds1 = createTeam(rick, season1, "Reds");
        createTeam(rick, season1, "Blues");

        inviteAndAccept(rick, "leagueId: " + leagueId, player, playerId);
        String leaguePlayerId = rick.document("""
                        query { league(idOrSlug: "%s") { players(first: 10) { edges { node { id user { id } } } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.players.edges[?(@.node.user.id == '%d')].node.id".formatted(playerId))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
        rick.document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "%s", playerId: "%s" }) { __typename } }
                        """.formatted(reds1, leaguePlayerId))
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("AddLeaguePlayerToTeamResponse");

        String season2 = createSeason(rick, leagueId, "Fall");
        List<Map<String, Object>> copied = maps(rick.document("""
                        mutation { copyTeamsFromPreviousSeason(input: {
                          sourceSeasonId: "%s", targetSeasonId: "%s"
                        }) {
                          __typename
                          ... on AppliedCopyResponse { createdTeams { id name } }
                        } }
                        """.formatted(season1, season2))
                .execute()
                .path("copyTeamsFromPreviousSeason.__typename")
                .entity(String.class)
                .isEqualTo("AppliedCopyResponse")
                .path("copyTeamsFromPreviousSeason.createdTeams")
                .entityList(Map.class)
                .get());
        assertThat(copied).extracting(team -> team.get("name")).containsExactlyInAnyOrder("Reds", "Blues");
        String reds2 = idByName(copied, "Reds");
        String blues2 = idByName(copied, "Blues");

        Instant firstStart = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        String gameId = scheduleGame(rick, leagueId, season2, reds2, blues2, firstStart);
        String gameUid = gameUid(gameId);
        String playerFeed = leagueFeedPath(player, leagueId);
        assertThat(vevent(http("GET", playerFeed).body(), gameUid))
                .contains("\r\nSUMMARY:Reds vs Blues — Basketball\r\n")
                .contains("\r\nDTSTART:" + ICAL_UTC.format(firstStart) + "\r\n")
                .contains("\r\nSTATUS:CONFIRMED\r\n");
        Map<String, Map<String, Object>> teamInstances = teamInstancesByName(rick, gameId);
        assertThat(teamInstances.get("Reds").get("roster")).isEqualTo(List.of(Map.of("id", playerId.toString())));

        Instant movedStart = firstStart.plus(1, ChronoUnit.DAYS);
        rick.document("""
                        mutation { updateGame(input: { id: "%s", localStart: "%s" }) { __typename } }
                        """.formatted(gameId, LeagueTestFixtures.newYorkClockTime(movedStart)))
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameResponse");
        String afterMove = http("GET", playerFeed).body();
        assertThat(afterMove).containsOnlyOnce("\r\nUID:" + gameUid + "\r\n");
        assertThat(vevent(afterMove, gameUid))
                .contains("\r\nDTSTART:" + ICAL_UTC.format(movedStart) + "\r\n")
                .doesNotContain(ICAL_UTC.format(firstStart));

        rick.document("""
                        mutation { reportGameResult(input: {
                          gameId: "%s",
                          totals: [{ teamInstanceId: "%s", total: 72 }, { teamInstanceId: "%s", total: 65 }]
                        }) { __typename } }
                        """.formatted(
                                gameId,
                                teamInstances.get("Reds").get("id"),
                                teamInstances.get("Blues").get("id")))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
        rick.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
        rick.document("""
                        query { league(idOrSlug: "%s") { currentSeason { id standings {
                          team { name } wins losses gamesPlayed
                        } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.id")
                .entity(String.class)
                .isEqualTo(season2)
                .path("league.currentSeason.standings")
                .entityList(Object.class)
                .hasSize(2)
                .path("league.currentSeason.standings[?(@.team.name == 'Reds')].wins")
                .entityList(Integer.class)
                .containsExactly(1)
                .path("league.currentSeason.standings[?(@.team.name == 'Blues')].losses")
                .entityList(Integer.class)
                .containsExactly(1);

        String cancelledId = scheduleGame(rick, leagueId, season2, reds2, blues2, firstStart.plus(2, ChronoUnit.DAYS));
        rick.document("""
                        mutation { cancelGame(input: { gameId: "%s" }) { __typename } }
                        """.formatted(cancelledId))
                .execute()
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse");
        String cancelledUid = gameUid(cancelledId);
        assertThat(vevent(http("GET", playerFeed).body(), cancelledUid))
                .contains("\r\nSTATUS:CANCELLED\r\n")
                .contains("\r\nSUMMARY:Cancelled: Reds vs Blues — Basketball\r\n");

        rick.document("mutation { archiveLeague(leagueId: \"%s\") { __typename } }".formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
        String archived = http("GET", playerFeed).body();
        assertThat(vevent(archived, gameUid)).contains("\r\nSTATUS:CONFIRMED\r\n");
        assertThat(vevent(archived, cancelledUid)).contains("\r\nSTATUS:CANCELLED\r\n");

        assertThat(http("GET", withUserId(playerFeed, getCurrentUserId(stranger)))
                        .body())
                .doesNotContain("BEGIN:VEVENT");
    }

    @Test
    void maya_runsAWeeklyGroup_andAFriendsCalendarFollows() {
        HttpGraphQlTester maya = provisionedTester("journey-maya");
        HttpGraphQlTester bob = provisionedTester("journey-bob");
        Long bobId = getCurrentUserId(bob);

        var group = maya.document("""
                        mutation {
                          createGroup(input: {
                            requestId: "%s", name: "Maya Tennis", timezone: "America/New_York"
                          }) {
                            ... on CreateGroupResponse { group { id slug } }
                          }
                        }
                        """.formatted(UUID.randomUUID())).execute();
        String groupId = group.path("createGroup.group.id").entity(String.class).get();
        String groupSlug =
                group.path("createGroup.group.slug").entity(String.class).get();
        inviteAndAccept(maya, "groupId: " + groupId, bob, bobId);

        LocalDate next = LocalDate.now(NEW_YORK).plusDays(1);
        LocalDate following = next.plusWeeks(1);
        String seriesId = maya.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Singles", recurrence: {}, dtstart: "%s",
                            durationMinutes: 90,
                            gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, next.atTime(18, 0)))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();

        String gameId = maya.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, next))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        maya.document("""
                        mutation { addGameSeriesSkipDate(input: { seriesId: %s, date: "%s" }) { __typename } }
                        """.formatted(seriesId, following))
                .execute()
                .path("addGameSeriesSkipDate.__typename")
                .entity(String.class)
                .isEqualTo("AddGameSeriesSkipDateResponse");

        String bobFeedPath = groupFeedPath(bob, groupId);
        String bobFeed = http("GET", bobFeedPath).body();
        String nextUid = seriesUid(seriesId, next);
        assertThat(bobFeed).containsOnlyOnce("\r\nUID:" + nextUid + "\r\n");
        assertThat(vevent(bobFeed, nextUid))
                .contains("\r\nSUMMARY:Weekly Singles — Tennis\r\n")
                .contains("\r\nSTATUS:CONFIRMED\r\n")
                .contains("\r\nURL:http://localhost:3000/game/" + gameId + "\r\n");
        assertThat(vevent(bobFeed, seriesUid(seriesId, following)))
                .contains("\r\nSTATUS:CANCELLED\r\n")
                .contains("\r\nSUMMARY:Cancelled: Weekly Singles — Tennis\r\n");
        assertThat(vevent(bobFeed, seriesUid(seriesId, following.plusWeeks(1))))
                .contains("\r\nSTATUS:CONFIRMED\r\n")
                .contains("\r\nURL:http://localhost:3000/group/" + groupSlug + "\r\n");

        maya.document("""
                        mutation { removeGroupMember(input: { groupId: %s, userId: %d }) { __typename } }
                        """.formatted(groupId, bobId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");
        assertSameAsUnknownFeed(http("GET", withUnknownGroupSlug(bobFeedPath)), http("GET", bobFeedPath));
        assertThat(http("GET", groupFeedPath(maya, groupId)).body()).containsOnlyOnce("\r\nUID:" + nextUid + "\r\n");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private void inviteAndAccept(HttpGraphQlTester inviter, String owner, HttpGraphQlTester invitee, Long inviteeId) {
        String invitationId = inviter.document("""
                        mutation { sendInvitations(input: { owner: { %s }, recipients: [{ userId: %d }] }) {
                          ... on SendInvitationsResponse { invitations { id } }
                        } }
                        """.formatted(owner, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    private String createSeason(HttpGraphQlTester tester, String leagueId, String name) {
        return new LeagueTestFixtures(tester).createSeason(leagueId, name);
    }

    private String createTeam(HttpGraphQlTester tester, String seasonId, String name) {
        return tester.document("""
                        mutation { createLeagueTeam(input: { seasonId: "%s", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    private String scheduleGame(
            HttpGraphQlTester tester,
            String leagueId,
            String seasonId,
            String homeTeamId,
            String awayTeamId,
            Instant startDate) {
        return tester.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", localStart: "%s"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(
                        leagueId, seasonId, homeTeamId, awayTeamId, LeagueTestFixtures.newYorkClockTime(startDate)))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    private Map<String, Map<String, Object>> teamInstancesByName(HttpGraphQlTester tester, String gameId) {
        List<Map<String, Object>> nodes = maps(tester.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { id name roster { ... on User { id } } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node")
                .entityList(Map.class)
                .get());
        assertThat(nodes).hasSize(2);
        return Map.of(
                (String) nodes.get(0).get("name"), nodes.get(0),
                (String) nodes.get(1).get("name"), nodes.get(1));
    }

    private static String idByName(List<Map<String, Object>> rows, String name) {
        return rows.stream()
                .filter(row -> name.equals(row.get("name")))
                .map(row -> (String) row.get("id"))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Map<String, Object>> maps(List<Map> raw) {
        return (List<Map<String, Object>>) (List<?>) raw;
    }

    private static String gameUid(String gameId) {
        return "game-" + gameId + "@sports-playground.fyi";
    }

    private static String seriesUid(String seriesId, LocalDate date) {
        return "series-" + seriesId + "-" + date + "@sports-playground.fyi";
    }

    private static String vevent(String feed, String uid) {
        int at = feed.indexOf("\r\nUID:" + uid + "\r\n");
        assertThat(at).as("VEVENT %s in feed:%n%s", uid, feed).isNotNegative();
        int begin = feed.lastIndexOf("BEGIN:VEVENT\r\n", at);
        int end = feed.indexOf("END:VEVENT\r\n", at);
        return feed.substring(begin, end + "END:VEVENT\r\n".length());
    }
}
