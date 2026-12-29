package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Points;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.MapSearch;
import com.wilton.playground.core.service.dto.MapPlace;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.locationtech.jts.geom.Point;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(OutputCaptureExtension.class)
class PlaceSearchIntegrationTest extends AbstractVenueIntegrationTest {

    private static final double LATITUDE = 34.05;
    private static final double LONGITUDE = -118.24;
    private static final Map<String, Object> HERE = Map.of("latitude", LATITUDE, "longitude", LONGITUDE);
    private static final String PITCH = "sport.pitch";

    @MockitoBean
    private MapSearch mapSearch;

    private final List<Boolean> askedInATransaction = new CopyOnWriteArrayList<>();

    @AfterEach
    void theMapWasNeverAskedInATransaction() {
        assertThat(askedInATransaction).doesNotContain(true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"garage", "side str", "SPRINGFIELD", "springfield garage", "mikes"})
    void aPlaceUsedBefore_isFoundByItsNameStreetOrCity_onlyByTheOwnerOfTheGame(String text) {
        String gameId = created(own("Mike's Garage", "5 Side Street", "Springfield") + ", court: \"Back door\"");
        addPlayer(gameId, stranger);
        change(owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, stranger.id()));

        assertThat(search(owner.tester(), text)).singleElement().satisfies(suggestion -> {
            assertThat(suggestion).containsEntry("mapPlaceId", null);
            assertThat(map(suggestion.get("place"))).containsEntry("name", "Mike's Garage");
        });
        assertThat(search(stranger.tester(), text)).isEmpty();
        assertThat(search(graphQlTester, text)).isEmpty();
    }

    @Test
    void placesUsedBefore_areTheLatestThree_eachOnce() {
        String oldest = created(own("Yard One", "1 Street", "Springfield"));
        created(own("Yard Two", "2 Street", "Springfield"));
        created(own("Yard Three", "3 Street", "Springfield") + ", court: \"A\"");
        created(own("Yard Three", "3 Street", "Springfield") + ", court: \"B\"");
        String moved = created(own("Yard Four", "4 Street", "Springfield"));
        jdbcTemplate.update(
                "UPDATE game SET start_date = start_date - interval '1 day' WHERE id = ?", Long.valueOf(moved));

        assertThat(namesFor(owner.tester(), "yard")).containsExactly("Yard Three", "Yard Two", "Yard One");

        jdbcTemplate.update(
                "UPDATE game SET start_date = start_date - interval '2 days' WHERE id = ?", Long.valueOf(oldest));

        assertThat(namesFor(owner.tester(), "yard")).containsExactly("Yard Three", "Yard Two", "Yard Four");
    }

    @Test
    void aVenue_isOfferedOnlyToWhoeverMaySeeAGameThere() {
        String hall = venue("Beach Hall", LATITUDE, LONGITUDE);
        venue("Beach Hall Without Games", LATITUDE, LONGITUDE);
        String gameId = created(at(hall), GameVisibility.PRIVATE);
        Account player = account("venue-player");
        addPlayer(gameId, player);

        assertThat(venuesFor(player.tester(), "beach")).containsExactly(hall);
        assertThat(venuesFor(owner.tester(), "beach")).containsExactly(hall);
        assertThat(venuesFor(stranger.tester(), "beach")).isEmpty();
        assertThat(venuesFor(graphQlTester, "beach")).isEmpty();

        change(owner, "updateGame(input: { id: %s, visibility: PUBLIC })".formatted(gameId));

        assertThat(venuesFor(stranger.tester(), "beach")).containsExactly(hall);
        assertThat(venuesFor(graphQlTester, "beach")).containsExactly(hall);
    }

    @Test
    void aVenueOfALoggedGame_isOfferedOnlyToThePeopleInIt() {
        String hall = venue("Beach Hall", LATITUDE, LONGITUDE);
        makeMutualFollows(owner.tester(), stranger.tester());
        Map<String, Object> logged = mutation(
                owner,
                "logGame(input: "
                        + input(
                                UUID.randomUUID(),
                                GameVisibility.PUBLIC,
                                TENNIS_SINGLES,
                                yesterdayInChicago(),
                                side(owner, me(), null),
                                side(owner, player(stranger), null),
                                at(hall))
                        + ")",
                "... on LogGameResponse { game { id } }");
        assertThat(logged).containsEntry("__typename", "LogGameResponse");

        assertThat(venuesFor(stranger.tester(), "beach")).containsExactly(hall);
        assertThat(venuesFor(account("venue-outsider").tester(), "beach")).isEmpty();
        assertThat(venuesFor(graphQlTester, "beach")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aVenueWhoseOnlyGamesAreOfSomebodyInABlock_isNotOffered_unlessTheViewerPlaysThere(boolean blockedByTheOwner) {
        String hall = venue("Beach Hall", LATITUDE, LONGITUDE);
        String gameId = created(at(hall));
        assertThat(venuesFor(stranger.tester(), "beach")).containsExactly(hall);

        if (blockedByTheOwner) {
            block(owner, stranger);
        } else {
            block(stranger, owner);
        }

        assertThat(venuesFor(stranger.tester(), "beach")).isEmpty();
        assertThat(venuesFor(graphQlTester, "beach")).containsExactly(hall);

        jdbcTemplate.update(
                "INSERT INTO individual_participant (game_id, side_number, user_id) VALUES (?, 1, ?)",
                Long.valueOf(gameId),
                stranger.id());
        assertThat(venuesFor(stranger.tester(), "beach")).containsExactly(hall);
    }

    @Test
    void aVenueWithOneGameOfSomebodyInABlockAndAPrivateGameOfSomebodyElse_isNotOffered() {
        String hall = venue("Beach Hall", LATITUDE, LONGITUDE);
        created(at(hall));
        change(account("venue-third"), createCall(GameVisibility.PRIVATE).formatted(at(hall)));
        assertThat(venuesFor(stranger.tester(), "beach")).containsExactly(hall);

        block(stranger, owner);

        assertThat(venuesFor(stranger.tester(), "beach")).isEmpty();
    }

    @Test
    void venues_comeNearestFirst_andFiveAtMost() {
        List<String> byDistance = new ArrayList<>();
        for (int hall : new int[] {5, 3, 0, 4, 2, 1}) {
            created(at(venue("Hall " + (9 - hall), LATITUDE + hall * 0.1, LONGITUDE)));
        }
        for (int hall = 0; hall < 5; hall++) {
            byDistance.add("Hall " + (9 - hall));
        }

        assertThat(namesFor(stranger.tester(), "hall")).containsExactlyElementsOf(byDistance);
        assertThat(names(search(stranger.tester(), "hall", null)))
                .containsExactly("Hall 4", "Hall 5", "Hall 6", "Hall 7", "Hall 8");
    }

    @Test
    void aVenue_isFoundWhenEveryWordTypedBeginsAWordOfItsName() {
        String hall = venue("São Paulo Beach-Volleyball Courts", LATITUDE, LONGITUDE);
        created(at(hall));

        for (String text : List.of("be", "courts sao", "Beach volley", "b c", "%be_")) {
            assertThat(venuesFor(graphQlTester, text)).as(text).containsExactly(hall);
        }
        for (String text : List.of("each", "beach soccer", "test city", "100% beach")) {
            assertThat(venuesFor(graphQlTester, text)).as(text).isEmpty();
        }
    }

    @Test
    void aPlaceOfTheMapWhoseIdIsKnown_isItsVenue_andStandsOnce() {
        when(mapSearch.findPlace(eq("asked-1"), any()))
                .thenReturn(Optional.of(new MapPlace(
                        "answered-1", "way/1", "Beach Courts", address("1 Ocean Drive"), here(), kinds(), List.of())));
        created(
                "place: { map: { mapPlaceId: \"asked-1\", place: { name: \"Beach Courts\" } } }, court: \"2\"",
                GameVisibility.PUBLIC);
        String venue = jdbcTemplate.queryForObject("SELECT id FROM venue", String.class);
        theMapFinds(
                found("other", "Beach Courts East", "2 Ocean Drive", PITCH),
                found("asked-1", "The Name On The Map", "1 Ocean Drive", PITCH),
                found("answered-1", "The Name On The Map", "1 Ocean Drive", PITCH));

        for (HttpGraphQlTester reader : List.of(owner.tester(), stranger.tester(), graphQlTester)) {
            assertThat(search(reader, "beach courts"))
                    .satisfiesExactly(
                            known -> {
                                assertThat(known).containsEntry("mapPlaceId", null);
                                assertThat(map(map(known.get("place")).get("venue")))
                                        .containsEntry("id", venue)
                                        .containsEntry("name", "Beach Courts");
                            },
                            fromTheMap -> assertThat(fromTheMap).containsEntry("mapPlaceId", "other"));
        }
        assertThat(search(graphQlTester, "ocean drive"))
                .extracting(PlaceSearchIntegrationTest::venueOf)
                .containsExactly(null, venue);
    }

    @Test
    void theList_holdsPlacesUsedBefore_thenVenues_thenTheMapInItsOwnOrder() {
        created(own("Beach House", "9 Side Street", "Springfield"));
        change(stranger, createCall(GameVisibility.PUBLIC).formatted(at(venue("Beach Hall", LATITUDE, LONGITUDE))));
        theMapFinds(
                found("map-2", "Zuma Beach Courts", "2 Ocean Drive", PITCH),
                found("map-1", "Alamo Beach Courts", "1 Ocean Drive", PITCH));

        assertThat(namesFor(owner.tester(), "beach"))
                .containsExactly("Beach House", "Beach Hall", "Zuma Beach Courts", "Alamo Beach Courts");
        assertThat(namesFor(graphQlTester, "beach"))
                .containsExactly("Beach Hall", "Zuma Beach Courts", "Alamo Beach Courts");
        verify(mapSearch).search("beach", here(), owner.id());
        verify(mapSearch).search("beach", here(), null);
    }

    @Test
    void aPlaceOfTheMap_hasAnIdOnlyWhenItMayBecomeAVenue() {
        theMapFinds(
                found("a-court", "Beach Courts", "1 Ocean Drive", PITCH),
                found("a-home", null, "121 North Street", "building.residential"),
                found("a-bar", "Beach Grill", "3 Ocean Drive", "catering.bar"),
                found("a-nameless-court", null, "4 Ocean Drive", PITCH),
                found("a-town", "Los Angeles", null, "administrative"));

        List<Map<String, Object>> found = search(graphQlTester, "beach");

        assertThat(found)
                .extracting(suggestion -> suggestion.get("mapPlaceId"))
                .containsExactly("a-court", null, null, null, null);
        assertThat(map(found.getFirst().get("place")))
                .containsEntry("name", "Beach Courts")
                .containsEntry("coordinates", HERE)
                .containsEntry("venue", null);
        assertThat(map(map(found.get(1).get("place")).get("address")))
                .containsEntry("street", "121 North Street")
                .containsEntry("city", "Los Angeles")
                .containsEntry("country", "United States");
        assertThat(map(found.getLast().get("place"))).containsEntry("name", null);
    }

    @Test
    void aPlaceUsedBeforeThatTheMapAlsoFinds_standsOnce_andCanStillBecomeAVenue() {
        created("""
                place: { own: { name: "Beach Courts"
                  address: { street: "1 Ocean Drive", city: "Los Angeles", country: "United States" }
                  coordinates: { latitude: %s, longitude: %s } } }""".formatted(LATITUDE, LONGITUDE));
        theMapFinds(
                found("other", "Beach Grill", "3 Ocean Drive", "catering.bar"),
                found("a-court", "Beach Courts", "1 Ocean Drive", PITCH));

        List<Map<String, Object>> found = search(owner.tester(), "beach");

        assertThat(names(found)).containsExactly("Beach Courts", "Beach Grill");
        assertThat(found.getFirst()).containsEntry("mapPlaceId", "a-court");
    }

    @Test
    void aPlaceTheMapFindsTwice_standsOnce_withTheFirstId() {
        theMapFinds(
                found("a-court", "Beach Courts", "1 Ocean Drive", PITCH),
                found("the-same-court", "Beach Courts", "1 Ocean Drive", PITCH),
                found("the-house-there", "Beach Courts", "1 Ocean Drive", "building"));

        assertThat(search(graphQlTester, "beach"))
                .singleElement()
                .satisfies(suggestion -> assertThat(suggestion).containsEntry("mapPlaceId", "a-court"));
    }

    @Test
    void ofAPlaceOfTheMap_onlyWhatAGameCanBeSavedWith_isOffered() {
        String tooLong = "x".repeat(201);
        theMapFinds(
                new MapPlace("no-address", null, "Nowhere", null, here(), kinds(), List.of()),
                new MapPlace(null, null, null, null, null, List.of(), List.of()),
                inCity("too-long-a-city", "Beach Courts", tooLong, "90001"),
                inCity("too-long-a-code", "Beach Courts", "Los Angeles", "90001;".repeat(5)),
                found(null, tooLong, "1 Ocean Drive", PITCH));

        List<Map<String, Object>> found = search(graphQlTester, "beach");

        assertThat(names(found)).containsExactly("Beach Courts", null);
        assertThat(map(map(found.getFirst().get("place")).get("address"))).containsEntry("postalCode", null);
        assertThat(found)
                .extracting(suggestion -> suggestion.get("mapPlaceId"))
                .containsExactly("too-long-a-code", null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void whenTheMapFails_theOtherPlacesAreStillThere(boolean inAnUnexpectedWay, CapturedOutput output) {
        created(own("Beach House", "9 Side Street", "Springfield"));
        change(stranger, createCall(GameVisibility.PUBLIC).formatted(at(venue("Beach Hall", LATITUDE, LONGITUDE))));
        when(mapSearch.search(any(), any(), any()))
                .thenThrow(
                        inAnUnexpectedWay
                                ? new IllegalStateException("beach near 34.05")
                                : new MapSearchFailedException());

        Map<String, Object> answer = answer(owner.tester(), "beach", HERE);

        assertThat(answer).containsEntry("mapFailed", true);
        assertThat(names(suggestionsOf(answer))).containsExactly("Beach House", "Beach Hall");
        assertThat(output.getAll()).doesNotContain("beach near", "34.05", "Side Street", "Beach H");
        if (inAnUnexpectedWay) {
            assertThat(output.getAll()).contains(IllegalStateException.class.getName());
        }
    }

    @Test
    void anIdTheDatabaseRefuses_doesNotFailTheSearch() {
        created(at(venue("Beach Hall", LATITUDE, LONGITUDE)));
        theMapFinds(found("a\0b", "Beach Courts", "1 Ocean Drive", PITCH));

        Map<String, Object> answer = answer(graphQlTester, "beach", HERE);

        assertThat(answer).containsEntry("mapFailed", true);
        assertThat(names(suggestionsOf(answer))).containsExactly("Beach Hall");
    }

    @Test
    void theServersOwnPlacesAnswerFromTwoLetters_andTheMapFromFour() {
        created(at(venue("Beach Hall", LATITUDE, LONGITUDE)));
        theMapFinds(found("map-1", "Beach Courts", "1 Ocean Drive", PITCH));

        for (String text : List.of("", "   ", "b", " b ", "--", "b.", "beach\0")) {
            assertThat(answer(graphQlTester, text, HERE))
                    .as("'" + text + "'")
                    .containsEntry("places", List.of())
                    .containsEntry("mapFailed", false);
        }
        assertThat(namesFor(graphQlTester, "be")).containsExactly("Beach Hall");
        assertThat(namesFor(graphQlTester, " bea ")).containsExactly("Beach Hall");
        assertThat(mockingDetails(mapSearch).getInvocations()).isEmpty();

        assertThat(namesFor(graphQlTester, " beac ")).containsExactly("Beach Hall", "Beach Courts");
        verify(mapSearch).search("beac", here(), null);
    }

    @Test
    void aTextOfTwoHundredCharacters_isSearched_andALongerOneOrAPointOffTheEarthIsRejected(CapturedOutput output) {
        answer(graphQlTester, "Beach ".repeat(33) + "ab", HERE);

        for (Map<String, Object> input : List.of(
                Map.<String, Object>of("text", "Beach ".repeat(33) + "abc"),
                Map.<String, Object>of("text", "Beach", "near", Map.of("latitude", 98.7654, "longitude", LONGITUDE)))) {
            ask(graphQlTester, input)
                    .errors()
                    .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                        assertThat(error.getErrorType()).hasToString("BAD_REQUEST");
                        assertThat(error.toString()).doesNotContain("Beach", "98.7654");
                    }));
        }
        assertThat(output.getAll()).doesNotContain("Beach", "98.7654");
    }

    @Test
    void aList_isReadWithTheSameStatements_howeverManyPlacesItHolds() {
        searchableEverywhere(1);
        long forOne = statementsOfASearch(3);
        searchableEverywhere(2);
        searchableEverywhere(3);

        assertThat(statementsOfASearch(9)).isEqualTo(forOne);
    }

    private void searchableEverywhere(int number) {
        created(own("Beach House " + number, number + " Side Street", "Springfield"));
        change(
                stranger,
                createCall(GameVisibility.PUBLIC)
                        .formatted(at(venue("Beach Hall " + number, LATITUDE + number, LONGITUDE))));
        String known = venue("Known Hall " + number, LATITUDE + number, LONGITUDE);
        jdbcTemplate.update(
                "INSERT INTO venue_map_place (source, map_place_id, venue_id) VALUES ('GEOAPIFY', ?, ?)",
                "known-" + number,
                Long.valueOf(known));
        MapPlace[] places = new MapPlace[number];
        Arrays.setAll(places, i -> found("known-" + (i + 1), "Beach", "1 Ocean Drive", PITCH));
        theMapFinds(places);
    }

    private long statementsOfASearch(int places) {
        return StatementCounter.preparedStatements(
                        () -> assertThat(search(owner.tester(), "beach")).hasSize(places))
                .count();
    }

    private void theMapFinds(MapPlace... places) {
        when(mapSearch.search(any(), any(), any())).thenAnswer(_ -> {
            askedInATransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(places);
        });
    }

    private static MapPlace found(String id, String name, String street, String kind) {
        return new MapPlace(id, null, name, address(street), here(), Collections.singletonList(kind), List.of());
    }

    private static MapPlace inCity(String id, String name, String city, String postalCode) {
        return new MapPlace(
                id, null, name, new Address(null, city, null, postalCode, "United States"), here(), kinds(), List.of());
    }

    private static Address address(String street) {
        return new Address(street, "Los Angeles", null, null, "United States");
    }

    private static Point here() {
        return Points.at(LATITUDE, LONGITUDE);
    }

    private static List<String> kinds() {
        return List.of(PITCH);
    }

    private void addPlayer(String gameId, Account player) {
        change(
                owner,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, player.id()));
    }

    private static String at(String venueId) {
        return "place: { venueId: " + venueId + " }";
    }

    private static String own(String name, String street, String city) {
        return "place: { own: { name: \"%s\", address: { street: \"%s\", city: \"%s\", country: \"US\" } } }"
                .formatted(name, street, city);
    }

    private static GraphQlTester.Response ask(HttpGraphQlTester reader, Map<String, Object> input) {
        return reader.document("query($input: PlaceSearchInput!) { placeSearch(input: $input) {"
                        + " mapFailed places { mapPlaceId place { " + POINT_AND_ADDRESS + " venue { id "
                        + POINT_AND_ADDRESS + " } } } } }")
                .variable("input", input)
                .execute();
    }

    private static Map<String, Object> answer(HttpGraphQlTester reader, String text, Map<String, Object> near) {
        Map<String, Object> input = new HashMap<>(Map.of("text", text));
        input.put("near", near);
        return ask(reader, input).path("placeSearch").entity(MAP).get();
    }

    private static List<Map<String, Object>> search(HttpGraphQlTester reader, String text, Map<String, Object> near) {
        Map<String, Object> answer = answer(reader, text, near);
        assertThat(answer).containsEntry("mapFailed", false);
        return suggestionsOf(answer);
    }

    private static List<Map<String, Object>> search(HttpGraphQlTester reader, String text) {
        return search(reader, text, HERE);
    }

    private static List<Map<String, Object>> suggestionsOf(Map<String, Object> answer) {
        return ((List<?>) answer.get("places"))
                .stream().map(AbstractGameRecordingIntegrationTest::map).toList();
    }

    private static List<String> names(List<Map<String, Object>> suggestions) {
        return suggestions.stream()
                .map(suggestion -> (String) map(suggestion.get("place")).get("name"))
                .toList();
    }

    private static List<String> namesFor(HttpGraphQlTester reader, String text) {
        return names(search(reader, text));
    }

    private static List<String> venuesFor(HttpGraphQlTester reader, String text) {
        return search(reader, text).stream()
                .map(PlaceSearchIntegrationTest::venueOf)
                .toList();
    }

    private static String venueOf(Map<String, Object> suggestion) {
        Object venue = map(suggestion.get("place")).get("venue");
        return venue == null ? null : (String) map(venue).get("id");
    }
}
