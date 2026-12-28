package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.withUnknownGroupSlug;
import static com.wilton.playground.integration.CalendarFeedUrls.withUserId;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class IcalFeedIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final String GAME_SUMMARY = "\r\nSUMMARY:Home vs Away — Basketball\r\n";

    @Autowired
    private IcalFeedTokenCodec codec;

    @Autowired
    private UserIcalTokenService userIcalTokenService;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long adminId;
    private Long strangerId;

    @BeforeEach
    void setUpUsers() {
        admin = authenticatedTester("ical-admin");
        provisionUser(admin);
        adminId = getCurrentUserId(admin);
        member = authenticatedTester("ical-member");
        provisionUser(member);
        stranger = authenticatedTester("ical-stranger");
        provisionUser(stranger);
        strangerId = getCurrentUserId(stranger);
    }

    @Test
    void publicLeague_servedWithoutAToken() {
        TestLeague league = createLeagueWithGame("PUBLIC");

        HttpResponse<String> response = http("GET", league.feedPath());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/calendar;charset=UTF-8");
        assertThat(response.headers().firstValue("Cache-Control"))
                .hasValueSatisfying(v -> assertThat(v).contains("no-store").contains("private"));
        assertThat(response.headers().firstValue("Content-Disposition"))
                .hasValue("inline; filename=\"playground.ics\"");
        assertThat(response.body())
                .startsWith("BEGIN:VCALENDAR\r\n")
                .contains("\r\nX-WR-CALNAME:Ical League PUBLIC\r\n")
                .contains(GAME_SUMMARY)
                .endsWith("END:VCALENDAR\r\n");
        assertThat(http("HEAD", league.feedPath()).statusCode()).isEqualTo(200);

        String oldToken =
                codec.issue(adminId, OwnerType.LEAGUE, league.id(), userIcalTokenService.getOrCreateIcalToken(adminId));
        rotateIcalToken(admin);
        assertThat(http("GET", league.feedPath() + "?token=" + oldToken).body()).contains(GAME_SUMMARY);
    }

    @Test
    void leagueFeed_holdsTheLeaguesOwnGamesOfTheNextNinetyDays_inOrderOfStart() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String orgId = leagues.createOrganization("Ical Window");
        String leagueId = leagues.createLeague(orgId, "Window", "PUBLIC");
        String otherLeagueId = leagues.createLeague(orgId, "Other", "PUBLIC");
        String last = scheduleGameIn(leagues, leagueId, 89);
        String first = scheduleGameIn(leagues, leagueId, 2);
        scheduleGameIn(leagues, leagueId, 91);
        scheduleGameIn(leagues, otherLeagueId, 2);

        List<String> links = http("GET", leagueFeedPath(member, leagueId))
                .body()
                .lines()
                .filter(line -> line.startsWith("URL"))
                .toList();

        assertThat(links).hasSize(2);
        assertThat(links.getFirst().endsWith("/game/" + first)).isTrue();
        assertThat(links.getLast().endsWith("/game/" + last)).isTrue();
    }

    @Test
    void leagueFeed_saysThePlaceAndTheCourtOfItsGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String leagueId = leagues.createLeague(leagues.createOrganization("Ical Places"), "Places", "PUBLIC");
        String gameId = scheduleGameIn(leagues, leagueId, 2);
        scheduleGameIn(leagues, leagueId, 3);

        admin.document("""
                        mutation {
                          updateGame(input: {
                            id: %s, place: { own: { name: "A park", address: { city: "Test City", country: "US" } } },
                            court: "Court 3"
                          }) { __typename }
                        }
                        """.formatted(gameId))
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameResponse");

        assertThat(http("GET", leagueFeedPath(member, leagueId))
                        .body()
                        .lines()
                        .filter(line -> line.startsWith("LOCATION")))
                .containsExactly("LOCATION:A park\\, Court 3\\, Test City\\, US");
    }

    @Test
    void unlistedLeague_everyNonReaderGetsTheSameEmptyCalendar_orgAdminGetsTheGames() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        String adminPath = leagueFeedPath(admin, league.idString());

        assertThat(http("GET", adminPath).body()).contains(GAME_SUMMARY);

        HttpResponse<String> asStranger = http("GET", withUserId(adminPath, strangerId));
        HttpResponse<String> noToken = http("GET", league.feedPath());
        HttpResponse<String> unknownToken = http("GET", league.feedPath() + "?token=not-a-token");
        HttpResponse<String> rawIcalToken = http(
                "GET",
                league.feedPath() + "?token="
                        + userIcalTokenService.findIcalToken(adminId).orElseThrow());
        HttpResponse<String> unknownSlug = http("GET", adminPath.replace(league.slugSegment(), "/no-such-league.ics"));
        for (HttpResponse<String> response : List.of(asStranger, noToken, unknownToken, rawIcalToken, unknownSlug)) {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(asStranger.body()).doesNotContain("BEGIN:VEVENT");
            assertThat(response.headers().map()).containsAllEntriesOf(headersThatMustMatch(asStranger));
        }
        assertThat(asStranger.body()).contains("\r\nX-WR-CALNAME:Playground\r\n");
    }

    @Test
    void rotation_invalidatesOldPersonalUrls() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        String oldPath = leagueFeedPath(admin, league.idString());
        assertThat(http("GET", oldPath).body()).contains(GAME_SUMMARY);

        rotateIcalToken(admin);

        String asStranger = http("GET", withUserId(oldPath, strangerId)).body();
        assertThat(http("GET", oldPath).body()).isEqualTo(asStranger).doesNotContain("BEGIN:VEVENT");
        String newPath = leagueFeedPath(admin, league.idString());
        assertThat(newPath).isNotEqualTo(oldPath);
        assertThat(http("GET", newPath).body()).contains(GAME_SUMMARY);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void sixthRotationInAnHour_isRateLimited_andKeepsTheToken(CapturedOutput output) {
        for (int rotation = 0; rotation < 5; rotation++) {
            rotateIcalToken(stranger);
        }
        Optional<String> token = userIcalTokenService.findIcalToken(strangerId);

        stranger.document("mutation { rotateIcalToken { __typename ... on RateLimitedError { reference } } }")
                .execute()
                .path("rotateIcalToken.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitedError")
                .path("rotateIcalToken.reference")
                .entity(String.class)
                .satisfies(reference -> assertThat(output.getAll())
                        .containsOnlyOnce("Refused Mutation.rotateIcalToken: RateLimitedException at"
                                + " IcalTokenRateLimiter.tryConsumeOrThrow, reference " + reference));

        assertThat(token).isPresent();
        assertThat(userIcalTokenService.findIcalToken(strangerId)).isEqualTo(token);
    }

    @Test
    void groupToken_failsOnAnotherGroup_andOnALeagueFeed() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        String pathA = groupFeedPath(admin, createGroup("Ical Group A"));
        String pathB = groupFeedPath(admin, createGroup("Ical Group B"));
        assertThat(http("GET", pathA).body()).contains("\r\nX-WR-CALNAME:Ical Group A\r\n");
        assertThat(http("GET", pathB).body()).contains("\r\nX-WR-CALNAME:Ical Group B\r\n");
        String tokenA = pathA.substring(pathA.indexOf("?token="));

        HttpResponse<String> unknownSlug = http("GET", withUnknownGroupSlug(pathA));
        HttpResponse<String> onOtherGroup = http("GET", pathB.substring(0, pathB.indexOf('?')) + tokenA);
        HttpResponse<String> onLeague = http("GET", league.feedPath() + tokenA);

        assertThat(unknownSlug.statusCode()).isEqualTo(200);
        assertSameAsUnknownFeed(unknownSlug, onOtherGroup);
        assertSameAsUnknownFeed(unknownSlug, onLeague);
    }

    @Test
    void leagueToken_failsOnAnotherLeague_andOnAGroupFeed() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        TestLeague otherLeague = createLeagueWithGame("UNLISTED", " Other");
        String groupId = createGroup("Ical Group C");
        String leaguePath = leagueFeedPath(admin, league.idString());
        assertThat(http("GET", leaguePath).body()).contains(GAME_SUMMARY);
        assertThat(http("GET", leagueFeedPath(admin, otherLeague.idString())).body())
                .contains(GAME_SUMMARY);
        String leagueToken = leaguePath.substring(leaguePath.indexOf("?token="));

        HttpResponse<String> unknownSlug = http("GET", leaguePath.replace(league.slugSegment(), "/no-such-league.ics"));
        HttpResponse<String> onOtherLeague = http("GET", otherLeague.feedPath() + leagueToken);
        HttpResponse<String> onGroup = http("GET", "/ical/group/" + groupSlug(groupId) + ".ics" + leagueToken);

        assertThat(unknownSlug.statusCode()).isEqualTo(200);
        assertSameAsUnknownFeed(unknownSlug, onOtherLeague);
        assertSameAsUnknownFeed(unknownSlug, onGroup);
    }

    @Test
    void removedLeagueMember_personalUrlGoesEmpty() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        Long memberId = getCurrentUserId(member);
        admin.document("""
                        mutation { addLeagueMember(input: { leagueId: "%s", recipient: { userId: "%d" } }) {
                          __typename
                        } }
                        """.formatted(league.idString(), memberId))
                .execute()
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("AddLeagueMemberResponse");
        String memberPath = leagueFeedPath(member, league.idString());
        assertThat(http("GET", memberPath).body()).contains(GAME_SUMMARY);

        admin.document("""
                        mutation { removeLeagueMember(input: { leagueId: "%s", userId: "%d" }) { __typename } }
                        """.formatted(league.idString(), memberId))
                .execute()
                .path("removeLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeagueMemberResponse");

        assertSameAsUnknownFeed(http("GET", withUserId(memberPath, strangerId)), http("GET", memberPath));
    }

    @Test
    void unknownSlug_andBadToken_identicalResponses() {
        TestLeague league = createLeagueWithGame("UNLISTED");
        String path = leagueFeedPath(admin, league.idString());
        int macStart = path.lastIndexOf('.') + 1;
        String tamperedMac =
                path.substring(0, macStart) + (path.charAt(macStart) == 'A' ? 'B' : 'A') + path.substring(macStart + 1);

        HttpResponse<String> badToken = http("GET", tamperedMac);
        HttpResponse<String> unknownSlug = http("GET", path.replace(league.slugSegment(), "/no-such-league.ics"));

        assertThat(badToken.statusCode()).isEqualTo(200).isEqualTo(unknownSlug.statusCode());
        assertThat(badToken.body()).isEqualTo(unknownSlug.body()).doesNotContain("BEGIN:VEVENT");
        assertThat(headersExceptDate(badToken)).isEqualTo(headersExceptDate(unknownSlug));
        assertThat(badToken.headers().firstValue("Cache-Control"))
                .hasValueSatisfying(v -> assertThat(v).contains("no-store").contains("private"));
    }

    @Test
    void groupFeed_membershipRotationAndMaterialization() {
        String groupId = createGroup("Ical Hoops");
        Long memberId = getCurrentUserId(member);
        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
        LocalDate tomorrow = LocalDate.now(NEW_YORK).plusDays(1);
        String seriesId = admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Ical Run", recurrence: {}, dtstart: "%s",
                            durationMinutes: 90, place: { own: { name: "Rec Center" } },
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, tomorrow.atTime(18, 0)))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String memberPath = groupFeedPath(member, groupId);
        String uidLine = "\r\nUID:series-" + seriesId + "-" + tomorrow + "@sports-playground.fyi\r\n";

        String startLine = "\r\nDTSTART:"
                + DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                        .withZone(ZoneOffset.UTC)
                        .format(ZonedDateTime.of(tomorrow, LocalTime.of(18, 0), NEW_YORK))
                + "\r\n";

        String virtual = http("GET", memberPath).body();
        assertThat(virtual)
                .contains("\r\nX-WR-CALNAME:Ical Hoops\r\n")
                .containsOnlyOnce(uidLine)
                .containsOnlyOnce(startLine)
                .contains("\r\nSUMMARY:Ical Run — Basketball\r\n")
                .contains("\r\nLOCATION:Rec Center\r\n");

        String gameId = admin.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, tomorrow))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        assertThat(http("GET", memberPath).body())
                .containsOnlyOnce(uidLine)
                .containsOnlyOnce(startLine)
                .contains("\r\nURL:http://localhost:3000/game/" + gameId + "\r\n");

        assertSameAsUnknownFeed(
                http("GET", withUnknownGroupSlug(memberPath)), http("GET", withUserId(memberPath, strangerId)));

        rotateIcalToken(member);
        String newPath = groupFeedPath(member, groupId);
        assertThat(newPath).isNotEqualTo(memberPath);
        assertSameAsUnknownFeed(http("GET", withUnknownGroupSlug(memberPath)), http("GET", memberPath));
        assertThat(http("GET", newPath).body()).contains(uidLine);

        admin.document("""
                        mutation {
                          removeGroupMember(input: { groupId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");
        assertSameAsUnknownFeed(http("GET", withUnknownGroupSlug(newPath)), http("GET", newPath));
    }

    @Test
    void groupFeed_anOccurrenceStartedADayEarly_keepsItsPlannedTime() {
        String groupId = createGroup("Ical Early");
        String seriesId = new GroupTestFixtures(admin).createGameSeries(groupId);
        String gameId = admin.document(
                        """
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, LocalDate.now(NEW_YORK).plusDays(1)))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        String path = groupFeedPath(admin, groupId);
        List<String> planned = timesIn(http("GET", path).body());
        assertThat(planned).isNotEmpty();

        admin.document("mutation { startGame(input: { id: %s, startedAt: \"%s\" }) { __typename } }"
                        .formatted(gameId, Instant.now().minus(1, ChronoUnit.HOURS)))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");

        assertThat(timesIn(http("GET", path).body())).isEqualTo(planned);
    }

    private static List<String> timesIn(String calendar) {
        return calendar.lines()
                .filter(line -> line.startsWith("DTSTART") || line.startsWith("DTEND"))
                .toList();
    }

    private static void rotateIcalToken(HttpGraphQlTester tester) {
        tester.document("mutation { rotateIcalToken { __typename } }")
                .execute()
                .path("rotateIcalToken.__typename")
                .entity(String.class)
                .isEqualTo("RotateIcalTokenResponse");
    }

    private static Map<String, List<String>> headersThatMustMatch(HttpResponse<String> response) {
        Map<String, List<String>> headers = new HashMap<>();
        for (String name : List.of("content-type", "cache-control", "content-disposition")) {
            headers.put(name, response.headers().allValues(name));
        }
        return headers;
    }

    private static Map<String, List<String>> headersExceptDate(HttpResponse<String> response) {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(response.headers().map());
        headers.remove("date");
        return headers;
    }

    private String groupSlug(String groupId) {
        return admin.document("query { group(idOrSlug: \"%s\") { slug } }".formatted(groupId))
                .execute()
                .path("group.slug")
                .entity(String.class)
                .get();
    }

    private String createGroup(String name) {
        return admin.document("""
                        mutation {
                          createGroup(input: { name: "%s", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """.formatted(name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    private TestLeague createLeagueWithGame(String visibility) {
        return createLeagueWithGame(visibility, "");
    }

    private TestLeague createLeagueWithGame(String visibility, String nameSuffix) {
        String label = visibility + nameSuffix;
        var org = admin.document("""
                        mutation { createOrganization(input: { name: "Ical Org %s" }) {
                          ... on CreateOrganizationResponse { organization { id slug } }
                        } }
                        """.formatted(label)).execute();
        String orgId = org.path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        String orgSlug = org.path("createOrganization.organization.slug")
                .entity(String.class)
                .get();
        var league = admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "Ical League %s",
                          visibility: %s, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id slug } }
                        } }
                        """.formatted(orgId, label, visibility)).execute();
        String leagueId =
                league.path("createLeague.league.id").entity(String.class).get();
        String leagueSlug =
                league.path("createLeague.league.slug").entity(String.class).get();
        String seasonId = admin.document("""
                        mutation { createSeason(input: { leagueId: %s, name: "Fall" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
        String homeId = createTeam(seasonId, "Home");
        String awayId = createTeam(seasonId, "Away");
        admin.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", localStart: "%s"
                        }) {
                          __typename
                        } }
                        """.formatted(
                        leagueId, seasonId, homeId, awayId, LocalDateTime.now().plusDays(1)))
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
        return new TestLeague(Long.valueOf(leagueId), orgSlug, leagueSlug);
    }

    private static String scheduleGameIn(LeagueTestFixtures leagues, String leagueId, int days) {
        String seasonId = leagues.createSeason(leagueId);
        return leagues.scheduleGame(
                leagueId,
                seasonId,
                leagues.createTeam(seasonId, "Home"),
                leagues.createTeam(seasonId, "Away"),
                "PUBLIC",
                Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    private String createTeam(String seasonId, String name) {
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

    private record TestLeague(Long id, String orgSlug, String leagueSlug) {
        String idString() {
            return id.toString();
        }

        String slugSegment() {
            return "/" + leagueSlug + ".ics";
        }

        String feedPath() {
            return "/ical/league/" + orgSlug + slugSegment();
        }
    }
}
