package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.job.StandingRsvpMaterializationJob;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * End-to-end persona journeys (PR 13 §6): a league admin and a casual group organizer each run
 * their season / week through the GraphQL API, and a participant's private iCal feed is checked
 * at every step that changes what their calendar should show.
 */
class LeaguePersonaJourneyIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final DateTimeFormatter ICAL_UTC =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    @Autowired
    private GameSeriesService gameSeriesService;

    @Autowired
    private StandingRsvpService standingRsvpService;

    @Test
    void rick_runsALeagueAcrossTwoSeasons_andThePlayersCalendarFollows() {
        HttpGraphQlTester rick = provisionedTester("journey-rick");
        HttpGraphQlTester player = provisionedTester("journey-player");
        Long playerId = getCurrentUserId(player);
        HttpGraphQlTester stranger = provisionedTester("journey-stranger");

        // Org → UNLISTED league → season 1 with two teams.
        var org = rick.document("""
                        mutation { createOrganization(input: { name: "Rick Rec" }) {
                          ... on CreateOrganizationResponse { organization { id slug } }
                        } }
                        """).execute();
        String orgId = org.path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        String orgSlug = org.path("createOrganization.organization.slug")
                .entity(String.class)
                .get();
        var league = rick.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "Rick Hoops",
                          sportType: BASKETBALL, visibility: UNLISTED, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id slug } }
                        } }
                        """.formatted(orgId)).execute();
        String leagueId =
                league.path("createLeague.league.id").entity(String.class).get();
        String leagueSlug =
                league.path("createLeague.league.slug").entity(String.class).get();
        String feedPath = "/ical/league/" + orgSlug + "/" + leagueSlug + ".ics?token=";
        String season1 = createSeason(rick, leagueId, "Spring");
        String reds1 = createTeam(rick, season1, "Reds");
        createTeam(rick, season1, "Blues");

        // The player joins through a real league invitation and is rostered on the Reds.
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

        // Season 2 seeded from season 1.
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

        // A game in two days: the player's feed shows it, and the copied roster came along.
        Instant firstStart = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        String gameId = scheduleGame(rick, leagueId, season2, reds2, blues2, firstStart);
        String gameUid = gameUid(gameId);
        String playerToken = icalToken(player);
        assertThat(vevent(http("GET", feedPath + playerToken).body(), gameUid))
                .contains("\r\nSUMMARY:Reds vs Blues — Basketball\r\n")
                .contains("\r\nDTSTART:" + ICAL_UTC.format(firstStart) + "\r\n")
                .contains("\r\nSTATUS:CONFIRMED\r\n");
        Map<String, Map<String, Object>> teamInstances = teamInstancesByName(rick, gameId);
        assertThat(teamInstances.get("Reds").get("roster")).isEqualTo(List.of(Map.of("id", playerId.toString())));

        // Reschedule: the same UID moves.
        Instant movedStart = firstStart.plus(1, ChronoUnit.DAYS);
        rick.document("""
                        mutation { rescheduleGame(input: { gameId: "%s", newStartDate: "%s" }) { __typename } }
                        """.formatted(gameId, movedStart))
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("RescheduleGameResponse");
        String afterMove = http("GET", feedPath + playerToken).body();
        assertThat(afterMove).containsOnlyOnce("\r\nUID:" + gameUid + "\r\n");
        assertThat(vevent(afterMove, gameUid))
                .contains("\r\nDTSTART:" + ICAL_UTC.format(movedStart) + "\r\n")
                .doesNotContain(ICAL_UTC.format(firstStart));

        // Result: the admin reports and self-confirms; season 2's standings count it.
        rick.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 72 },
                            { teamInstanceId: "%s", value: 65 }
                          ] } }
                        }) { __typename } }
                        """.formatted(
                                gameId,
                                teamInstances.get("Reds").get("id"),
                                teamInstances.get("Blues").get("id")))
                .execute()
                .path("reportGameResultWithScore.__typename")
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

        // A cancelled game stays on the calendar, marked cancelled.
        String cancelledId = scheduleGame(rick, leagueId, season2, reds2, blues2, firstStart.plus(2, ChronoUnit.DAYS));
        rick.document("""
                        mutation { cancelGame(input: { gameId: "%s" }) { __typename } }
                        """.formatted(cancelledId))
                .execute()
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse");
        String cancelledUid = gameUid(cancelledId);
        assertThat(vevent(http("GET", feedPath + playerToken).body(), cancelledUid))
                .contains("\r\nSTATUS:CANCELLED\r\n")
                .contains("\r\nSUMMARY:Cancelled: Reds vs Blues — Basketball\r\n");

        // Archive freezes writes, not reads: the feed is still served.
        rick.document("mutation { archiveLeague(leagueId: \"%s\") { __typename } }".formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
        String archived = http("GET", feedPath + playerToken).body();
        assertThat(vevent(archived, gameUid)).contains("\r\nSTATUS:CONFIRMED\r\n");
        assertThat(vevent(archived, cancelledUid)).contains("\r\nSTATUS:CANCELLED\r\n");

        // A stranger's token reads nothing from the UNLISTED league.
        assertThat(http("GET", feedPath + icalToken(stranger)).body()).doesNotContain("BEGIN:VEVENT");
    }

    @Test
    void maya_runsAWeeklyGroup_andAFriendsCalendarFollows() {
        HttpGraphQlTester maya = provisionedTester("journey-maya");
        HttpGraphQlTester bob = provisionedTester("journey-bob");
        Long bobId = getCurrentUserId(bob);
        HttpGraphQlTester carol = provisionedTester("journey-carol");
        Long carolId = getCurrentUserId(carol);

        // Group → two friends invited and accepted.
        var group = maya.document("""
                        mutation {
                          createGroup(input: { name: "Maya Tennis", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id slug } }
                          }
                        }
                        """).execute();
        String groupId = group.path("createGroup.group.id").entity(String.class).get();
        String groupSlug =
                group.path("createGroup.group.slug").entity(String.class).get();
        inviteAndAccept(maya, "groupId: " + groupId, bob, bobId);
        inviteAndAccept(maya, "groupId: " + groupId, carol, carolId);

        // Weekly singles from tomorrow evening.
        LocalDate next = LocalDate.now(NEW_YORK).plusDays(1);
        LocalDate following = next.plusWeeks(1);
        String seriesId = maya.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Singles", rrule: "FREQ=WEEKLY", dtstart: "%s",
                            durationMinutes: 90, sportType: TENNIS,
                            gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(
                        groupId,
                        ZonedDateTime.of(next, LocalTime.of(18, 0), NEW_YORK).toInstant()))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();

        // Bob's standing YES derives his answers; re-running the nightly sweep leaves exactly those two.
        bob.document("""
                        mutation { upsertStandingRsvp(input: { seriesId: %s, defaultStatus: YES }) { __typename } }
                        """.formatted(seriesId))
                .execute()
                .path("upsertStandingRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertStandingRsvpResponse");
        new StandingRsvpMaterializationJob(gameSeriesService, standingRsvpService).execute(null);
        assertThat(myRsvps(bob, groupId, next, following))
                .containsExactly("YES/STANDING_DERIVED", "YES/STANDING_DERIVED");

        // Carol answers YES for the next occurrence, bringing a guest.
        carol.document("""
                        mutation {
                          upsertOccurrenceRsvp(input: {
                            seriesId: %s, occurrenceDate: "%s", answer: YES, guestName: "Dana"
                          }) {
                            __typename
                            ... on UpsertOccurrenceRsvpResponse { rsvp { status guestName } }
                          }
                        }
                        """.formatted(seriesId, next))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertOccurrenceRsvpResponse")
                .path("upsertOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo("YES")
                .path("upsertOccurrenceRsvp.rsvp.guestName")
                .entity(String.class)
                .isEqualTo("Dana");

        // Maya materializes the next occurrence and skips the following one.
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
        assertThat(participantLabels(maya, gameId))
                .containsExactlyInAnyOrder("user:" + bobId, "user:" + carolId, "guest:Dana");

        // Bob's calendar: the materialized date once (series UID, game link), the skipped one
        // cancelled, and the week after still virtual (group link).
        String feedPath = "/ical/group/" + groupSlug + ".ics?token=";
        String bobToken = icalToken(bob);
        String bobFeed = http("GET", feedPath + bobToken).body();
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

        // Bob leaves the group: his next refresh is empty, Maya's is unchanged.
        maya.document("""
                        mutation { removeGroupMember(input: { groupId: %s, userId: %d }) { __typename } }
                        """.formatted(groupId, bobId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");
        assertThat(http("GET", feedPath + bobToken).body()).doesNotContain("BEGIN:VEVENT");
        assertThat(http("GET", feedPath + icalToken(maya)).body()).containsOnlyOnce("\r\nUID:" + nextUid + "\r\n");
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private String icalToken(HttpGraphQlTester tester) {
        return tester.document("query { me { icalToken } }")
                .execute()
                .path("me.icalToken")
                .entity(String.class)
                .get();
    }

    /** {@code owner} is the body of an {@code OwnerRefInput}, e.g. {@code "groupId: 3"}. */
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
        return tester.document("""
                        mutation { createSeason(input: { leagueId: %s, name: "%s" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId, name))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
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
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", startDate: "%s"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(leagueId, seasonId, homeTeamId, awayTeamId, startDate))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    /** Team instance name → {@code { id, name, roster: [{ id }] }}. */
    private Map<String, Map<String, Object>> teamInstancesByName(HttpGraphQlTester tester, String gameId) {
        List<Map<String, Object>> nodes = maps(tester.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { id name roster { id } }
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

    /** "status/source" of the viewer's RSVP per occurrence in [from, to], "-" where they have none. */
    @SuppressWarnings("unchecked")
    private List<String> myRsvps(HttpGraphQlTester tester, String groupId, LocalDate from, LocalDate to) {
        List<Map<String, Object>> occurrences = maps(tester.document("""
                        query { group(idOrSlug: "%s") { gameSeries(first: 1) { edges { node {
                          upcomingOccurrences(from: "%s", to: "%s") { myRsvp { status source } }
                        } } } } }
                        """.formatted(groupId, from, to))
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences")
                .entityList(Map.class)
                .get());
        List<String> result = new ArrayList<>();
        for (Map<String, Object> occurrence : occurrences) {
            Map<String, Object> mine = (Map<String, Object>) occurrence.get("myRsvp");
            result.add(mine == null ? "-" : mine.get("status") + "/" + mine.get("source"));
        }
        return result;
    }

    /** "user:<id>" / "guest:<name>" for every individual participant on the game. */
    @SuppressWarnings("unchecked")
    private List<String> participantLabels(HttpGraphQlTester tester, String gameId) {
        List<Map<String, Object>> nodes = maps(tester.document("""
                        query { game(id: %s) { participants(first: 20) { edges { node {
                          ... on IndividualParticipant {
                            participant { __typename ... on User { id } ... on GuestParticipant { displayName } }
                          }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node")
                .entityList(Map.class)
                .get());
        List<String> labels = new ArrayList<>();
        for (Map<String, Object> node : nodes) {
            Map<String, Object> participant = (Map<String, Object>) node.get("participant");
            labels.add(
                    "User".equals(participant.get("__typename"))
                            ? "user:" + participant.get("id")
                            : "guest:" + participant.get("displayName"));
        }
        return labels;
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

    /** The VEVENT block (BEGIN through END) carrying {@code uid}; fails when the feed has none. */
    private static String vevent(String feed, String uid) {
        int at = feed.indexOf("\r\nUID:" + uid + "\r\n");
        assertThat(at).as("VEVENT %s in feed:%n%s", uid, feed).isNotNegative();
        int begin = feed.lastIndexOf("BEGIN:VEVENT\r\n", at);
        int end = feed.indexOf("END:VEVENT\r\n", at);
        return feed.substring(begin, end + "END:VEVENT\r\n".length());
    }
}
