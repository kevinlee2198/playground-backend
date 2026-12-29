package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sun.net.httpserver.HttpServer;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Points;
import com.wilton.playground.common.http.OutgoingRequests;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.dto.MapPlace;
import io.github.bucket4j.TimeMeter;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.locationtech.jts.geom.Point;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class MapSearchImplTest {

    private static final Long USER_ID = 7L;
    private static final String KEY = "a-key-for-tests";
    private static final String ASKED_ID = "5135a1";
    private static final String BODY = "text-of-the-answer";
    private static final String TEXT = "12 Private Lane";
    private static final Point NEAR = Points.at(41.87811, -87.62981);

    private final ManualTime time = new ManualTime();
    private final ObservationRegistry observations = ObservationRegistry.create();
    private MockRestServiceServer provider;
    private GeoapifyClient places;
    private MapSearchImpl mapSearch;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder =
                RestClient.builder().baseUrl(MapSearchImpl.BASE_URL).observationRegistry(observations);
        provider = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        places = MapSearchImpl.client(builder);
        mapSearch = new MapSearchImpl(places, places, KEY, new MapRequestLimits(time));
    }

    static ResponseCreator recorded(String line) {
        return withSuccess(new ClassPathResource("map-search/" + line + "-details.json"), MediaType.APPLICATION_JSON);
    }

    static ResponseCreator recordedSearch(String line) {
        return withSuccess(new ClassPathResource("map-search/" + line + "-search.json"), MediaType.APPLICATION_JSON);
    }

    private void answerWith(ResponseCreator answer) {
        provider.expect(manyTimes(), anything()).andRespond(answer);
    }

    @Nested
    class Answers {

        private static final Address NO_STREET = new Address(null, "Chicago", "Illinois", null, "United States");

        private static Stream<Arguments> recordedPlaces() {
            return Stream.of(
                    Arguments.of(
                            "07",
                            "way/209896673",
                            "Lakeview YMCA",
                            new Address(
                                    "3333 North Marshfield Avenue", "Chicago", "Illinois", "60657", "United States"),
                            41.9424167,
                            -87.6696055),
                    Arguments.of("02a", "relation/9900010", "Washington Park", NO_STREET, 41.7925338, -87.6181052),
                    Arguments.of(
                            "18",
                            "way/224317463",
                            "Starved Rock State Park Visitors Center",
                            new Address("160 stairs", "LaSalle County", "Illinois", "61373", "United States"),
                            41.3206732,
                            -88.9930295),
                    Arguments.of(
                            "11",
                            "node/150935202",
                            "Community Center",
                            new Address(null, "Simi Valley", "California", "90363", "United States"),
                            34.2691696,
                            -118.7375916));
        }

        @ParameterizedTest
        @MethodSource("recordedPlaces")
        void aRecordedAnswer_isReadWithItsObjectAddressAndPoint(
                String line, String object, String name, Address address, double latitude, double longitude) {
            answerWith(recorded(line));

            MapPlace place = mapSearch.findPlace(ASKED_ID, USER_ID).orElseThrow();

            assertThat(place.openMapObject()).isEqualTo(object);
            assertThat(place.name()).isEqualTo(name);
            assertThat(place.address()).isEqualTo(address);
            assertThat(place.point()).isEqualTo(Points.at(latitude, longitude));
        }

        @Test
        void theKindsTheAccessAndTheIdOfTheAnswer_areRead() {
            answerWith(recorded("16"));

            MapPlace place = mapSearch.findPlace(ASKED_ID, USER_ID).orElseThrow();

            assertThat(place.kinds()).containsExactly("access", "access.yes", "sport", "sport.pitch");
            assertThat(place.access()).containsExactlyInAnyOrder("permissive", "yes");
            assertThat(place.mapPlaceId()).startsWith("51fad997fa184b53c0").isNotEqualTo(ASKED_ID);
        }

        @Test
        void anotherSourceThanTheOpenMap_namesNoObject() {
            answerWith(withSuccess("""
                    { "features": [{ "properties": { "name": "A hall", "datasource":
                      { "sourcename": "another", "raw": { "osm_type": "w", "osm_id": 1 } } } }] }""", MediaType.APPLICATION_JSON));

            MapPlace place = mapSearch.findPlace(ASKED_ID, USER_ID).orElseThrow();

            assertThat(place.openMapObject()).isNull();
            assertThat(place.address()).isNull();
            assertThat(place.point()).isNull();
            assertThat(place.kinds()).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "null",
                    "{}",
                    "{ \"features\": null }",
                    "{ \"features\": [] }",
                    "{ \"features\": [null] }",
                    "{ \"features\": [{}] }",
                    "{ \"features\": [{ \"properties\": null }] }"
                })
        void anAnswerWithoutAPlace_isNoPlace(String answer) {
            answerWith(withSuccess(answer, MediaType.APPLICATION_JSON));

            assertThat(mapSearch.findPlace(ASKED_ID, USER_ID)).isEmpty();
        }

        @Test
        void anIdTheProviderRefuses_isNoPlace() {
            answerWith(withStatus(HttpStatus.BAD_REQUEST)
                    .body(new ClassPathResource("map-search/24-details.json"))
                    .contentType(MediaType.APPLICATION_JSON));

            assertThat(mapSearch.findPlace(ASKED_ID, USER_ID)).isEmpty();
        }

        @Test
        void anIdTheProviderDoesNotKnow_isNoPlace() {
            answerWith(withStatus(HttpStatus.NOT_FOUND));

            assertThat(mapSearch.findPlace(ASKED_ID, USER_ID)).isEmpty();
        }
    }

    @Nested
    class Searches {

        @Test
        void aRecordedAnswer_isReadInItsOrder_withTheKindsAddressAndPointOfEachPlace() {
            answerWith(recordedSearch("15"));

            List<MapPlace> found = mapSearch.search(TEXT, NEAR, USER_ID);

            assertThat(found)
                    .extracting(MapPlace::name)
                    .containsExactly(
                            "Soldier Field & Field Museum",
                            "Soldier Field",
                            "Soldier Field",
                            "Soldier Field Children's Garden",
                            "Soldier Field Pick-up/Drop-off");
            assertThat(found)
                    .extracting(MapPlace::kinds)
                    .containsExactly(
                            List.of("public_transport.bus"),
                            List.of("building.sport", "sport.stadium"),
                            List.of("sport.stadium"),
                            List.of("leisure.playground"),
                            List.of());
            assertThat(found)
                    .extracting(MapPlace::mapPlaceId)
                    .doesNotHaveDuplicates()
                    .doesNotContainNull();
            assertThat(found.getFirst().address())
                    .isEqualTo(new Address("East McFetridge Drive", "Chicago", "Illinois", "60605", "United States"));
            assertThat(found.getFirst().point().getX()).isBetween(-87.7, -87.6);
            assertThat(found.getFirst().point().getY()).isBetween(41.8, 41.9);
        }

        @Test
        void aStreetAddress_hasNoName() {
            answerWith(recordedSearch("20"));

            MapPlace address = mapSearch.search(TEXT, NEAR, USER_ID).getFirst();

            assertThat(address.name()).isNull();
            assertThat(address.address())
                    .isEqualTo(
                            new Address("121 North LaSalle Street", "Chicago", "Illinois", "60602", "United States"));
        }

        @Test
        void nothingFound_isAnEmptyList() {
            answerWith(recordedSearch("21"));

            assertThat(mapSearch.search(TEXT, NEAR, USER_ID)).isEmpty();
        }

        @Test
        void aPlaceThatIsMissingOrHalfThere_doesNotTakeTheOthersWithIt() {
            answerWith(withSuccess(
                    "{ \"results\": [null, {}, { \"category\": null, \"datasource\": null }, { \"name\": \"A hall\" }] }",
                    MediaType.APPLICATION_JSON));

            assertThat(mapSearch.search(TEXT, NEAR, USER_ID))
                    .extracting(MapPlace::name)
                    .containsExactly(null, null, "A hall");
        }

        @Test
        void aPointThatIsNotOnTheEarth_isLeftOut() {
            answerWith(withSuccess(
                    "{ \"results\": [{ \"lat\": -90, \"lon\": 180 }, { \"lat\": 90.1, \"lon\": 0 }, { \"lat\": 0, \"lon\": -180.1 },"
                            + " { \"lat\": \"NaN\", \"lon\": 0 }, { \"lat\": 0, \"lon\": 1e999 }] }",
                    MediaType.APPLICATION_JSON));

            assertThat(mapSearch.search(TEXT, NEAR, USER_ID))
                    .extracting(MapPlace::point)
                    .containsExactly(Points.at(-90.0, 180.0), null, null, null, null);
        }

        @ParameterizedTest
        @CsvSource({
            "41.87811, -87.62981, proximity%3A-87.63%2C41.88",
            "-0.001, 179.999, proximity%3A180.00%2C0.00",
        })
        void thePoint_isSentToAboutAKilometre_andTheTextAsOneValue(double latitude, double longitude, String bias) {
            provider.expect(requestTo("https://api.geoapify.com/v1/geocode/autocomplete?format=json&lang=en&limit=5"
                            + "&text=a%26apiKey%3Db%20%7Bc%7D&bias=" + bias + "&apiKey=" + KEY))
                    .andExpect(method(HttpMethod.GET))
                    .andRespond(recordedSearch("04"));

            assertThat(mapSearch.search("a&apiKey=b {c}", Points.at(latitude, longitude), USER_ID))
                    .hasSize(5);
            provider.verify();
        }

        @Test
        void withoutAPoint_theMapPrefersNoCountry() {
            provider.expect(requestTo("https://api.geoapify.com/v1/geocode/autocomplete?format=json&lang=en&limit=5"
                            + "&text=courts&bias=countrycode%3Anone&apiKey=" + KEY))
                    .andRespond(recordedSearch("04"));

            assertThat(mapSearch.search("courts", null, null)).hasSize(5);
            provider.verify();
        }

        @ParameterizedTest
        @EnumSource(Failure.class)
        void aFailure_saysOnlyThatTheMapCouldNotBeAsked_andIsLoggedWithoutTheTextThePointOrTheKey(
                Failure failure, CapturedOutput output) {
            answerWith(failure == Failure.OVER_THE_LIMIT ? recordedSearch("04") : failure.answer);
            for (int before = 1; before < failure.requests; before++) {
                mapSearch.search(TEXT, NEAR, USER_ID);
            }

            assertCannotBeAsked(output);
        }

        @ParameterizedTest
        @ValueSource(strings = {"null", "{}", "{ \"results\": null }", "[]"})
        void anAnswerWithoutAList_isAFailure(String answer, CapturedOutput output) {
            answerWith(withSuccess(answer, MediaType.APPLICATION_JSON));

            assertCannotBeAsked(output);
        }

        private void assertCannotBeAsked(CapturedOutput output) {
            assertThatThrownBy(() -> mapSearch.search(TEXT, NEAR, USER_ID))
                    .isInstanceOf(MapSearchFailedException.class)
                    .hasMessage(null)
                    .hasNoCause();
            assertThat(output.getAll().lines().filter(line -> line.contains(MapSearchImpl.class.getSimpleName())))
                    .isNotEmpty();
            assertThat(output.getAll())
                    .doesNotContain(KEY, TEXT, "41.87", "41.88", "87.62", "87.63", "geoapify.com", BODY, "Lincoln");
        }
    }

    @Test
    void theId_isSentAsOneValue_whateverItHolds() {
        provider.expect(requestTo(
                        "https://api.geoapify.com/v2/place-details?id=a%26apiKey%3Db%20%7Bc%7D&apiKey=" + KEY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(recorded("04"));

        assertThat(mapSearch.findPlace("a&apiKey=b {c}", USER_ID)).isPresent();
        provider.verify();
    }

    @Test
    void aMeasurementAndATrace_holdNeitherWhatWasAskedNorTheKey() {
        List<String> values = new CopyOnWriteArrayList<>();
        observations.observationConfig().observationHandler(new ObservationHandler<>() {
            @Override
            public void onStop(Observation.Context context) {
                context.getAllKeyValues().stream().map(KeyValue::getValue).forEach(values::add);
            }

            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }
        });
        provider.expect(anything()).andRespond(recorded("04"));
        provider.expect(anything()).andRespond(recordedSearch("04"));

        mapSearch.findPlace(ASKED_ID, USER_ID);
        mapSearch.search("somewhere", NEAR, USER_ID);

        assertThat(values)
                .contains(
                        "/v2/place-details?id={id}&apiKey={apiKey}",
                        "/v1/geocode/autocomplete?format=json&lang=en&limit=5&text={text}&bias={bias}&apiKey={apiKey}")
                .noneMatch(value ->
                        Stream.of(KEY, ASKED_ID, "somewhere", "41.8", "87.6").anyMatch(value::contains));
    }

    private enum Failure {
        NO_CONNECTION(withException(new IOException("https://api.geoapify.com/v2/place-details?apiKey=" + KEY)), 1),
        A_WRONG_KEY(withStatus(HttpStatus.UNAUTHORIZED).body(BODY), 1),
        TOO_MANY_REQUESTS(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(BODY), 1),
        BROKEN(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body(BODY), 1),
        NOT_JSON(withSuccess("{ \"features\": [" + BODY, MediaType.APPLICATION_JSON), 1),
        ANOTHER_KIND_OF_ANSWER(withSuccess(BODY, MediaType.TEXT_HTML), 1),
        A_REFUSED_ID(withStatus(HttpStatus.BAD_REQUEST).body(BODY), 1),
        OVER_THE_LIMIT(recorded("04"), 6);

        private final ResponseCreator answer;
        private final int requests;

        Failure(ResponseCreator answer, int requests) {
            this.answer = answer;
            this.requests = requests;
        }
    }

    @ParameterizedTest
    @EnumSource(value = Failure.class, names = "A_REFUSED_ID", mode = EnumSource.Mode.EXCLUDE)
    void aFailure_saysOnlyThatTheMapCouldNotBeAsked(Failure failure) {
        answerWith(failure.answer);
        for (int before = 1; before < failure.requests; before++) {
            mapSearch.findPlace(ASKED_ID, USER_ID);
        }

        assertThatThrownBy(() -> mapSearch.findPlace(ASKED_ID, USER_ID))
                .isInstanceOf(MapSearchFailedException.class)
                .hasMessage(null)
                .hasNoCause();
    }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void aFailure_isLoggedWithoutTheKeyTheIdTheAddressOrTheAnswer(Failure failure, CapturedOutput output) {
        answerWith(failure.answer);
        for (int request = 0; request < failure.requests; request++) {
            try {
                mapSearch.findPlace(ASKED_ID, USER_ID);
            } catch (MapSearchFailedException _) {
            }
        }

        assertThat(output.getAll().lines().filter(line -> line.contains(MapSearchImpl.class.getSimpleName())))
                .isNotEmpty();
        assertThat(output.getAll())
                .doesNotContain(KEY, ASKED_ID, "geoapify.com", BODY, "Lincoln School", "41.86857", "Harvard Street");
    }

    @Test
    void aStatus_isLogged(CapturedOutput output) {
        answerWith(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> mapSearch.findPlace(ASKED_ID, USER_ID));

        assertThat(output.getAll()).contains("(status 401)");
    }

    @Test
    void withoutAKey_nobodyIsAsked_andTheStartWarnsOnce(CapturedOutput output) {
        MapSearchImpl withoutKey = new MapSearchImpl(places, places, " ", new MapRequestLimits(time));

        for (int pick = 0; pick < 2; pick++) {
            assertThatThrownBy(() -> withoutKey.findPlace(ASKED_ID, USER_ID))
                    .isInstanceOf(MapSearchFailedException.class);
            assertThatThrownBy(() -> withoutKey.search(TEXT, NEAR, null)).isInstanceOf(MapSearchFailedException.class);
        }

        assertThat(output.getAll())
                .containsOnlyOnce("playground.map-search.api-key")
                .doesNotContain(ASKED_ID, TEXT, "41.87");
    }

    @Nested
    class Limits {

        @BeforeEach
        void answer() {
            answerWith(recorded("04"));
        }

        private void ask(Long userId, int times) {
            for (int i = 0; i < times; i++) {
                time.pass(Duration.ofMillis(200));
                assertThat(mapSearch.findPlace(ASKED_ID, userId)).isPresent();
            }
        }

        @Test
        void theWholeServer_asksFiveTimesASecond() {
            for (long userId = 1; userId <= 5; userId++) {
                assertThat(mapSearch.findPlace(ASKED_ID, userId)).isPresent();
            }

            assertThatThrownBy(() -> mapSearch.findPlace(ASKED_ID, 6L)).isInstanceOf(MapSearchFailedException.class);

            time.pass(Duration.ofSeconds(1));
            assertThat(mapSearch.findPlace(ASKED_ID, 6L)).isPresent();
        }

        @Test
        void aPerson_asksSixtyTimesAMinute_andSomebodyElseStillMay() {
            ask(USER_ID, 60);

            assertThatThrownBy(() -> ask(USER_ID, 30)).isInstanceOf(MapSearchFailedException.class);
            ask(8L, 1);
        }

        @Test
        void aPerson_asksThreeHundredTimesADay() {
            for (int minute = 0; minute < 5; minute++) {
                ask(USER_ID, 60);
                time.pass(Duration.ofMinutes(1));
            }

            assertThatThrownBy(() -> ask(USER_ID, 10)).isInstanceOf(MapSearchFailedException.class);

            time.pass(Duration.ofDays(1));
            ask(USER_ID, 1);
        }

        @Nested
        class OfSearches {

            @BeforeEach
            void answerSearches() {
                provider.reset();
                answerWith(recordedSearch("04"));
            }

            private void searchFor(Long userId, int times) {
                for (int i = 0; i < times; i++) {
                    time.pass(Duration.ofMillis(200));
                    assertThat(mapSearch.search(TEXT, NEAR, userId)).hasSize(5);
                }
            }

            @Test
            void aPerson_hasOneLimitForSearchingAndSaving() {
                searchFor(USER_ID, 60);

                assertThatThrownBy(() -> searchFor(USER_ID, 30)).isInstanceOf(MapSearchFailedException.class);
                assertThatThrownBy(() -> mapSearch.findPlace(ASKED_ID, USER_ID))
                        .isInstanceOf(MapSearchFailedException.class);
                searchFor(8L, 1);
            }

            @Test
            void allVisitorsTogether_searchSixtyTimesAMinute_andSomebodyWhoIsSignedInStillMay() {
                searchFor(null, 60);

                assertThatThrownBy(() -> searchFor(null, 30)).isInstanceOf(MapSearchFailedException.class);
                searchFor(USER_ID, 1);

                time.pass(Duration.ofMinutes(1));
                searchFor(null, 1);
            }

            @Test
            void allVisitorsTogether_searchAThousandTimesADay() {
                for (int search = 0; search < 1000; search++) {
                    time.pass(Duration.ofSeconds(1));
                    assertThat(mapSearch.search(TEXT, NEAR, null)).isNotEmpty();
                }

                assertThatThrownBy(() -> {
                            for (int search = 0; search < 50; search++) {
                                time.pass(Duration.ofSeconds(1));
                                mapSearch.search(TEXT, NEAR, null);
                            }
                        })
                        .isInstanceOf(MapSearchFailedException.class);

                time.pass(Duration.ofDays(1));
                searchFor(null, 1);
            }
        }
    }

    @Nested
    class TimeLimits {

        private static final Duration SHORT = Duration.ofMillis(300);

        @Test
        @Timeout(value = 60, unit = TimeUnit.SECONDS)
        void anAnswerThatDoesNotStart_isGivenUp() throws Exception {
            CountDownLatch over = new CountDownLatch(1);

            assertGivenUp(over, server -> server.createContext("/", exchange -> awaitQuietly(over)));
        }

        @Test
        @Timeout(value = 60, unit = TimeUnit.SECONDS)
        void anAnswerThatNeverEnds_isGivenUp_thoughItKeepsSending() throws Exception {
            CountDownLatch over = new CountDownLatch(1);

            assertGivenUp(
                    over,
                    server -> server.createContext("/", exchange -> {
                        exchange.getResponseHeaders().add("Content-Type", MediaType.APPLICATION_JSON_VALUE);
                        exchange.sendResponseHeaders(200, 0);
                        while (over.getCount() > 0) {
                            exchange.getResponseBody().write(" ".getBytes(StandardCharsets.UTF_8));
                            exchange.getResponseBody().flush();
                            pause(over);
                        }
                    }));
        }

        @Test
        @Timeout(value = 60, unit = TimeUnit.SECONDS)
        void aSearch_mayTakeLongerThanARequestById() throws Exception {
            CountDownLatch idGivenUp = new CountDownLatch(1);
            HttpServer server = started(created -> created.createContext("/", exchange -> {
                awaitQuietly(idGivenUp);
                byte[] answer = "{ \"results\": [] }".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, answer.length);
                exchange.getResponseBody().write(answer);
                exchange.close();
            }));
            try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
                MapSearchImpl patient = new MapSearchImpl(
                        clientOf(server, SHORT),
                        clientOf(server, Duration.ofSeconds(50)),
                        KEY,
                        new MapRequestLimits(time));
                Future<List<MapPlace>> found = pool.submit(() -> patient.search(TEXT, NEAR, USER_ID));

                assertThatThrownBy(() -> patient.findPlace(ASKED_ID, USER_ID))
                        .isInstanceOf(MapSearchFailedException.class);
                idGivenUp.countDown();

                assertThat(found.get()).isEmpty();
            } finally {
                idGivenUp.countDown();
                server.stop(0);
            }
        }

        private interface Setup {
            void on(HttpServer server);
        }

        private void assertGivenUp(CountDownLatch over, Setup setup) throws Exception {
            HttpServer server = started(setup);
            try {
                GeoapifyClient client = clientOf(server, SHORT);
                MapSearchImpl slow = new MapSearchImpl(client, client, KEY, new MapRequestLimits(time));

                assertThatThrownBy(() -> slow.findPlace(ASKED_ID, USER_ID))
                        .isInstanceOf(MapSearchFailedException.class);
            } finally {
                over.countDown();
                server.stop(0);
            }
        }

        private static HttpServer started(Setup setup) throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(task -> Thread.ofVirtual().start(task));
            setup.on(server);
            server.start();
            return server;
        }

        private static GeoapifyClient clientOf(HttpServer server, Duration limit) {
            return MapSearchImpl.client(RestClient.builder()
                    .baseUrl("http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":"
                            + server.getAddress().getPort())
                    .requestFactory(OutgoingRequests.answeringWithin(limit)));
        }

        private static void awaitQuietly(CountDownLatch over) {
            try {
                over.await(50, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

        private static void pause(CountDownLatch over) {
            try {
                over.await(20, TimeUnit.MILLISECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static class ManualTime implements TimeMeter {

        private long nanos;

        void pass(Duration duration) {
            nanos += duration.toNanos();
        }

        @Override
        public long currentTimeNanos() {
            return nanos;
        }

        @Override
        public boolean isWallClockBased() {
            return false;
        }
    }
}
