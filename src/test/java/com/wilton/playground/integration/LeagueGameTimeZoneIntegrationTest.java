package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueGameTimeZoneIntegrationTest extends AbstractIntegrationTest {

    private static final String LOS_ANGELES_COURT = """
            { own: {
              name: "Court"
              address: { street: "2 West St", city: "Test City", postalCode: "12345", country: "US" }
              coordinates: { latitude: 34.05, longitude: -118.24 }
            } }""";

    private HttpGraphQlTester admin;
    private LeagueTestFixtures leagues;
    private String orgId;

    @BeforeEach
    void setUp() {
        admin = authenticatedTester("league-time-zone-admin");
        provisionUser(admin);
        leagues = new LeagueTestFixtures(admin);
        orgId = leagues.createOrganization("Time Zone Org");
    }

    @Test
    void atACourtInAnotherZone_aGameIsScheduledAndMovedToTheClockTimeAtTheCourt() {
        Map<String, Object> game = scheduleInNewYorkLeague("2026-07-04T19:00", LOS_ANGELES_COURT);
        assertTimes(game, "2026-07-05T02:00:00Z", "2026-07-04T19:00", "America/Los_Angeles");

        Map<String, Object> moved = move(game, "2026-12-04T19:00");
        assertTimes(moved, "2026-12-05T03:00:00Z", "2026-12-04T19:00", "America/Los_Angeles");
    }

    @Test
    void withoutAPlace_aGameIsScheduledAndMovedToTheClockTimeOfTheLeague() {
        Map<String, Object> game = scheduleInNewYorkLeague("2026-07-04T19:00", "null");
        assertTimes(game, "2026-07-04T23:00:00Z", "2026-07-04T19:00", "America/New_York");

        Map<String, Object> moved = move(game, "2026-12-04T19:00");
        assertTimes(moved, "2026-12-05T00:00:00Z", "2026-12-04T19:00", "America/New_York");
    }

    @Test
    void aGameMovedIntoTheHourThatIsSkipped_startsAnHourLater() {
        Map<String, Object> game = scheduleInNewYorkLeague("2026-07-04T19:00", "null");

        Map<String, Object> moved = move(game, "2027-03-14T02:30");

        assertTimes(moved, "2027-03-14T07:30:00Z", "2027-03-14T03:30", "America/New_York");
    }

    @Test
    void aLeagueWithAnOffsetForATimeZone_isRefused() {
        String leagueId = leagues.createLeague(orgId, "Zoned League", "PUBLIC");

        assertThat(typename("createLeague", """
                requestId: "%s", organizationId: %s, name: "Offset League", timezone: "GMT+5",
                gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }""".formatted(UUID.randomUUID(), orgId)))
                .isEqualTo("InputError");
        assertThat(typename("updateLeague", "leagueId: %s, timezone: \"GMT+5\"".formatted(leagueId)))
                .isEqualTo("InputError");
        assertThat(typename("updateLeague", "leagueId: %s, timezone: \"America/Chicago\"".formatted(leagueId)))
                .isEqualTo("UpdateLeagueResponse");
    }

    @Test
    void aGroupWithAnOffsetForATimeZone_isRefused() {
        String groupId = new GroupTestFixtures(admin).createGroup("Zoned Group");

        assertThat(typename(
                        "createGroup",
                        "requestId: \"%s\", name: \"Offset Group\", timezone: \"GMT+5\"".formatted(UUID.randomUUID())))
                .isEqualTo("InputError");
        assertThat(typename("updateGroup", "groupId: %s, timezone: \"GMT+5\"".formatted(groupId)))
                .isEqualTo("InputError");
        assertThat(typename("updateGroup", "groupId: %s, timezone: \"America/Chicago\"".formatted(groupId)))
                .isEqualTo("UpdateGroupResponse");
    }

    private static void assertTimes(Map<String, Object> game, String startDate, String localStart, String timeZone) {
        assertThat(game)
                .containsEntry("startDate", startDate)
                .containsEntry("localStart", localStart)
                .containsEntry("timeZone", timeZone);
    }

    private Map<String, Object> scheduleInNewYorkLeague(String localStart, String place) {
        String leagueId = leagues.createLeague(orgId, "New York League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        return game("createScheduledGame", "CreateScheduledGameResponse", """
                leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", localStart: "%s", place: %s
                """.formatted(
                        leagueId,
                        seasonId,
                        leagues.createTeam(seasonId, "Home"),
                        leagues.createTeam(seasonId, "Away"),
                        localStart,
                        place));
    }

    private Map<String, Object> move(Map<String, Object> game, String localStart) {
        return game(
                "updateGame",
                "UpdateGameResponse",
                "id: \"%s\", localStart: \"%s\"".formatted(game.get("id"), localStart));
    }

    private Map<String, Object> game(String mutation, String response, String input) {
        return admin.document("""
                        mutation { %s(input: { %s }) {
                          ... on %s { game { id startDate localStart timeZone } }
                        } }""".formatted(mutation, input, response))
                .execute()
                .path(mutation + ".game")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private String typename(String mutation, String input) {
        return admin.document("mutation { %s(input: { %s }) { __typename } }".formatted(mutation, input))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .get();
    }
}
