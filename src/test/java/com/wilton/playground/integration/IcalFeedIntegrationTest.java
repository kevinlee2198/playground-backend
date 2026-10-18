package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class IcalFeedIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;

    @BeforeEach
    void setUpUsers() {
        admin = authenticatedTester("ical-admin");
        provisionUser(admin);
        member = authenticatedTester("ical-member");
        provisionUser(member);
        stranger = authenticatedTester("ical-stranger");
        provisionUser(stranger);
    }

    @Test
    void publicLeague_servedWithoutAToken() {
        LeagueSlugs league = createLeagueWithGame("PUBLIC");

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
                .contains("\r\nSUMMARY:Home vs Away — Basketball\r\n")
                .endsWith("END:VCALENDAR\r\n");
        assertThat(http("HEAD", league.feedPath()).statusCode()).isEqualTo(200);

        // A rotated-away token reads as anonymous: public data stays visible rather than going stale.
        String oldToken = icalToken(admin);
        admin.document("mutation { rotateIcalToken { __typename } }").execute();
        assertThat(http("GET", league.feedPath() + "?token=" + oldToken).body())
                .contains("\r\nSUMMARY:Home vs Away — Basketball\r\n");
    }

    @Test
    void unlistedLeague_everyNonReaderGetsTheSameEmptyCalendar_orgAdminGetsTheGames() {
        LeagueSlugs league = createLeagueWithGame("UNLISTED");

        HttpResponse<String> asAdmin = http("GET", league.feedPath() + "?token=" + icalToken(admin));
        assertThat(asAdmin.body()).contains("\r\nSUMMARY:Home vs Away — Basketball\r\n");

        HttpResponse<String> asStranger = http("GET", league.feedPath() + "?token=" + icalToken(stranger));
        HttpResponse<String> noToken = http("GET", league.feedPath());
        HttpResponse<String> unknownToken = http("GET", league.feedPath() + "?token=not-a-token");
        HttpResponse<String> unknownSlug =
                http("GET", "/ical/league/" + league.orgSlug() + "/no-such-league.ics?token=" + icalToken(admin));
        for (HttpResponse<String> response : List.of(asStranger, noToken, unknownToken, unknownSlug)) {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(asStranger.body()).doesNotContain("BEGIN:VEVENT");
            assertThat(response.headers().map()).containsAllEntriesOf(headersThatMustMatch(asStranger));
        }
        assertThat(asStranger.body()).contains("\r\nX-WR-CALNAME:Playground\r\n");
    }

    @Test
    void groupFeed_membershipRotationAndMaterialization() {
        String groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "Ical Hoops", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        String groupSlug = admin.document("query { group(idOrSlug: \"%s\") { slug } }".formatted(groupId))
                .execute()
                .path("group.slug")
                .entity(String.class)
                .get();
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
                            groupId: %s, name: "Ical Run", rrule: "FREQ=WEEKLY", dtstart: "%s",
                            durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(
                                groupId,
                                ZonedDateTime.of(tomorrow, LocalTime.of(18, 0), NEW_YORK)
                                        .toInstant()))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String feedPath = "/ical/group/" + groupSlug + ".ics?token=";
        String uidLine = "\r\nUID:series-" + seriesId + "-" + tomorrow + "@sports-playground.fyi\r\n";

        // Virtual occurrence, linked to the group page.
        String virtual = http("GET", feedPath + icalToken(member)).body();
        assertThat(virtual)
                .contains("\r\nX-WR-CALNAME:Ical Hoops\r\n")
                .containsOnlyOnce(uidLine)
                .contains("\r\nSUMMARY:Ical Run — Basketball\r\n")
                .contains("\r\nLOCATION:Rec Center\r\n");

        // Materialized: the same UID, once, now linking to the game.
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
        assertThat(http("GET", feedPath + icalToken(member)).body())
                .containsOnlyOnce(uidLine)
                .contains("\r\nURL:http://localhost:3000/game/" + gameId + "\r\n");

        // Non-member: empty.
        assertThat(http("GET", feedPath + icalToken(stranger)).body()).doesNotContain("BEGIN:VEVENT");

        // Rotation: the old token stops working at once, the new one works.
        String oldToken = icalToken(member);
        String newToken = member.document(
                        "mutation { rotateIcalToken { ... on RotateIcalTokenResponse { icalToken } } }")
                .execute()
                .path("rotateIcalToken.icalToken")
                .entity(String.class)
                .get();
        assertThat(newToken).isNotEqualTo(oldToken).isEqualTo(icalToken(member));
        assertThat(http("GET", feedPath + oldToken).body()).doesNotContain("BEGIN:VEVENT");
        assertThat(http("GET", feedPath + newToken).body()).contains(uidLine);

        // Removed member: the next refresh is empty.
        admin.document("""
                        mutation {
                          removeGroupMember(input: { groupId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");
        assertThat(http("GET", feedPath + newToken).body()).doesNotContain("BEGIN:VEVENT");
    }

    private String icalToken(HttpGraphQlTester tester) {
        return tester.document("query { me { icalToken } }")
                .execute()
                .path("me.icalToken")
                .entity(String.class)
                .get();
    }

    private static Map<String, List<String>> headersThatMustMatch(HttpResponse<String> response) {
        Map<String, List<String>> headers = new HashMap<>();
        for (String name : List.of("content-type", "cache-control", "content-disposition")) {
            headers.put(name, response.headers().allValues(name));
        }
        return headers;
    }

    /** An org + league (admin's) with one season, two teams and a game tomorrow. */
    private LeagueSlugs createLeagueWithGame(String visibility) {
        var org = admin.document("""
                        mutation { createOrganization(input: { name: "Ical Org %s" }) {
                          ... on CreateOrganizationResponse { organization { id slug } }
                        } }
                        """.formatted(visibility)).execute();
        String orgId = org.path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        String orgSlug = org.path("createOrganization.organization.slug")
                .entity(String.class)
                .get();
        var league =
                admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "Ical League %s",
                          sportType: BASKETBALL, visibility: %s, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id slug } }
                        } }
                        """.formatted(orgId, visibility, visibility)).execute();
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
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", startDate: "%s"
                        }) {
                          __typename
                        } }
                        """.formatted(
                                leagueId,
                                seasonId,
                                homeId,
                                awayId,
                                Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
        return new LeagueSlugs(orgSlug, leagueSlug);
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

    private record LeagueSlugs(String orgSlug, String leagueSlug) {
        String feedPath() {
            return "/ical/league/" + orgSlug + "/" + leagueSlug + ".ics";
        }
    }
}
