package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class CommunityNamesIntegrationTest extends AbstractIntegrationTest {

    private static final String LONGEST = "x".repeat(60);

    private HttpGraphQlTester founder;
    private String organizationId;

    @BeforeEach
    void founderWithAnOrganization() {
        founder = authenticatedTester("names-founder");
        provisionUser(founder);
        organizationId = new LeagueTestFixtures(founder).createOrganization("Metro");
    }

    @ParameterizedTest
    @CsvSource({"Organization, Лига", "League, Лига", "Group, Лига", "Organization, 東京", "League, 東京", "Group, 東京"})
    void aNameWithoutLatinLetters_isAName(String kind, String name) {
        String payload = "create" + kind + "." + kind.toLowerCase();

        create(kind, name).path(payload + ".name").entity(String.class).isEqualTo(name);
    }

    @ParameterizedTest
    @CsvSource({"Organization, ''", "League, ''", "Group, ''", "Organization, '  '", "League, '  '", "Group, '  '"})
    void anEmptyName_isRefused_whenCreating(String kind, String name) {
        assertInputError(create(kind, name), "create" + kind);
    }

    @Test
    void anEmptyName_isRefused_whenEditing() {
        String leagueId = new LeagueTestFixtures(founder).createLeague(organizationId, "Hoops", "PUBLIC");
        String groupId = new GroupTestFixtures(founder).createGroup("Hoops");

        assertInputError(rename("Organization", organizationId, " "), "updateOrganization");
        assertInputError(rename("League", leagueId, " "), "updateLeague");
        assertInputError(rename("Group", groupId, " "), "updateGroup");
    }

    @Test
    void theNameOfALeague_aGroupAndASeason_hasAtMostSixtyCharacters_whenCreatingAndWhenEditing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(founder);
        String leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        Map<String, String> ids = Map.of(
                "League",
                leagueId,
                "Season",
                leagues.createSeason(leagueId),
                "Group",
                new GroupTestFixtures(founder).createGroup("Hoops"));

        ids.forEach((kind, id) -> {
            String field = kind.toLowerCase();
            assertInputError(create(kind, LONGEST + "x", leagueId), "create" + kind);
            assertInputError(rename(kind, id, LONGEST + "x"), "update" + kind);

            create(kind, " " + LONGEST + " ", leagueId)
                    .path("create%s.%s.name".formatted(kind, field))
                    .entity(String.class)
                    .isEqualTo(LONGEST);
            rename(kind, id, " " + LONGEST + " ")
                    .path("update%s.%s.name".formatted(kind, field))
                    .entity(String.class)
                    .isEqualTo(LONGEST);
        });
    }

    @Test
    void theNameOfALeaguesFirstSeason_followsTheSameRule() {
        for (String refused : List.of("\\u200B", LONGEST + "x")) {
            assertInputError(createLeagueStartingWith(refused), "createLeague");
        }
        createLeagueStartingWith(" " + LONGEST + " ")
                .path("createLeague.league.currentSeason.name")
                .entity(String.class)
                .isEqualTo(LONGEST);
    }

    @Test
    void anEmptySeasonName_isRefused_whenCreatingAndWhenEditing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(founder);
        String leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);

        assertInputError(create("Season", "\\u200B", leagueId), "createSeason");
        assertInputError(rename("Season", seasonId, " "), "updateSeason");
    }

    @Test
    void aTeamsName_hasAtMostSixtyCharacters_whenCreatingAndWhenEditing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(founder);
        String seasonId = leagues.createSeason(leagues.createLeague(organizationId, "Hoops", "PUBLIC"));
        String teamId = leagues.createTeam(seasonId, "Reds");
        String rename = "updateLeagueTeam(input: { teamId: %s, name: \"%s\" })";

        assertThat(MemberTestFixtures.answer(
                        founder, LeagueTestFixtures.createTeamCall(seasonId, LONGEST + "x", UUID.randomUUID())))
                .isEqualTo("InputError");
        assertThat(MemberTestFixtures.answer(founder, rename.formatted(teamId, LONGEST + "x")))
                .isEqualTo("InputError");

        MemberTestFixtures.does(
                founder, LeagueTestFixtures.createTeamCall(seasonId, " " + LONGEST + " ", UUID.randomUUID()));
        MemberTestFixtures.does(founder, rename.formatted(teamId, LONGEST));
    }

    private HttpGraphQlTester.Response createLeagueStartingWith(String seasonName) {
        return founder.document("""
                        mutation { createLeague(input: {
                          requestId: "%s", organizationId: "%s", name: "Runners", timezone: "UTC",
                          firstSeasonName: "%s", gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) { __typename ... on CreateLeagueResponse { league { currentSeason { name } } } } }
                        """.formatted(UUID.randomUUID(), organizationId, seasonName))
                .execute();
    }

    private HttpGraphQlTester.Response create(String kind, String name) {
        return create(kind, name, null);
    }

    private HttpGraphQlTester.Response create(String kind, String name, String leagueId) {
        String rest =
                switch (kind) {
                    case "League" -> """
                            , organizationId: "%s", timezone: "UTC", visibility: PUBLIC, firstSeasonName: "Season 1"
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                            """.formatted(organizationId);
                    case "Season" -> ", leagueId: \"%s\"".formatted(leagueId);
                    case "Group" -> ", timezone: \"UTC\"";
                    default -> "";
                };
        return founder.document("""
                        mutation { create%1$s(input: { requestId: "%2$s", name: "%3$s" %4$s }) {
                          __typename
                          ... on Create%1$sResponse { %5$s { name } }
                        } }
                        """.formatted(kind, UUID.randomUUID(), name, rest, kind.toLowerCase()))
                .execute();
    }

    private HttpGraphQlTester.Response rename(String kind, String id, String name) {
        return founder.document("""
                        mutation { update%1$s(input: { %2$sId: "%3$s", name: "%4$s" }) {
                          __typename
                          ... on Update%1$sResponse { %2$s { name } }
                        } }
                        """.formatted(kind, kind.toLowerCase(), id, name))
                .execute();
    }

    private static void assertInputError(HttpGraphQlTester.Response response, String mutation) {
        response.path(mutation + ".__typename").entity(String.class).isEqualTo("InputError");
    }
}
