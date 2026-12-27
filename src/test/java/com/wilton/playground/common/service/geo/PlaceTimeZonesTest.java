package com.wilton.playground.common.service.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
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

@Import(PlaceTimeZones.class)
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
        Location place = placeAt(33.60, -118.80);

        assertThat(areasAround(place)).isZero();
        assertThat(placeTimeZones.zoneOf(place)).contains("America/Los_Angeles");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"west of the 180th meridian, 179.98", "east of the 180th meridian, -179.98"})
    void zoneOf_anIslandAcrossThe180thMeridian_isOneZoneOnBothSides(String name, double longitude) {
        assertThat(placeTimeZones.zoneOf(placeAt(-16.80, longitude))).contains("Pacific/Fiji");
    }

    @Test
    void zoneOf_whereTwoZonesOverlap_isAlwaysTheFirstByName() {
        Location place = placeAt(43.82, 87.62);

        assertThat(areasAround(place)).isEqualTo(2);
        assertThat(placeTimeZones.zoneOf(place)).contains("Asia/Shanghai");
    }

    @Test
    void zoneOf_withoutAPlaceOrItsCoordinates_isEmpty() {
        assertThat(placeTimeZones.zoneOf(null)).isEmpty();
        assertThat(placeTimeZones.zoneOf(new Location())).isEmpty();
    }

    @Test
    void zoneOf_withAnotherZone_usesItOnlyWhereThePlaceHasNone() {
        assertThat(placeTimeZones.zoneOf(placeAt(35.69, 139.69), "America/Chicago"))
                .isEqualTo("Asia/Tokyo");
        assertThat(placeTimeZones.zoneOf(null, "America/Chicago")).isEqualTo("America/Chicago");
        assertThat(placeTimeZones.zoneOf(new Location(), "America/Chicago")).isEqualTo("America/Chicago");
    }

    @Test
    void zoneOf_withAnotherZoneThatIsUnknown_isRefusedOnlyWhereItIsNeeded() {
        assertThat(placeTimeZones.zoneOf(placeAt(35.69, 139.69), "Mars/Base")).isEqualTo("Asia/Tokyo");
        assertThatThrownBy(() -> placeTimeZones.zoneOf(new Location(), "Mars/Base"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void everyZoneOfTheMap_isKnownToTheServer() {
        List<String> zones = jdbc.queryForList("SELECT DISTINCT tzid FROM time_zone_area", String.class);

        assertThat(zones).hasSizeGreaterThan(300).allMatch(TimeZones::isKnown);
    }

    private Integer areasAround(Location place) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM time_zone_area WHERE ST_Intersects(area, ST_Point(?, ?, 4326))",
                Integer.class,
                place.getGeo().getX(),
                place.getGeo().getY());
    }

    private static Location placeAt(double latitude, double longitude) {
        Location place = new Location();
        place.setGeo(GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude)));
        return place;
    }
}
