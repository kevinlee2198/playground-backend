package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueSearchIntegrationTest extends AbstractIntegrationTest {

    private static final String BASKETBALL = "basketball: { format: FIVE_ON_FIVE, periods: 4 }";
    private static final String TENNIS = "tennis: { format: SINGLES, bestOf: 3 }";

    private String metro;
    private String mondayHoops;
    private String mondayTennis;
    private String sundayTennis;
    private String otherMondayTennis;

    @BeforeEach
    void leaguesOfTwoOrganizations() {
        HttpGraphQlTester admin = authenticatedTester("search-admin");
        provisionUser(admin);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        metro = leagues.createOrganization("Metro");
        String harbor = leagues.createOrganization("Harbor");
        mondayHoops = leagues.createLeague(metro, "Monday Hoops", "PUBLIC", BASKETBALL);
        mondayTennis = leagues.createLeague(metro, "Monday Tennis", "PUBLIC", TENNIS);
        sundayTennis = leagues.createLeague(metro, "Sunday Tennis", "PUBLIC", TENNIS);
        otherMondayTennis = leagues.createLeague(harbor, "Monday Rackets", "PUBLIC", TENNIS);
        leagues.createLeague(metro, "Monday Members Only", "UNLISTED", TENNIS);
    }

    @Test
    void aNameAndASport_findOnlyLeaguesWithBoth() {
        assertThat(found("nameContains: \"monday\", sportType: TENNIS"))
                .containsExactly(otherMondayTennis, mondayTennis);
    }

    @Test
    void anOrganization_findsOnlyItsLeagues() {
        assertThat(found("organizationId: " + metro)).containsExactly(sundayTennis, mondayTennis, mondayHoops);
    }

    @Test
    void everyFilterTogether_narrowsTheList() {
        assertThat(found("nameContains: \"monday\", sportType: TENNIS, organizationId: " + metro))
                .containsExactly(mondayTennis);
    }

    @Test
    void aPercentSignInAName_isOnlyAPercentSign() {
        assertThat(found("nameContains: \"%\"")).isEmpty();
    }

    @Test
    void aFilteredList_loadsItsNextPage() {
        GraphQlTester.Response firstPage = search("first: 1, filter: { nameContains: \"monday\", sportType: TENNIS }");
        String cursor = firstPage
                .path("leagues.pageInfo.endCursor")
                .entity(String.class)
                .get();

        GraphQlTester.Response nextPage = search(
                "first: 1, after: \"%s\", filter: { nameContains: \"monday\", sportType: TENNIS }".formatted(cursor));

        assertThat(idsIn(firstPage)).containsExactly(otherMondayTennis);
        assertThat(idsIn(nextPage)).containsExactly(mondayTennis);
        nextPage.path("leagues.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(false);
    }

    private List<String> found(String filter) {
        return idsIn(search("first: 10, filter: { " + filter + " }"));
    }

    private GraphQlTester.Response search(String arguments) {
        return graphQlTester
                .document("query { leagues(" + arguments
                        + ") { edges { node { id } } pageInfo { endCursor hasNextPage } } }")
                .execute();
    }

    private static List<String> idsIn(GraphQlTester.Response response) {
        return response.path("leagues.edges[*].node.id")
                .entityList(String.class)
                .get();
    }
}
