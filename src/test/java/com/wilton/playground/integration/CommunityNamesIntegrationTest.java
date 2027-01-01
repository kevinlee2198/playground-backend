package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class CommunityNamesIntegrationTest extends AbstractIntegrationTest {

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

        assertInputError(rename("Organization", organizationId), "updateOrganization");
        assertInputError(rename("League", leagueId), "updateLeague");
        assertInputError(rename("Group", groupId), "updateGroup");
    }

    @Test
    void anEmptySeasonName_isRefused_whenCreatingAndWhenEditing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(founder);
        String leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);

        assertInputError(
                founder.document("""
                        mutation { createSeason(input: { requestId: "%s", leagueId: "%s", name: "\\u200B" }) {
                          __typename
                        } }
                        """.formatted(UUID.randomUUID(), leagueId)).execute(), "createSeason");
        assertInputError(rename("Season", seasonId), "updateSeason");
        assertInputError(
                founder.document("""
                        mutation { createLeague(input: {
                          requestId: "%s", organizationId: "%s", name: "Runners", timezone: "UTC",
                          firstSeasonName: "\\u200B", gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) { __typename } }
                        """.formatted(UUID.randomUUID(), organizationId))
                        .execute(),
                "createLeague");
    }

    @Test
    void aTeamsName_hasAtMostSixtyCharacters_whenCreatingAndWhenEditing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(founder);
        String seasonId = leagues.createSeason(leagues.createLeague(organizationId, "Hoops", "PUBLIC"));
        String longest = "x".repeat(60);
        String teamId = leagues.createTeam(seasonId, "Reds");
        String rename = "updateLeagueTeam(input: { teamId: %s, name: \"%s\" })";

        assertThat(MemberTestFixtures.answer(
                        founder, LeagueTestFixtures.createTeamCall(seasonId, longest + "x", UUID.randomUUID())))
                .isEqualTo("InputError");
        assertThat(MemberTestFixtures.answer(founder, rename.formatted(teamId, longest + "x")))
                .isEqualTo("InputError");

        MemberTestFixtures.does(
                founder, LeagueTestFixtures.createTeamCall(seasonId, " " + longest + " ", UUID.randomUUID()));
        MemberTestFixtures.does(founder, rename.formatted(teamId, longest));
    }

    private HttpGraphQlTester.Response create(String kind, String name) {
        String rest =
                switch (kind) {
                    case "League" -> """
                            , organizationId: "%s", timezone: "UTC", visibility: PUBLIC, firstSeasonName: "Season 1"
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                            """.formatted(organizationId);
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

    private HttpGraphQlTester.Response rename(String kind, String id) {
        return founder.document("""
                        mutation { update%s(input: { %sId: "%s", name: " " }) { __typename } }
                        """.formatted(kind, kind.toLowerCase(), id)).execute();
    }

    private static void assertInputError(HttpGraphQlTester.Response response, String mutation) {
        response.path(mutation + ".__typename").entity(String.class).isEqualTo("InputError");
    }
}
