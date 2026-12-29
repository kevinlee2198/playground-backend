package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.impl.MapSearchImplTest.recorded;
import static com.wilton.playground.core.service.impl.MapSearchImplTest.recordedSearch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Points;
import com.wilton.playground.core.service.dto.MapPlace;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.locationtech.jts.geom.Point;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class VenueKindsTest {

    private static final Address ADDRESS = new Address(null, "Test City", null, null, "US");
    private static final Point POINT = Points.at(41.0, -87.0);

    @ParameterizedTest
    @CsvSource({
        "01, false, Chicago History Museum",
        "02a, false, Washington Park",
        "02b, false, Washington Park",
        "03, true, Jackson Park Tennis Courts",
        "04, true, Lincoln School Basketball Courts",
        "05, true, Grant Tennis Courts",
        "06, true, Broadway Armory Park",
        "07, true, Lakeview YMCA",
        "08, true, Lane Technical College Prep High School",
        "09, true, Lincoln Elementary School",
        "10, true, Henry Crown Field House",
        "11, false, Community Center",
        "12, true, Maggie Daley Park",
        "13, true, Midtown Athletic Club",
        "14, false, Diversey River Bowl Lounge",
        "15, false, Soldier Field & Field Museum",
        "16, true, Cherry Hill Park Beach Volleyball Court",
        "17, false, Montrose Dog Beach",
        "18, false, Starved Rock State Park Visitors Center",
        "19, false, WhirlyBall",
        "20, false, Chicago City Hall",
        "22, false, Naperville",
        "23, false, London Towne Houses"
    })
    void aRecordedPlace_canBeAVenue_byItsKind(String line, boolean venue, String name) {
        MapPlace place = read(line);

        assertThat(place.name()).isEqualTo(name);
        assertThat(VenueKinds.canBeVenue(place)).isEqualTo(venue);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "01", "02a", "02b", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16",
                "17", "18", "19", "20", "22", "23"
            })
    void theFirstPlaceOfARecordedSearch_mayBeAVenue_whenTheSamePlaceByItsIdCanBeOne(String line) {
        MapPlace found =
                mapThatAnswers(recordedSearch(line)).search("a text", null, 1L).getFirst();

        assertThat(VenueKinds.mayBeVenue(found)).isEqualTo(VenueKinds.canBeVenue(read(line)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sport",
                "sport.stadium",
                "activity.sport_club",
                "leisure.park.nature_reserve",
                "leisure.playground",
                "education.school",
                "education.college",
                "education.university"
            })
    void aNamedPlaceOfAKindWherePeoplePlay_canBeAVenue(String kind) {
        assertThat(VenueKinds.canBeVenue(place("A place", ADDRESS, POINT, "way/1", List.of(kind), List.of())))
                .isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "building.residential",
                "building.sport",
                "building.school",
                "leisure",
                "leisure.parking",
                "sportswear",
                "commercial.outdoor_and_sport",
                "education.library",
                "catering.restaurant",
                "administrative.neighbourhood_level",
                "populated_place.town"
            })
    void aPlaceOfAnotherKind_cannot(String kind) {
        assertThat(VenueKinds.canBeVenue(place("A place", ADDRESS, POINT, "way/1", List.of(kind), List.of())))
                .isFalse();
    }

    @Test
    void aBarOrARestaurant_cannot_alsoWithACourt() {
        assertThat(VenueKinds.canBeVenue(
                        place("A bar", ADDRESS, POINT, "way/1", List.of("sport.pitch", "catering.bar"), List.of())))
                .isFalse();
    }

    @Test
    void aCourtWithoutANameAnAddressAPointOrAnObject_cannot() {
        List<String> kinds = List.of("sport.pitch");

        assertThat(List.of(
                        place(null, ADDRESS, POINT, "way/1", kinds, List.of()),
                        place(" ", ADDRESS, POINT, "way/1", kinds, List.of()),
                        place("A court", null, POINT, "way/1", kinds, List.of()),
                        place("A court", ADDRESS, null, "way/1", kinds, List.of()),
                        place("A court", ADDRESS, POINT, null, kinds, List.of())))
                .noneMatch(VenueKinds::canBeVenue);
    }

    @ParameterizedTest
    @CsvSource({"private, false", "no, false", "yes, true", "permissive, true", "customers, true"})
    void aCourtNobodyMayEnter_cannot(String access, boolean venue) {
        MapPlace court = place("A court", ADDRESS, POINT, "way/1", List.of("sport.pitch"), List.of(access));

        assertThat(VenueKinds.canBeVenue(court)).isEqualTo(venue);
    }

    private static MapPlace place(
            String name, Address address, Point point, String object, List<String> kinds, List<String> access) {
        return new MapPlace("an-id", object, name, address, point, kinds, access);
    }

    private static MapPlace read(String line) {
        return mapThatAnswers(recorded(line)).findPlace("an-id", 1L).orElseThrow();
    }

    private static MapSearchImpl mapThatAnswers(ResponseCreator answer) {
        RestClient.Builder builder = RestClient.builder().baseUrl(MapSearchImpl.BASE_URL);
        MockRestServiceServer.bindTo(builder).build().expect(anything()).andRespond(answer);
        GeoapifyClient client = MapSearchImpl.client(builder);
        return new MapSearchImpl(client, client, "a-key-for-tests", new MapRequestLimits());
    }
}
