package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GameTimeZoneIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NEW_YORK = place("1 East St", "coordinates: { latitude: 40.78, longitude: -73.97 }");
    private static final String LOS_ANGELES =
            place("2 West St", "coordinates: { latitude: 34.05, longitude: -118.24 }");
    private static final String TOKYO = place("3 Far St", "coordinates: { latitude: 35.69, longitude: 139.69 }");
    private static final ZoneId TOKYO_ZONE = ZoneId.of("Asia/Tokyo");
    private static final String TIMES = "game { id startDate localStart timeZone startDay }";

    private Account owner;

    @BeforeEach
    void signIn() {
        owner = account("time-zone-owner");
    }

    @ParameterizedTest
    @CsvSource({"2026-07-04T19:00, 2026-07-04T23:00:00Z", "2026-12-04T19:00, 2026-12-05T00:00:00Z"})
    void aStart_isTheClockTimeAtThePlace_whereverTheDeviceIs(String typed, String moment) {
        Map<String, Object> game = create(typed, "America/Los_Angeles", NEW_YORK);

        assertTimes(game, moment, typed, "America/New_York");
    }

    @Test
    void withoutAPlace_theStartIsTheClockTimeOnTheDevice() {
        Map<String, Object> game = create("2026-07-04T19:00", "America/Los_Angeles", "null");

        assertTimes(game, "2026-07-05T02:00:00Z", "2026-07-04T19:00", "America/Los_Angeles");
    }

    @Test
    void aPlaceWithoutCoordinates_usesTheDevicesZone_alsoWhenTheyAreSentForItLater() {
        String withoutCoordinates = place("1 East St", "");

        Map<String, Object> first = create("2026-07-04T19:00", "America/Los_Angeles", withoutCoordinates);
        Map<String, Object> second = create("2026-07-04T19:00", "America/Los_Angeles", NEW_YORK);

        assertTimes(first, "2026-07-05T02:00:00Z", "2026-07-04T19:00", "America/Los_Angeles");
        assertTimes(second, "2026-07-05T02:00:00Z", "2026-07-04T19:00", "America/Los_Angeles");
    }

    @Test
    void aZoneThatDoesNotExist_isRefused_unlessThePlaceHasOne() {
        assertRefused(owner, createCall("2026-07-04T19:00", "America/Nowhere", "null"));

        Map<String, Object> game = create("2026-07-04T19:00", "America/Nowhere", NEW_YORK);
        assertTimes(game, "2026-07-04T23:00:00Z", "2026-07-04T19:00", "America/New_York");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "an hour that is skipped, 2027-03-14T02:30, 2027-03-14T07:30:00Z, 2027-03-14T03:30",
        "an hour that comes twice, 2027-11-07T01:30, 2027-11-07T05:30:00Z, 2027-11-07T01:30"
    })
    void whenTheClocksChange_aSkippedHourMovesForward_andOfTwoItIsTheFirst(
            String name, String typed, String moment, String sentBack) {
        assertTimes(create(typed, "America/New_York", NEW_YORK), moment, sentBack, "America/New_York");
    }

    @Test
    void aPlannedGameMovedToAnotherZone_keepsItsClockTime() {
        String gameId = id(create("2026-07-04T19:00", "UTC", NEW_YORK));

        Map<String, Object> moved = update(gameId, "location: " + LOS_ANGELES);

        assertTimes(moved, "2026-07-05T02:00:00Z", "2026-07-04T19:00", "America/Los_Angeles");
    }

    @Test
    void aNewStart_isTheClockTimeAtThePlace_andAtTheNewOneIfThatChangesToo() {
        String gameId = id(create("2026-07-04T19:00", "UTC", NEW_YORK));

        assertTimes(
                update(gameId, "localStart: \"2026-07-05T18:00\""),
                "2026-07-05T22:00:00Z",
                "2026-07-05T18:00",
                "America/New_York");
        assertTimes(
                update(gameId, "localStart: \"2026-07-06T18:00\", location: " + LOS_ANGELES),
                "2026-07-07T01:00:00Z",
                "2026-07-06T18:00",
                "America/Los_Angeles");
    }

    @Test
    void aStartedGameMovedToAnotherZone_keepsItsMoment() {
        String gameId = id(create("2026-07-04T19:00", "UTC", NEW_YORK));
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        String moment = (String) update(gameId, "description: \"Started\"").get("startDate");

        Map<String, Object> moved = update(gameId, "location: " + LOS_ANGELES);

        assertThat(moved).containsEntry("startDate", moment).containsEntry("timeZone", "America/Los_Angeles");
    }

    @Test
    void aGameWhosePlaceIsRemoved_keepsItsZoneAndItsMoment() {
        String gameId = id(create("2026-07-04T19:00", "UTC", NEW_YORK));

        Map<String, Object> withoutAPlace = update(gameId, "location: null");

        assertTimes(withoutAPlace, "2026-07-04T23:00:00Z", "2026-07-04T19:00", "America/New_York");
    }

    @Test
    void aLoggedGame_wasPlayedAtTheClockTimeAndOnTheDayOfItsPlace() {
        LocalDate day = LocalDate.now(TOKYO_ZONE).minusDays(1);
        LocalDateTime at = day.atTime(19, 0);

        Map<String, Object> timed =
                log("{ date: \"%s\", at: \"%s\", timeZone: \"America/Chicago\" }".formatted(day, at));
        Map<String, Object> dayOnly = log("{ date: \"%s\", timeZone: \"America/Chicago\" }".formatted(day));

        assertTimes(timed, at.atZone(TOKYO_ZONE).toInstant().toString(), at.toString(), "Asia/Tokyo");
        assertThat(timed).containsEntry("startDay", null);
        assertTimes(
                dayOnly,
                day.atStartOfDay(TOKYO_ZONE).toInstant().toString(),
                day.atStartOfDay().toString(),
                "Asia/Tokyo");
        assertThat(dayOnly).containsEntry("startDay", day.toString());
    }

    private static void assertTimes(Map<String, Object> game, String startDate, String localStart, String timeZone) {
        assertThat(game)
                .containsEntry("startDate", startDate)
                .containsEntry("localStart", localStart)
                .containsEntry("timeZone", timeZone);
    }

    private Map<String, Object> create(String localStart, String timeZone, String location) {
        return game(mutation(
                owner,
                createCall(localStart, timeZone, location),
                "... on CreateGameResponse { %s }".formatted(TIMES)));
    }

    private static String createCall(String localStart, String timeZone, String location) {
        return """
                createGame(input: { tennis: {
                  requestId: "%s", localStart: "%s", timeZone: "%s", metadata: { format: SINGLES }, location: %s
                } })""".formatted(UUID.randomUUID(), localStart, timeZone, location);
    }

    private Map<String, Object> update(String gameId, String change) {
        return game(mutation(
                owner,
                "updateGame(input: { id: %s, %s })".formatted(gameId, change),
                "... on UpdateGameResponse { %s }".formatted(TIMES)));
    }

    private Map<String, Object> log(String start) {
        String input = input(
                TENNIS_SINGLES, start, side(owner, me(), null), side(owner, guest("Dave"), null), "location: " + TOKYO);
        return game(mutation(
                owner, "logGame(input: %s)".formatted(input), "... on LogGameResponse { %s }".formatted(TIMES)));
    }

    private static Map<String, Object> game(Map<String, Object> payload) {
        assertThat(payload).containsKey("game");
        return map(payload.get("game"));
    }

    private static String id(Map<String, Object> game) {
        return (String) game.get("id");
    }

    private static String place(String street, String coordinates) {
        return """
                {
                  name: "Court"
                  address: { street: "%s", city: "Test City", postalCode: "12345", country: "US" }
                  %s
                }""".formatted(street, coordinates);
    }
}
