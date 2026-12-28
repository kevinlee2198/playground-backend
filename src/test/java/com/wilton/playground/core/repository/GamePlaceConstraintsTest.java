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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class GamePlaceConstraintsTest extends AbstractDataJpaTest {

    private static final String NAMED = "place_name = 'A park'";
    private static final String IN_A_CITY = "place_city = 'Test City', place_country = 'US'";
    private static final String POINT = "place_geo = ST_Point(-74, 40.7, 4326)::geography";

    @Autowired
    private JdbcTemplate jdbc;

    private Long gameId;

    @BeforeEach
    void insertGame() {
        gameId = jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                        + " VALUES ('TENNIS', 'SCHEDULED', now(), 'UTC') RETURNING id",
                Long.class);
    }

    private static Stream<Arguments> placesTheDatabaseRefuses() {
        return Stream.of(
                Arguments.of("game_place_address_whole", IN_A_CITY, NAMED + ", place_city = 'Test City'"),
                Arguments.of("game_place_address_whole", IN_A_CITY, NAMED + ", place_country = 'US'"),
                needsACity("place_street = '12 Example Street'"),
                needsACity("place_state = 'TX'"),
                needsACity("place_postal_code = '12345'"),
                needsACity(POINT),
                Arguments.of("game_place_name_length", nameOf(200), nameOf(201)),
                Arguments.of("game_place_name_length", nameOf(1), nameOf(0)),
                Arguments.of("game_court_needs_place", NAMED + ", " + courtOf(7), courtOf(7)),
                Arguments.of("game_court_needs_place", IN_A_CITY + ", " + courtOf(7), courtOf(7)),
                Arguments.of("game_court_length", NAMED + ", " + courtOf(50), NAMED + ", " + courtOf(51)),
                Arguments.of("game_court_length", NAMED + ", " + courtOf(1), NAMED + ", " + courtOf(0)));
    }

    private static Arguments needsACity(String detail) {
        return Arguments.of(
                "game_place_details_need_city", NAMED + ", " + IN_A_CITY + ", " + detail, NAMED + ", " + detail);
    }

    private static String nameOf(int length) {
        return "place_name = repeat('a', " + length + ")";
    }

    private static String courtOf(int length) {
        return "court = repeat('a', " + length + ")";
    }

    @ParameterizedTest
    @MethodSource("placesTheDatabaseRefuses")
    void aCheck_refusesItsPlace_andTakesTheOneBesideIt(String check, String allowed, String refused) {
        assertThat(store(allowed)).isEqualTo(1);
        clear();

        assertThatThrownBy(() -> store(refused))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(check);
    }

    private int store(String values) {
        return jdbc.update("UPDATE game SET " + values + " WHERE id = ?", gameId);
    }

    private void clear() {
        store("place_name = NULL, place_street = NULL, place_city = NULL, place_state = NULL,"
                + " place_postal_code = NULL, place_country = NULL, place_geo = NULL, court = NULL");
    }
}
