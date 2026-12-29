package com.wilton.playground.core.service.impl;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

/** The addresses stay templates: Spring names measurements after them, and the filled-in ones hold the key. */
interface GeoapifyClient {

    @GetExchange("/v2/place-details?id={id}&apiKey={apiKey}")
    PlaceDetailsAnswer findPlace(@PathVariable String id, @PathVariable String apiKey);

    @GetExchange("/v1/geocode/autocomplete?format=json&lang=en&limit=5&text={text}&bias={bias}&apiKey={apiKey}")
    SearchAnswer search(@PathVariable String text, @PathVariable String bias, @PathVariable String apiKey);

    record SearchAnswer(List<Properties> results) {}

    record PlaceDetailsAnswer(List<Feature> features) {}

    record Feature(Properties properties) {}

    /**
     * A place in either answer. By id it has {@code categories}; a search gives it one text {@code category}, which can
     * hold several with a semicolon between them.
     */
    record Properties(
            @JsonProperty("place_id") String placeId,
            String name,
            String housenumber,
            String street,
            String city,
            String county,
            String state,
            String postcode,
            String country,
            Double lat,
            Double lon,
            List<String> categories,
            String category,
            Restrictions restrictions,
            Datasource datasource) {}

    record Restrictions(String access) {}

    record Datasource(String sourcename, OpenMapTags raw) {}

    record OpenMapTags(
            @JsonProperty("osm_type") String type,
            @JsonProperty("osm_id") Long id,
            String access) {}
}
