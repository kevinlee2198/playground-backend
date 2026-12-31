package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Points;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.MapSearch;
import com.wilton.playground.core.service.dto.MapPlace;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(OutputCaptureExtension.class)
class MapPickIntegrationTest extends AbstractVenueIntegrationTest {

    private static final String ID = "asked-1";
    private static final String COURTS = "Beach Courts";
    private static final double LATITUDE = 34.05;
    private static final double LONGITUDE = -118.24;
    private static final String VENUES_OF_ALL_SENT = "SELECT venue_id FROM (SELECT venue_id FROM game"
            + " WHERE source_series_id IS NULL UNION ALL SELECT venue_id FROM game_series) sent"
            + " WHERE venue_id IS NOT NULL";
    private static final String OWN_PLACES_OF_ALL_SENT = "SELECT place_name FROM (SELECT place_name FROM game"
            + " WHERE source_series_id IS NULL UNION ALL SELECT place_name FROM game_series) sent"
            + " WHERE place_name IS NOT NULL";
    private static final String PLACES_GAMES_ARE_AT = "SELECT DISTINCT venue_id, place_name FROM game";

    @MockitoBean
    private MapSearch mapSearch;

    private final List<Boolean> askedInATransaction = new CopyOnWriteArrayList<>();

    @AfterEach
    void theMapWasNeverAskedInATransaction() {
        assertThat(askedInATransaction).doesNotContain(true);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aPick_becomesAVenue_andTheNextPickOfItAsksNobody(Way way) {
        answer(ID, courts("answered-1", "way/1"));
        String first = call(way);
        String second = call(way);

        change(owner, first.formatted(pick(ID)));
        change(owner, second.formatted(pick(ID)));

        Long venue = jdbcTemplate.queryForObject("SELECT id FROM venue", Long.class);
        assertThat(jdbcTemplate.queryForList(VENUES_OF_ALL_SENT, Long.class)).containsExactly(venue, venue);
        assertThat(jdbcTemplate.queryForList(OWN_PLACES_OF_ALL_SENT, String.class))
                .isEmpty();
        assertThat(jdbcTemplate.queryForList(PLACES_GAMES_ARE_AT))
                .singleElement()
                .satisfies(place ->
                        assertThat(place).containsEntry("venue_id", venue).containsEntry("place_name", null));
        verify(mapSearch, times(1)).findPlace(ID, owner.id());
    }

    @Test
    void theVenue_hasTheNameTheAddressAndThePointOfTheMap_notThoseOfTheRequest() {
        answer(ID, courts("answered-1", "way/1"));

        Map<String, Object> game = read(owner.tester(), created(pick(ID) + ", court: \"Court 3\""));

        Map<String, Object> address = new HashMap<>(Map.of(
                "street",
                "1 Ocean Drive",
                "city",
                "Los Angeles",
                "state",
                "California",
                "postalCode",
                "90001",
                "country",
                "United States"));
        assertThat(game).containsEntry("court", "Court 3").containsEntry("timeZone", LOS_ANGELES);
        assertThat(map(map(game.get("place")).get("venue")))
                .containsEntry("name", COURTS)
                .containsEntry("address", address)
                .containsEntry("coordinates", Map.of("latitude", LATITUDE, "longitude", LONGITUDE));
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void whenTheMapCannotBeAsked_theGameIsSavedAtThePlaceThatWasSent(Way way) {
        when(mapSearch.findPlace(anyString(), any())).thenThrow(new MapSearchFailedException());
        String call = call(way);

        change(owner, call.formatted(pick(ID)));

        assertThat(jdbcTemplate.queryForList(OWN_PLACES_OF_ALL_SENT, String.class))
                .containsExactly("What the client says");
        assertThat(jdbcTemplate.queryForList(PLACES_GAMES_ARE_AT))
                .singleElement()
                .satisfies(place -> assertThat(place)
                        .containsEntry("venue_id", null)
                        .containsEntry("place_name", "What the client says"));
        assertThat(venues()).isZero();
    }

    @Test
    void whenAVenueCannotBeMade_theGamesAreSavedAtThePlaceThatWasSent(CapturedOutput output) {
        answer("the-database-refuses", place("Beach\0Courts", "way/1", "sport.pitch"));
        answer("a-kind-is-missing", place(COURTS, "way/2", null));

        for (String id : List.of("the-database-refuses", "a-kind-is-missing")) {
            change(owner, createCall(GameVisibility.PUBLIC).formatted(pick(id)));
            assertThat(schedule(List.of(pick(id), "court: null")))
                    .hasSize(2)
                    .containsOnly("CreateScheduledGameResponse");
        }

        assertThat(jdbcTemplate.queryForList(OWN_PLACES_OF_ALL_SENT, String.class))
                .hasSize(4)
                .containsOnly("What the client says");
        assertThat(venues()).isZero();
        assertThat(output.getAll())
                .contains("A place on the map did not become a venue")
                .doesNotContain("Beach", "Ocean Drive", "the-database-refuses", "a-kind-is-missing");
    }

    @Test
    void aPlaceThatIsNoVenue_staysTheGamesOwn_alsoWhenTheClientSendsItsId() {
        answer("a-street-address", place(null, "way/2", "building.residential"));
        answer("a-nameless-pitch", place(null, "way/3", "sport.pitch"));
        answer("a-restaurant", place("Beach Grill", "way/4", "catering.restaurant"));
        when(mapSearch.findPlace(eq("refused"), any())).thenReturn(Optional.empty());

        for (String id : List.of("a-street-address", "a-nameless-pitch", "a-restaurant", "refused")) {
            Map<String, Object> place =
                    map(read(owner.tester(), created(pick(id))).get("place"));
            assertThat(place).containsEntry("name", "What the client says").containsEntry("venue", null);
        }
        assertThat(venues()).isZero();
    }

    @Test
    void oneObjectUnderAChangedId_isTheSameVenue_andBothIdsLeadToIt() {
        answer(ID, courts("answered-1", "way/1"));
        answer("asked-2", courts("answered-2", "way/1"));

        String venue = venueOf(created(pick(ID)));

        assertThat(venueOf(created(pick("asked-2")))).isEqualTo(venue);
        for (String known : List.of(ID, "asked-2", "answered-1", "answered-2")) {
            assertThat(venueOf(created(pick(known)))).isEqualTo(venue);
        }
        verify(mapSearch, times(2)).findPlace(any(), any());
    }

    @Test
    void oneIdWhoseObjectChanged_isTheSameVenue() {
        answer(ID, courts("answered-1", "way/1"));
        answer("asked-2", courts("answered-1", "way/9"));
        answer("asked-3", courts("answered-3", "way/9"));

        String venue = venueOf(created(pick(ID)));

        assertThat(venueOf(created(pick("asked-2")))).isEqualTo(venue);
        assertThat(venueOf(created(pick("asked-3")))).isEqualTo(venue);
    }

    @Test
    void idsThatLeadToTwoVenues_giveTheOlderOne_andStayWhereTheyAre() {
        answer(ID, courts("answered-1", "way/1"));
        answer("asked-2", courts("answered-2", "way/2"));
        answer("asked-3", courts("answered-1", "way/2"));
        String older = venueOf(created(pick(ID)));
        String newer = venueOf(created(pick("asked-2")));

        assertThat(venueOf(created(pick("asked-3")))).isEqualTo(older).isNotEqualTo(newer);
        assertThat(venueOf(created(pick("asked-2")))).isEqualTo(newer);
    }

    @Test
    void twoPlacesOfOneName_stayTwoVenues() {
        answer(ID, courts("answered-1", "way/1"));
        answer("asked-2", courts("answered-2", "way/2"));

        assertThat(venueOf(created(pick(ID)))).isNotEqualTo(venueOf(created(pick("asked-2"))));
    }

    @Test
    void twoPeopleWhoPickANewPlaceAtTheSameMoment_getOneVenue() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 10; round++) {
                String object = "way/" + round;
                String ownersId = "asked-in-round-" + round;
                String strangersId = round % 2 == 0 ? ownersId : "changed-in-round-" + round;
                CyclicBarrier bothAsked = new CyclicBarrier(2);
                doAnswer(asked -> {
                            bothAsked.await(30, TimeUnit.SECONDS);
                            return Optional.of(courts("answer-to-" + asked.getArgument(0), object));
                        })
                        .when(mapSearch)
                        .findPlace(any(), any());

                List<Future<String>> answers = Map.of(owner, ownersId, stranger, strangersId).entrySet().stream()
                        .map(picked -> pool.submit(() -> mutationTypename(
                                picked.getKey(),
                                createCall(GameVisibility.PUBLIC).formatted(pick(picked.getValue())))))
                        .toList();

                for (Future<String> answer : answers) {
                    assertThat(answer.get(30, TimeUnit.SECONDS)).isEqualTo("CreateGameResponse");
                }
                assertThat(venues()).isEqualTo(round + 1);
            }
        }
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM (SELECT venue_id FROM game GROUP BY venue_id HAVING count(*) = 2) pairs",
                        Long.class))
                .isEqualTo(10);
    }

    @Test
    void fiftyScheduledGamesAtOneNewPlace_askOnce() {
        answer(ID, courts("answered-1", "way/1"));

        assertThat(schedule(Collections.nCopies(50, pick(ID)))).hasSize(50).containsOnly("CreateScheduledGameResponse");

        assertThat(jdbcTemplate.queryForList(VENUES_OF_ALL_SENT, Long.class)).hasSize(50);
        assertThat(venues()).isEqualTo(1);
        verify(mapSearch, times(1)).findPlace(any(), any());
    }

    @Test
    void afterAFailure_theOtherGamesOfTheBatchAskNoMore_andAKnownPlaceIsStillItsVenue() {
        answer(ID, courts("answered-1", "way/1"));
        String venue = venueOf(created(pick(ID)));
        when(mapSearch.findPlace(eq("asked-2"), any())).thenThrow(new MapSearchFailedException());

        assertThat(schedule(List.of(
                        pick("asked-2"),
                        pick("asked-3"),
                        pick(ID),
                        "place: { own: { name: \"A yard\" } }",
                        "court: null")))
                .hasSize(5)
                .containsOnly("CreateScheduledGameResponse");

        assertThat(jdbcTemplate.queryForList(VENUES_OF_ALL_SENT, String.class)).containsExactly(venue, venue);
        assertThat(jdbcTemplate.queryForList(OWN_PLACES_OF_ALL_SENT, String.class))
                .containsExactlyInAnyOrder("What the client says", "What the client says", "A yard");
        verify(mapSearch, never()).findPlace(eq("asked-3"), any());
    }

    @Test
    void aBatchThatIsTooLarge_asksNobody() {
        List<String> places =
                IntStream.range(0, 51).mapToObj(row -> pick("asked-" + row)).toList();

        assertThat(mutationTypename(owner, batch(places))).isEqualTo("BatchCapExceededError");

        assertThat(mockingDetails(mapSearch).getInvocations()).isEmpty();
    }

    @Test
    void aVisitor_neverCausesARequestToTheMap() {
        graphQlTester
                .document("mutation { " + createCall(GameVisibility.PUBLIC).formatted(pick(ID)) + " { __typename } }")
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty());

        assertThat(mockingDetails(mapSearch).getInvocations()).isEmpty();
    }

    private List<String> schedule(List<String> places) {
        Account patientOwner = new Account(
                owner.tester()
                        .mutate()
                        .webTestClient(client -> client.responseTimeout(Duration.ofSeconds(60)))
                        .build(),
                owner.id());
        Map<String, Object> answer = mutation(
                patientOwner,
                batch(places),
                "... on CreateScheduledGamesBatchResponse { results { result { __typename } } }");
        return ((List<?>) answer.get("results"))
                .stream()
                        .map(row -> (String) map(map(row).get("result")).get("__typename"))
                        .toList();
    }

    private String batch(List<String> places) {
        String game = scheduledGame();
        return "createScheduledGames(input: { games: "
                + places.stream().map(game::formatted).toList() + " })";
    }

    private void answer(String mapPlaceId, MapPlace place) {
        when(mapSearch.findPlace(eq(mapPlaceId), any())).thenAnswer(_ -> {
            askedInATransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return Optional.of(place);
        });
    }

    private static MapPlace courts(String answeredId, String object) {
        return new MapPlace(
                answeredId,
                object,
                COURTS,
                new Address("1 Ocean Drive", "Los Angeles", "California", "90001", "United States"),
                Points.at(LATITUDE, LONGITUDE),
                List.of("sport", "sport.pitch"),
                List.of());
    }

    private static MapPlace place(String name, String object, String kind) {
        return new MapPlace(
                "answered-" + object,
                object,
                name,
                new Address("1 Ocean Drive", "Los Angeles", "California", "90001", "United States"),
                Points.at(LATITUDE, LONGITUDE),
                Collections.singletonList(kind),
                List.of());
    }

    private static String pick(String mapPlaceId) {
        return """
                place: { map: { mapPlaceId: "%s", place: {
                  name: "What the client says", address: { city: "Another City", country: "US" }
                  coordinates: { latitude: 40.71, longitude: -74.0 }
                } } }""".formatted(mapPlaceId);
    }

    private String venueOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT venue_id FROM game WHERE id = ?", String.class, Long.valueOf(gameId));
    }

    private long venues() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM venue", Long.class);
    }
}
