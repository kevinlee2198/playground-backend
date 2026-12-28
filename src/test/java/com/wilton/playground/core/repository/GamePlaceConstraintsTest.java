package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class GamePlaceConstraintsTest extends AbstractDataJpaTest {

    private static final String NAMED = "place_name = 'A park'";
    private static final String IN_A_CITY = "place_city = 'Test City', place_country = 'US'";
    private static final String POINT = "place_geo = ST_Point(-74, 40.7, 4326)::geography";

    private static final String AT_A_VENUE = "venue_id = (SELECT id FROM venue)";

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void insertAVenueAGameAndASeries() {
        jdbc.update("INSERT INTO venue (name, city, country, geo)"
                + " VALUES ('Rec Center', 'Test City', 'US', ST_Point(-74, 40.7, 4326)::geography)");
        jdbc.update("INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                + " VALUES ('TENNIS', 'SCHEDULED', now(), 'UTC')");
        jdbc.update("""
                WITH person AS (
                    INSERT INTO playground_user (keycloak_sub, username, first_name, last_name, locale)
                    VALUES ('place-sub', 'placeuser', 'Test', 'User', 'en') RETURNING id
                ), its_group AS (
                    INSERT INTO casual_group (slug, name, timezone, created_by_id)
                    SELECT 'place-group', 'Place Group', 'UTC', id FROM person RETURNING id
                )
                INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type, game_defaults)
                SELECT id, 'FREQ=WEEKLY', now(), 90, 'TENNIS', '{}' FROM its_group""");
    }

    private static Stream<Arguments> placesTheDatabaseRefuses() {
        return Stream.of("game", "game_series").flatMap(GamePlaceConstraintsTest::placesRefusedIn);
    }

    private static Stream<Arguments> placesRefusedIn(String table) {
        return Stream.of(
                Arguments.of(table, "place_address_whole", IN_A_CITY, NAMED + ", place_city = 'Test City'"),
                Arguments.of(table, "place_address_whole", IN_A_CITY, NAMED + ", place_country = 'US'"),
                needsACity(table, "place_street = '12 Example Street'"),
                needsACity(table, "place_state = 'TX'"),
                needsACity(table, "place_postal_code = '12345'"),
                needsACity(table, POINT),
                Arguments.of(table, "place_name_length", nameOf(200), nameOf(201)),
                Arguments.of(table, "place_name_length", nameOf(1), nameOf(0)),
                Arguments.of(table, "court_needs_place", NAMED + ", " + courtOf(7), courtOf(7)),
                Arguments.of(table, "court_needs_place", IN_A_CITY + ", " + courtOf(7), courtOf(7)),
                Arguments.of(table, "court_needs_place", AT_A_VENUE + ", " + courtOf(7), courtOf(7)),
                aVenueHasNo(table, NAMED),
                aVenueHasNo(table, IN_A_CITY),
                aVenueHasNo(table, IN_A_CITY + ", place_street = '12 Example Street'"),
                aVenueHasNo(table, IN_A_CITY + ", " + POINT),
                Arguments.of(table, "court_length", NAMED + ", " + courtOf(50), NAMED + ", " + courtOf(51)),
                Arguments.of(table, "court_length", NAMED + ", " + courtOf(1), NAMED + ", " + courtOf(0)));
    }

    private static Arguments needsACity(String table, String detail) {
        return Arguments.of(
                table, "place_details_need_city", NAMED + ", " + IN_A_CITY + ", " + detail, NAMED + ", " + detail);
    }

    private static Arguments aVenueHasNo(String table, String ownPlace) {
        return Arguments.of(table, "place_or_venue", AT_A_VENUE, AT_A_VENUE + ", " + ownPlace);
    }

    private static String nameOf(int length) {
        return "place_name = repeat('a', " + length + ")";
    }

    private static String courtOf(int length) {
        return "court = repeat('a', " + length + ")";
    }

    @ParameterizedTest
    @MethodSource("placesTheDatabaseRefuses")
    void aCheck_refusesItsPlace_andTakesTheOneBesideIt(String table, String check, String allowed, String refused) {
        assertThat(store(table, allowed)).isEqualTo(1);
        clear(table);

        assertThatThrownBy(() -> store(table, refused))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(table + "_" + check);
    }

    @ParameterizedTest
    @ValueSource(strings = {"game", "game_series"})
    void aVenue_staysWhileSomethingIsPlayedThere(String table) {
        store(table, AT_A_VENUE);

        assertThatThrownBy(() -> jdbc.update("DELETE FROM venue"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(table + "_venue_id_fkey");
    }

    private int store(String table, String values) {
        return jdbc.update("UPDATE " + table + " SET " + values);
    }

    private void clear(String table) {
        store(
                table,
                "venue_id = NULL, place_name = NULL, place_street = NULL, place_city = NULL, place_state = NULL,"
                        + " place_postal_code = NULL, place_country = NULL, place_geo = NULL, court = NULL");
    }
}
