package com.wilton.playground.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.geo.TimeZoneAreaRepository;
import com.wilton.playground.common.util.TimeZones;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import({PlaceTimeZones.class, TimeZoneAreaRepository.class})
class PlaceTimeZonesTest extends AbstractDataJpaTest {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    @Autowired
    private PlaceTimeZones placeTimeZones;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "New York, 40.78, -73.97, America/New_York",
        "Los Angeles, 34.05, -118.24, America/Los_Angeles",
        "Phoenix, 33.45, -112.07, America/Phoenix",
        "Tokyo, 35.69, 139.69, Asia/Tokyo",
        "the water beside a beach, 34.00, -118.51, America/Los_Angeles"
    })
    void zoneOf_isTheZoneAroundThePlace(String name, double latitude, double longitude, String zone) {
        assertThat(placeTimeZones.zoneOf(placeAt(latitude, longitude))).contains(zone);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "El Paso, 31.76, -106.49, America/Denver",
        "Ciudad Juarez, 31.69, -106.42, America/Ciudad_Juarez",
        "Chicago, 41.85, -87.65, America/Chicago",
        "South Bend, 41.68, -86.25, America/Indiana/Indianapolis"
    })
    void zoneOf_nearABorder_isTheZoneOnThePlacesOwnSide(String name, double latitude, double longitude, String zone) {
        assertThat(placeTimeZones.zoneOf(placeAt(latitude, longitude))).contains(zone);
    }

    @Test
    void zoneOf_atSeaOutsideEveryZone_isTheNearestZone() {
        Place atSea = placeAt(33.60, -118.80);

        assertThat(areasAround(atSea)).isZero();
        assertThat(placeTimeZones.zoneOf(atSea)).contains("America/Los_Angeles");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"west of the 180th meridian, 179.98", "east of the 180th meridian, -179.98"})
    void zoneOf_anIslandAcrossThe180thMeridian_isOneZoneOnBothSides(String name, double longitude) {
        assertThat(placeTimeZones.zoneOf(placeAt(-16.80, longitude))).contains("Pacific/Fiji");
    }

    @Test
    void zoneOf_whereTwoZonesOverlap_isAlwaysTheFirstByName() {
        Place inBoth = placeAt(43.82, 87.62);

        assertThat(areasAround(inBoth)).isEqualTo(2);
        assertThat(placeTimeZones.zoneOf(inBoth)).contains("Asia/Shanghai");
    }

    @Test
    void zoneOf_aVenue_isTheZoneOfItsPoint_andAVenueThatDoesNotExistIsRefused() {
        Long venueId = jdbc.queryForObject(
                "INSERT INTO venue (name, city, country, geo)"
                        + " VALUES ('Beach Hall', 'Test City', 'US', ST_Point(-118.24, 34.05, 4326)::geography) RETURNING id",
                Long.class);

        assertThat(placeTimeZones.zoneOf(Place.atVenue(venueId), "Mars/Base")).isEqualTo("America/Los_Angeles");
        assertThatThrownBy(() -> placeTimeZones.zoneOf(Place.atVenue(venueId + 1), "UTC"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void zoneOf_withoutAPoint_isEmpty() {
        assertThat(placeTimeZones.zoneOf(null)).isEmpty();
        assertThat(placeTimeZones.zoneOf(new Place("A park", null, null, null))).isEmpty();
    }

    @Test
    void zoneOf_withAnotherZone_usesItOnlyWithoutAPoint() {
        assertThat(placeTimeZones.zoneOf(placeAt(35.69, 139.69), "America/Chicago"))
                .isEqualTo("Asia/Tokyo");
        assertThat(placeTimeZones.zoneOf(null, "America/Chicago")).isEqualTo("America/Chicago");
    }

    @Test
    void zoneOf_withAnotherZoneThatIsUnknown_isRefusedOnlyWhereItIsNeeded() {
        assertThat(placeTimeZones.zoneOf(placeAt(35.69, 139.69), "Mars/Base")).isEqualTo("Asia/Tokyo");
        assertThatThrownBy(() -> placeTimeZones.zoneOf(null, "Mars/Base")).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void everyZoneOfTheMap_isKnownToTheServer() {
        List<String> zones = jdbc.queryForList("SELECT DISTINCT tzid FROM time_zone_area", String.class);

        assertThat(zones).hasSizeGreaterThan(300).allMatch(TimeZones::isKnown);
    }

    private Integer areasAround(Place place) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM time_zone_area WHERE ST_Intersects(area, ST_Point(?, ?, 4326))",
                Integer.class,
                place.geo().getX(),
                place.geo().getY());
    }

    private static Place placeAt(double latitude, double longitude) {
        return new Place(null, null, GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude)), null);
    }
}
