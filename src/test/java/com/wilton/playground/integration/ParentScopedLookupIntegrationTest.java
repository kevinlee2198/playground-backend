package com.wilton.playground.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Parent-scoped child lookups (C7): {@code League.season(id)}, {@code League.team(id)} and
 * {@code Group.series(id)} resolve only children of the parent, and inherit the parent's read gate.
 */
class ParentScopedLookupIntegrationTest extends AbstractIntegrationTest {

    private static final String MISSING_ID = "999999999";

    private HttpGraphQlTester admin;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;
    private String orgId;
    private String leagueId;
    private String seasonId;
    private String teamId;
    private String otherLeagueId;
    private String otherSeasonId;
    private String otherTeamId;

    @BeforeEach
    void setUp() {
        admin = provisionedTester("scoped-admin");
        stranger = provisionedTester("scoped-stranger");
        fixtures = new LeagueTestFixtures(admin);
        orgId = fixtures.createOrganization("Scoped Org");
        leagueId = fixtures.createLeague(orgId, "Scoped League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        teamId = fixtures.createTeam(seasonId, "Hawks");
        otherLeagueId = fixtures.createLeague(orgId, "Other League", "PUBLIC");
        otherSeasonId = fixtures.createSeason(otherLeagueId);
        otherTeamId = fixtures.createTeam(otherSeasonId, "Owls");
    }

    @Test
    void leagueSeason_happyPath() {
        admin.document(leagueSeasonQuery(leagueId, seasonId))
                .execute()
                .path("league.season.id")
                .entity(String.class)
                .isEqualTo(seasonId)
                .path("league.season.name")
                .entity(String.class)
                .isEqualTo("Spring");
    }

    @Test
    void leagueSeason_otherLeaguesSeason_isNull() {
        admin.document(leagueSeasonQuery(leagueId, otherSeasonId))
                .execute()
                .path("league.season")
                .valueIsNull();
    }

    @Test
    void leagueSeason_unknownId_isNull() {
        admin.document(leagueSeasonQuery(leagueId, MISSING_ID))
                .execute()
                .path("league.season")
                .valueIsNull();
    }

    @Test
    void leagueTeam_happyPath() {
        admin.document(leagueTeamQuery(leagueId, teamId))
                .execute()
                .path("league.team.id")
                .entity(String.class)
                .isEqualTo(teamId)
                .path("league.team.name")
                .entity(String.class)
                .isEqualTo("Hawks");
    }

    @Test
    void leagueTeam_teamOfAnotherLeague_isNull() {
        admin.document(leagueTeamQuery(leagueId, otherTeamId))
                .execute()
                .path("league.team")
                .valueIsNull();
    }

    @Test
    void leagueTeam_unknownId_isNull() {
        admin.document(leagueTeamQuery(leagueId, MISSING_ID))
                .execute()
                .path("league.team")
                .valueIsNull();
    }

    @Test
    void unlistedLeague_stranger_cannotReachSeason() {
        String unlistedLeagueId = fixtures.createLeague(orgId, "Hidden League", "UNLISTED");
        String unlistedSeasonId = fixtures.createSeason(unlistedLeagueId);

        admin.document(leagueSeasonQuery(unlistedLeagueId, unlistedSeasonId))
                .execute()
                .path("league.season.id")
                .entity(String.class)
                .isEqualTo(unlistedSeasonId);
        stranger.document(leagueSeasonQuery(unlistedLeagueId, unlistedSeasonId))
                .execute()
                .path("league")
                .valueIsNull();
    }

    @Test
    void groupSeries_happyPath() {
        String groupId = createGroup("Series Hoops");
        String seriesId = createSeries(groupId);

        admin.document(groupSeriesQuery(groupId, seriesId))
                .execute()
                .path("group.series.id")
                .entity(String.class)
                .isEqualTo(seriesId)
                .path("group.series.name")
                .entity(String.class)
                .isEqualTo("Weekly Run");
    }

    @Test
    void groupSeries_otherGroupsSeries_isNull() {
        String groupId = createGroup("Series Hoops");
        String otherGroupId = createGroup("Other Hoops");
        String otherSeriesId = createSeries(otherGroupId);

        admin.document(groupSeriesQuery(groupId, otherSeriesId))
                .execute()
                .path("group.series")
                .valueIsNull();
    }

    @Test
    void group_stranger_cannotReachSeries() {
        String groupId = createGroup("Private Hoops");
        String seriesId = createSeries(groupId);

        stranger.document(groupSeriesQuery(groupId, seriesId))
                .execute()
                .path("group")
                .valueIsNull();
    }

    @Test
    void groupSeries_unknownId_isNull() {
        String groupId = createGroup("Series Hoops");

        admin.document(groupSeriesQuery(groupId, MISSING_ID))
                .execute()
                .path("group.series")
                .valueIsNull();
    }

    private static String leagueSeasonQuery(String leagueId, String seasonId) {
        return """
                query { league(idOrSlug: "%s") { season(id: "%s") { id name } } }
                """.formatted(leagueId, seasonId);
    }

    private static String leagueTeamQuery(String leagueId, String teamId) {
        return """
                query { league(idOrSlug: "%s") { team(id: "%s") { id name } } }
                """.formatted(leagueId, teamId);
    }

    private static String groupSeriesQuery(String groupId, String seriesId) {
        return """
                query { group(idOrSlug: "%s") { series(id: "%s") { id name } } }
                """.formatted(groupId, seriesId);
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

    private String createSeries(String groupId) {
        String dtstart = Instant.now()
                .plus(1, ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.SECONDS)
                .toString();
        return admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Run", rrule: "FREQ=WEEKLY", dtstart: "%s",
                            durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, dtstart))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
