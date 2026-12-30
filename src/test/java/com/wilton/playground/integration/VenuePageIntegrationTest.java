package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class VenuePageIntegrationTest extends AbstractVenueIntegrationTest {

    private static final double LATITUDE = 34.05;
    private static final double LONGITUDE = -118.24;
    private static final String NO_VENUE = "9999999";
    private static final String TENNIS = "TENNIS";
    private static final String BASKETBALL_SPORT = "BASKETBALL";

    private String beachHall;

    @BeforeEach
    void openTheBeachHall() {
        beachHall = venue("Beach Hall", LATITUDE, LONGITUDE);
    }

    @Test
    void aVenueWithoutGames_showsWhereItIs_toEverybody() {
        for (HttpGraphQlTester reader : List.of(stranger.tester(), graphQlTester)) {
            Map<String, Object> venue = reader.document(
                            "query { venue(id: %s) { id %s sports } }".formatted(beachHall, POINT_AND_ADDRESS))
                    .execute()
                    .path("venue")
                    .entity(MAP)
                    .get();

            assertThat(venue)
                    .containsEntry("id", beachHall)
                    .containsEntry("name", "Beach Hall")
                    .containsEntry("coordinates", Map.of("latitude", LATITUDE, "longitude", LONGITUDE))
                    .containsEntry("sports", List.of());
            assertThat(map(venue.get("address")))
                    .containsEntry("street", "12 Example Street")
                    .containsEntry("city", "Test City")
                    .containsEntry("country", "US");
            assertThat(gamesAt(reader, beachHall)).isEmpty();
        }
    }

    @Test
    void aVenueThatDoesNotExist_isNull_andHasNoGames() {
        created(at(beachHall));

        for (HttpGraphQlTester reader : List.of(stranger.tester(), graphQlTester)) {
            reader.document("query { venue(id: %s) { id sports } }".formatted(NO_VENUE))
                    .execute()
                    .path("venue")
                    .valueIsNull();
            assertThat(gamesAt(reader, NO_VENUE)).isEmpty();
        }
    }

    @Test
    void aPrivateGame_andItsSport_areOnThePageOnlyForThePeopleInIt() {
        String privateGame = created(at(beachHall), GameVisibility.PRIVATE);
        Account player = account("venue-player");
        addAthlete(privateGame, player);

        for (HttpGraphQlTester outside : List.of(stranger.tester(), graphQlTester)) {
            assertThat(gamesAt(outside, beachHall)).isEmpty();
            assertThat(sportsOf(outside, beachHall)).isEmpty();
        }

        String publicGame = basketballAt(beachHall);

        for (Account inside : List.of(owner, player)) {
            assertThat(gamesAt(inside.tester(), beachHall)).containsExactly(privateGame, publicGame);
            assertThat(sportsOf(inside.tester(), beachHall)).containsExactly(BASKETBALL_SPORT, TENNIS);
        }
        for (HttpGraphQlTester outside : List.of(stranger.tester(), graphQlTester)) {
            assertThat(gamesAt(outside, beachHall)).containsExactly(publicGame);
            assertThat(sportsOf(outside, beachHall)).containsExactly(BASKETBALL_SPORT);
        }
    }

    @Test
    void gamesPlayedElsewhere_areNotOnThePage() {
        String here = created(at(beachHall));
        basketballAt(venue("Hill Hall", LATITUDE, LONGITUDE));
        created("place: { own: { name: \"Beach Hall\" } }");

        assertThat(gamesAt(stranger.tester(), beachHall)).containsExactly(here);
        assertThat(sportsOf(stranger.tester(), beachHall)).containsExactly(TENNIS);
        assertThat(gamesOf(
                        stranger.tester(),
                        "venueId: %s, nearLocation: { latitude: %s, longitude: %s, radiusMeters: 1000 }"
                                .formatted(beachHall, LATITUDE, LONGITUDE)))
                .containsExactly(here);
    }

    @Test
    void aGameEnteredAfterItWasPlayed_isNotOnThePage_butAmongTheGamesOfThePeopleInIt() {
        Map<String, Object> answer = mutation(
                owner,
                "logGame(input: "
                        + input(
                                UUID.randomUUID(),
                                GameVisibility.PUBLIC,
                                TENNIS_SINGLES,
                                yesterdayInChicago(),
                                side(owner, me(), null),
                                side(owner, guest("Dave"), null),
                                at(beachHall))
                        + ")",
                "... on LogGameResponse { game { id } }");
        String logged = (String) map(answer.get("game")).get("id");

        for (HttpGraphQlTester reader : List.of(owner.tester(), stranger.tester(), graphQlTester)) {
            assertThat(gamesAt(reader, beachHall)).isEmpty();
            assertThat(sportsOf(reader, beachHall)).isEmpty();
        }
        assertThat(gamesOf(owner.tester(), "myGames: true, venueId: " + beachHall))
                .containsExactly(logged);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aGameOfSomebodyInABlock_andItsSport_areNotOnThePage_unlessTheViewerPlaysInIt(boolean blockedByTheOwner) {
        String gameId = created(at(beachHall));
        assertThat(sportsOf(stranger.tester(), beachHall)).containsExactly(TENNIS);

        if (blockedByTheOwner) {
            block(owner, stranger);
        } else {
            block(stranger, owner);
        }

        assertThat(gamesAt(stranger.tester(), beachHall)).isEmpty();
        assertThat(sportsOf(stranger.tester(), beachHall)).isEmpty();
        assertThat(sportsOf(graphQlTester, beachHall)).containsExactly(TENNIS);

        rosters.putOnFirstSinglesSide(stranger.id(), Long.valueOf(gameId));
        assertThat(gamesAt(stranger.tester(), beachHall)).containsExactly(gameId);
        assertThat(sportsOf(stranger.tester(), beachHall)).containsExactly(TENNIS);
    }

    @Test
    void aSportOfOneGameOfSomebodyInABlock_andOnePrivateGameOfSomebodyElse_isNotOnThePage() {
        created(at(beachHall));
        change(account("venue-third"), createCall(GameVisibility.PRIVATE).formatted(at(beachHall)));
        block(stranger, owner);

        assertThat(sportsOf(stranger.tester(), beachHall)).isEmpty();
    }

    @Test
    void aPageOfGames_isFull_althoughHiddenOnesLieBetween() {
        created(at(beachHall), GameVisibility.PRIVATE);
        String first = created(at(beachHall));
        created(at(beachHall), GameVisibility.PRIVATE);
        created(at(beachHall), GameVisibility.PRIVATE);
        String second = created(at(beachHall));
        created(at(beachHall), GameVisibility.PRIVATE);
        String third = created(at(beachHall));
        created(at(beachHall), GameVisibility.PRIVATE);

        GraphQlTester.Response page = ask(stranger.tester(), "venueId: " + beachHall, "first: 2");

        assertThat(idsIn(page)).containsExactly(first, second);
        page.path("games.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(true);

        String cursor =
                page.path("games.pageInfo.endCursor").entity(String.class).get();
        GraphQlTester.Response next =
                ask(stranger.tester(), "venueId: " + beachHall, "first: 2, after: \"%s\"".formatted(cursor));

        assertThat(idsIn(next)).containsExactly(third);
        next.path("games.pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(false);
    }

    @Test
    void thePage_isReadWithTheSameStatements_howeverManyGamesItHas() {
        created(at(beachHall));
        long forOne = statementsOfThePage(1);
        for (int more = 0; more < 3; more++) {
            created(at(beachHall));
        }

        assertThat(statementsOfThePage(4)).isEqualTo(forOne);
    }

    @Test
    void theSportsOfSeveralVenues_areReadWithTheSameStatements_andEachVenueHasItsOwn() {
        Map<String, Object> beach = Map.of("name", "Beach Hall", "sports", List.of(BASKETBALL_SPORT, TENNIS));
        created(at(beachHall));
        basketballAt(beachHall);
        long forOne = statementsOfTheSportsOf(List.of(beach, beach));
        created(at(venue("Hill Hall", LATITUDE, LONGITUDE)));
        basketballAt(venue("Lake Hall", LATITUDE, LONGITUDE));

        assertThat(statementsOfTheSportsOf(List.of(
                        beach,
                        beach,
                        Map.of("name", "Hill Hall", "sports", List.of(TENNIS)),
                        Map.of("name", "Lake Hall", "sports", List.of(BASKETBALL_SPORT)))))
                .isEqualTo(forOne);
    }

    private long statementsOfThePage(int games) {
        return StatementCounter.preparedStatements(() -> stranger.tester()
                        .document("query { venue(id: %1$s) { name sports } games(input: { venueId: %1$s }, first: 10) "
                                        .formatted(beachHall)
                                + "{ edges { node { id " + PLACE + " } } } }")
                        .execute()
                        .path("games.edges")
                        .entityList(Object.class)
                        .hasSize(games))
                .count();
    }

    private long statementsOfTheSportsOf(List<Map<String, Object>> venueOfEachGame) {
        return StatementCounter.preparedStatements(() -> assertThat(stranger.tester()
                                .document(
                                        "query { games(input: {}, first: 10) { edges { node { place { venue { name sports } } } } } }")
                                .execute()
                                .path("games.edges[*].node.place.venue")
                                .entityList(MAP)
                                .get())
                        .containsExactlyInAnyOrderElementsOf(venueOfEachGame))
                .count();
    }

    private String basketballAt(String venueId) {
        Map<String, Object> answer = mutation(
                owner,
                createCall(GameVisibility.PUBLIC)
                        .replace(TENNIS_SINGLES, BASKETBALL)
                        .formatted(at(venueId)),
                "... on CreateGameResponse { game { id } }");
        return (String) map(answer.get("game")).get("id");
    }

    private static List<String> sportsOf(HttpGraphQlTester reader, String venueId) {
        return reader.document("query { venue(id: %s) { sports } }".formatted(venueId))
                .execute()
                .path("venue.sports")
                .entityList(String.class)
                .get();
    }

    private static List<String> gamesAt(HttpGraphQlTester reader, String venueId) {
        return gamesOf(reader, "venueId: " + venueId);
    }

    private static List<String> gamesOf(HttpGraphQlTester reader, String filter) {
        return idsIn(ask(reader, filter, "first: 10"));
    }

    private static GraphQlTester.Response ask(HttpGraphQlTester reader, String filter, String page) {
        return reader.document("""
                        query { games(input: { %s }, sort: [{ field: START_DATE, direction: ASC }], %s) {
                          edges { node { id } } pageInfo { hasNextPage endCursor }
                        } }
                        """.formatted(filter, page)).execute();
    }

    private static List<String> idsIn(GraphQlTester.Response response) {
        return response.path("games.edges[*].node.id").entityList(String.class).get();
    }
}
