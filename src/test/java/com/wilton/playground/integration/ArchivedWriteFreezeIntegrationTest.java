package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class ArchivedWriteFreezeIntegrationTest extends AbstractIntegrationTest {

    private static final String REFUSED = "RefusedError";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long memberId;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("freeze-admin");
        member = provisionedTester("freeze-member");
        stranger = provisionedTester("freeze-stranger");
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
        groups = new GroupTestFixtures(admin);
    }

    @Test
    void anArchivedLeague_refusesEveryonesEdit_itsAdminsAndItsOrganizationsAdminsToo() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        leagues.addMember(leagueId, member, memberId);
        HttpGraphQlTester orgAdmin = provisionedTester("freeze-org-admin");
        leagues.addOrgAdmin(orgId, orgAdmin, getCurrentUserId(orgAdmin));
        String rename = "updateLeague(input: { leagueId: %s, name: \"Renamed\" })".formatted(leagueId);

        done(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

        for (HttpGraphQlTester caller : List.of(admin, orgAdmin, member, stranger)) {
            assertThat(typename(caller, rename)).isEqualTo(REFUSED);
        }
        assertThat(typename(admin, "updateLeague(input: { leagueId: %s })".formatted(leagueId)))
                .as("a change of nothing")
                .isEqualTo(REFUSED);
        assertThat(nameOf(leagueId)).isEqualTo("Hoops");
    }

    @Test
    void anArchivedGroup_refusesEveryonesEdit_itsAdminsToo() {
        String groupId = groups.createGroup("Pickup");
        groups.addMember(groupId, member, memberId);
        String rename = "updateGroup(input: { groupId: %s, name: \"Renamed\" })".formatted(groupId);

        done(admin, "archiveGroup(groupId: %s)".formatted(groupId));

        for (HttpGraphQlTester caller : List.of(admin, member, stranger)) {
            assertThat(typename(caller, rename)).isEqualTo(REFUSED);
        }
        assertThat(nameOf(groupId)).isEqualTo("Pickup");
    }

    @Test
    void anArchivedOrganization_refusesEveryonesEdit_andEveryonesNewLeague_itsAdminsToo() {
        String orgId = leagues.createOrganization("Metro");
        String rename = "updateOrganization(input: { organizationId: %s, name: \"Renamed\" })".formatted(orgId);
        assertThat(typename(stranger, rename)).isEqualTo(REFUSED);
        assertThat(typename(stranger, createLeague(orgId))).isEqualTo(REFUSED);
        done(admin, createLeague(orgId));

        done(admin, "archiveOrganization(organizationId: %s)".formatted(orgId));

        for (HttpGraphQlTester caller : List.of(admin, stranger)) {
            assertThat(typename(caller, rename)).isEqualTo(REFUSED);
            assertThat(typename(caller, createLeague(orgId))).isEqualTo(REFUSED);
        }
        assertThat(nameOf(orgId)).isEqualTo("Metro");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from league where organization_id = ?", Integer.class, Long.valueOf(orgId)))
                .isOne();
    }

    @Test
    void createScheduledGame_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
        String orgId = leagues.createOrganization("Metro");
        String archivedLeagueId = leagues.createLeague(orgId, "Old", "UNLISTED");
        String archivedSeasonId = leagues.createSeason(archivedLeagueId);
        String activeSeasonId = leagues.createSeason(leagues.createLeague(orgId, "Hoops", "UNLISTED"));
        done(admin, "archiveLeague(leagueId: %s)".formatted(archivedLeagueId));

        String archivedAnswer = createScheduledGame(stranger, archivedSeasonId);
        String activeAnswer = createScheduledGame(stranger, activeSeasonId);

        assertThat(activeAnswer).isEqualTo("SeasonNotFoundError");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
    }

    @Test
    void createScheduledGames_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
        String orgId = leagues.createOrganization("Metro");
        String archivedLeagueId = leagues.createLeague(orgId, "Old", "UNLISTED");
        String archivedSeasonId = leagues.createSeason(archivedLeagueId);
        String activeSeasonId = leagues.createSeason(leagues.createLeague(orgId, "Hoops", "UNLISTED"));
        done(admin, "archiveLeague(leagueId: %s)".formatted(archivedLeagueId));

        Object archivedAnswer = createScheduledGames(stranger, archivedSeasonId);
        Object activeAnswer = createScheduledGames(stranger, activeSeasonId);

        assertThat(activeAnswer.toString()).contains("SeasonNotFoundError");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
    }

    private static String createLeague(String orgId) {
        return """
                createLeague(input: {
                  requestId: "%s", organizationId: %s, name: "Fresh", timezone: "America/New_York",
                  firstSeasonName: "Season 1",
                  gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                })""".formatted(UUID.randomUUID(), orgId);
    }

    private static String createScheduledGame(HttpGraphQlTester caller, String seasonId) {
        return typename(caller, """
                createScheduledGame(input: {
                  seasonId: "%s", homeTeamId: "1", awayTeamId: "2",
                  localStart: "2030-01-01T00:00", visibility: PUBLIC
                })""".formatted(seasonId));
    }

    private static Object createScheduledGames(HttpGraphQlTester caller, String seasonId) {
        return caller.document("""
                        mutation { createScheduledGames(input: { games: [{
                          seasonId: "%s", homeTeamId: "1", awayTeamId: "2",
                          localStart: "2030-01-01T00:00", visibility: PUBLIC
                        }] }) {
                          __typename
                          ... on CreateScheduledGamesBatchResponse { results { rowIndex result { __typename } } }
                        } }
                        """.formatted(seasonId))
                .execute()
                .path("createScheduledGames")
                .entity(Object.class)
                .get();
    }

    private static void done(HttpGraphQlTester caller, String call) {
        assertThat(typename(caller, call)).endsWith("Response");
    }

    private static String typename(HttpGraphQlTester caller, String call) {
        return caller.document("mutation { answer: " + call + " { __typename } }")
                .execute()
                .path("answer.__typename")
                .entity(String.class)
                .get();
    }

    private String nameOf(String id) {
        return jdbcTemplate.queryForObject("select name from community where id = ?", String.class, Long.parseLong(id));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
