package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameLocationSearchIntegrationTest extends AbstractIntegrationTest {

    private static final double CENTER_LAT = 40.7128;
    private static final double CENTER_LNG = -74.0060;
    private static final double LAT_1KM = 40.7218;
    private static final double LAT_3KM = 40.7398;
    private static final double LAT_5KM = 40.7578;
    private static final double LAT_50KM = 41.1628;

    private static final AtomicInteger ADDRESS_COUNTER = new AtomicInteger();

    private String createGameWithLocation(HttpGraphQlTester tester, double lat, double lng) {
        return createGameAtCourt(tester, ADDRESS_COUNTER.incrementAndGet(), lat, lng);
    }

    private String createGameAtCourt(HttpGraphQlTester tester, int court, double lat, double lng) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE },
                            location: {
                              name: "Test Court %s",
                              address: { street: "%s Test St", city: "Test City", postalCode: "12345", country: "US" },
                              coordinates: { latitude: %s, longitude: %s }
                            }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), court, court, lat, lng))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createGameWithLocationNoCoordinates(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE },
                            location: {
                              name: "Test Court No Coords",
                              address: { street: "456 Elm St", city: "Test City", postalCode: "12345", country: "US" }
                            }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createGameWithoutLocation(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createTennisGameWithLocation(HttpGraphQlTester tester, double lat, double lng) {
        int seq = ADDRESS_COUNTER.incrementAndGet();
        return tester.document("""
                        mutation {
                          createGame(input: { tennis: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: SINGLES },
                            location: {
                              name: "Tennis Court %s",
                              address: { street: "%s Oak St", city: "Test City", postalCode: "12345", country: "US" },
                              coordinates: { latitude: %s, longitude: %s }
                            }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), seq, seq, lat, lng))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createPrivateGameWithLocation(HttpGraphQlTester tester, double lat, double lng) {
        int seq = ADDRESS_COUNTER.incrementAndGet();
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: PRIVATE,
                            location: {
                              name: "Private Court %s",
                              address: { street: "%s Secret St", city: "Test City", postalCode: "12345", country: "US" },
                              coordinates: { latitude: %s, longitude: %s }
                            }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), seq, seq, lat, lng))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class NearLocationFilter {

        private static final String USER_ID = "integ-location-filter";

        @Test
        void nearLocation_returnsGamesWithinRadius() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String near1 = createGameWithLocation(tester, LAT_1KM, CENTER_LNG);
            String near5 = createGameWithLocation(tester, LAT_5KM, CENTER_LNG);
            createGameWithLocation(tester, LAT_50KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                }
                              }, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(2)
                    .satisfies(ids -> assertThat(ids).containsExactlyInAnyOrder(near1, near5));
        }

        @Test
        void nearLocation_excludesGamesWithoutCoordinates() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-coords");

            createGameWithLocationNoCoordinates(tester);
            createGameWithoutLocation(tester);
            String withCoords = createGameWithLocation(tester, LAT_1KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                }
                              }, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(1)
                    .containsExactly(withCoords);
        }
    }

    @Nested
    class LocationInAList {

        private static final String USER_ID = "integ-location-shared";

        @Test
        void gamesAtOneCourt_eachShowIt() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            int sharedCourt = ADDRESS_COUNTER.incrementAndGet();
            int otherCourt = ADDRESS_COUNTER.incrementAndGet();
            createGameAtCourt(tester, sharedCourt, LAT_1KM, CENTER_LNG);
            createGameAtCourt(tester, sharedCourt, LAT_1KM, CENTER_LNG);
            createGameAtCourt(tester, otherCourt, LAT_3KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: { organizedByMe: true }, first: 10) {
                                edges { node { location { name } } }
                              }
                            }
                            """)
                    .execute()
                    .path("games.edges[*].node.location.name")
                    .entityList(String.class)
                    .satisfies(names -> assertThat(names)
                            .containsExactlyInAnyOrder(
                                    "Test Court " + sharedCourt,
                                    "Test Court " + sharedCourt,
                                    "Test Court " + otherCourt));
        }
    }

    @Nested
    class DistanceSort {

        private static final String USER_ID = "integ-location-sort";

        @Test
        void distanceAsc_ordersNearestFirst() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String at1km = createGameWithLocation(tester, LAT_1KM, CENTER_LNG);
            String at5km = createGameWithLocation(tester, LAT_5KM, CENTER_LNG);
            String at3km = createGameWithLocation(tester, LAT_3KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                }
                              }, sort: [{ field: DISTANCE, direction: ASC }], first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .containsExactly(at1km, at3km, at5km);
        }
    }

    @Nested
    class EdgeDistance {

        private static final String USER_ID = "integ-location-edge-dist";

        @Test
        void edgeDistance_populatedWithNearLocation() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            createGameWithLocation(tester, LAT_1KM, CENTER_LNG);
            createGameWithLocation(tester, LAT_3KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                }
                              }, first: 10) {
                                edges {
                                  distance
                                  node { id }
                                }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].distance")
                    .entityList(Double.class)
                    .satisfies(distances -> assertThat(distances)
                            .isNotEmpty()
                            .allSatisfy(d -> assertThat(d).isNotNull().isPositive()));
        }

        @Test
        void edgeDistance_nullWithoutNearLocation() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-near");

            createGameWithLocation(tester, LAT_1KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                sportType: BASKETBALL
                              }, first: 10) {
                                edges {
                                  distance
                                  node { id }
                                }
                              }
                            }
                            """).execute().path("games.edges[0].distance").valueIsNull();
        }
    }

    @Nested
    class DistanceSortValidation {

        private static final String USER_ID = "integ-location-sort-valid";

        @Test
        void distanceSortWithoutNearLocation_returnsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            createGameWithLocation(tester, LAT_1KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                sportType: BASKETBALL
                              }, sort: [{ field: DISTANCE, direction: ASC }], first: 10) {
                                edges { node { id } }
                              }
                            }
                            """).execute().errors().satisfy(errors -> {
                assertThat(errors).isNotEmpty();
                assertThat(errors)
                        .anyMatch(e -> "BAD_REQUEST".equals(e.getExtensions().get("classification")));
            });
        }
    }

    @Nested
    class NearLocationWithOtherFilters {

        private static final String USER_ID = "integ-location-compose";

        @Test
        void nearLocation_composesWithSportTypeFilter() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String basketball = createGameWithLocation(tester, LAT_1KM, CENTER_LNG);
            createTennisGameWithLocation(tester, LAT_1KM, CENTER_LNG);

            tester.document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                },
                                sportType: BASKETBALL
                              }, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(1)
                    .containsExactly(basketball);
        }
    }

    @Nested
    class CerbosVisibility {

        private static final String USER_ID = "integ-location-cerbos";

        @Test
        void privateGame_notVisibleToAnonymous() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            createPrivateGameWithLocation(tester, LAT_1KM, CENTER_LNG);
            String publicGame = createGameWithLocation(tester, LAT_3KM, CENTER_LNG);

            graphQlTester
                    .document("""
                            query {
                              games(input: {
                                nearLocation: {
                                  latitude: %s,
                                  longitude: %s,
                                  radiusMeters: 10000
                                }
                              }, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(CENTER_LAT, CENTER_LNG))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(1)
                    .containsExactly(publicGame);
        }
    }

    @Nested
    class KeysetPagination {

        private static final String USER_ID = "integ-location-page";

        @Test
        void paginationWithDistanceSort() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String g1 = createGameWithLocation(tester, 40.7138, CENTER_LNG);
            String g2 = createGameWithLocation(tester, 40.7168, CENTER_LNG);
            String g3 = createGameWithLocation(tester, 40.7218, CENTER_LNG);
            String g4 = createGameWithLocation(tester, 40.7398, CENTER_LNG);
            String g5 = createGameWithLocation(tester, 40.7578, CENTER_LNG);

            String nearLocationQuery = """
                    query($after: String) {
                      games(input: {
                        nearLocation: {
                          latitude: %s,
                          longitude: %s,
                          radiusMeters: 10000
                        }
                      }, sort: [{ field: DISTANCE, direction: ASC }], first: 2, after: $after) {
                        edges { node { id } }
                        pageInfo {
                          hasNextPage
                          endCursor
                        }
                      }
                    }
                    """.formatted(CENTER_LAT, CENTER_LNG);

            tester.document(nearLocationQuery)
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(2)
                    .containsExactly(g1, g2)
                    .path("games.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);

            String cursor1 = tester.document(nearLocationQuery)
                    .execute()
                    .path("games.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            tester.document(nearLocationQuery)
                    .variable("after", cursor1)
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(2)
                    .containsExactly(g3, g4)
                    .path("games.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);

            String cursor2 = tester.document(nearLocationQuery)
                    .variable("after", cursor1)
                    .execute()
                    .path("games.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            tester.document(nearLocationQuery)
                    .variable("after", cursor2)
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .hasSize(1)
                    .containsExactly(g5)
                    .path("games.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }
}
