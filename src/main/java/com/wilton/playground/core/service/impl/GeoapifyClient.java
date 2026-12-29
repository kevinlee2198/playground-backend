package com.wilton.playground.core.service.impl;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

/** The addresses stay templates: Spring names measurements after them, and the filled-in ones hold the key. */
interface GeoapifyClient {

    @GetExchange("/v2/place-details?id={id}&apiKey={apiKey}")
    PlaceDetailsAnswer findPlace(@PathVariable String id, @PathVariable String apiKey);

    record PlaceDetailsAnswer(List<Feature> features) {}

    record Feature(Properties properties) {}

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
            Restrictions restrictions,
            Datasource datasource) {}

    record Restrictions(String access) {}

    record Datasource(String sourcename, OpenMapTags raw) {}

    record OpenMapTags(
            @JsonProperty("osm_type") String type,
            @JsonProperty("osm_id") Long id,
            String access) {}
}
