package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Points;
import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.MapSearch;
import com.wilton.playground.core.service.dto.MapPlace;
import com.wilton.playground.core.service.impl.GeoapifyClient.Datasource;
import com.wilton.playground.core.service.impl.GeoapifyClient.Feature;
import com.wilton.playground.core.service.impl.GeoapifyClient.OpenMapTags;
import com.wilton.playground.core.service.impl.GeoapifyClient.PlaceDetailsAnswer;
import com.wilton.playground.core.service.impl.GeoapifyClient.Properties;
import com.wilton.playground.core.service.impl.GeoapifyClient.SearchAnswer;
import io.micrometer.common.KeyValues;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.locationtech.jts.geom.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Service
class MapSearchImpl implements MapSearch {

    private static final Logger log = LoggerFactory.getLogger(MapSearchImpl.class);

    static final String BASE_URL = "https://api.geoapify.com";

    private static final Duration CONNECT_TIME_LIMIT = Duration.ofSeconds(2);
    private static final Duration PLACE_TIME_LIMIT = Duration.ofSeconds(2);
    private static final Duration SEARCH_TIME_LIMIT = Duration.ofSeconds(4);

    private final GeoapifyClient places;
    private final GeoapifyClient searches;
    private final String apiKey;
    private final MapRequestLimits limits;

    @Autowired
    MapSearchImpl(
            RestClient.Builder builder,
            @Value("${playground.map-search.api-key:}") String apiKey,
            MapRequestLimits limits) {
        this(
                client(builder.clone().baseUrl(BASE_URL).requestFactory(answeringWithin(PLACE_TIME_LIMIT))),
                client(builder.clone().baseUrl(BASE_URL).requestFactory(answeringWithin(SEARCH_TIME_LIMIT))),
                apiKey,
                limits);
    }

    MapSearchImpl(GeoapifyClient places, GeoapifyClient searches, String apiKey, MapRequestLimits limits) {
        this.places = places;
        this.searches = searches;
        this.apiKey = apiKey;
        this.limits = limits;
        if (!StringUtils.hasText(apiKey)) {
            log.warn(
                    "playground.map-search.api-key is not set: nobody can search the map, and a place picked on it does"
                            + " not become a venue");
        }
    }

    static GeoapifyClient client(RestClient.Builder builder) {
        RestClient client =
                builder.observationConvention(new WithoutTheAddress()).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client))
                .build()
                .createClient(GeoapifyClient.class);
    }

    /** Spring gives a trace the whole address of a request, and ours holds the key. */
    private static class WithoutTheAddress extends DefaultClientRequestObservationConvention {

        @Override
        public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext context) {
            return KeyValues.empty();
        }
    }

    /** The limit holds for the whole answer, connecting included, also when the answer arrives in small pieces. */
    static ClientHttpRequestFactory answeringWithin(Duration limit) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIME_LIMIT).build());
        requests.setReadTimeout(limit);
        return requests;
    }

    @Override
    public Optional<MapPlace> findPlace(String mapPlaceId, Long userId) {
        return Optional.ofNullable(ask(userId, () -> findDetails(mapPlaceId)))
                .map(PlaceDetailsAnswer::features)
                .filter(features -> !features.isEmpty())
                .map(List::getFirst)
                .map(Feature::properties)
                .map(MapSearchImpl::toMapPlace);
    }

    private PlaceDetailsAnswer findDetails(String mapPlaceId) {
        try {
            return places.findPlace(mapPlaceId, apiKey);
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.NotFound e) {
            log.info(
                    "The map knows no such place (status {})", e.getStatusCode().value());
            return null;
        }
    }

    @Override
    public List<MapPlace> search(String text, Point near, Long userId) {
        String bias = near == null
                ? "countrycode:none"
                : "proximity:" + toAboutAKilometre(near.getX()) + "," + toAboutAKilometre(near.getY());
        SearchAnswer answer = ask(userId, () -> searches.search(text, bias, apiKey));
        if (answer == null || answer.results() == null) {
            log.warn("The map answered a search without a list of places");
            throw new MapSearchFailedException();
        }
        return answer.results().stream()
                .filter(Objects::nonNull)
                .map(MapSearchImpl::toMapPlace)
                .toList();
    }

    private static String toAboutAKilometre(double degrees) {
        return BigDecimal.valueOf(degrees).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private <T> T ask(Long userId, Supplier<T> request) {
        if (!StringUtils.hasText(apiKey)) {
            throw new MapSearchFailedException();
        }
        if (!limits.allow(userId)) {
            log.warn("The map was not asked: a limit of requests is reached");
            throw new MapSearchFailedException();
        }
        try {
            return request.get();
        } catch (RestClientException e) {
            log.warn("A request to the map failed{}", FailureLog.traceOf(e));
            throw new MapSearchFailedException();
        }
    }

    private static MapPlace toMapPlace(Properties place) {
        return new MapPlace(
                place.placeId(),
                openMapObject(place.datasource()),
                place.name(),
                address(place),
                isOnTheEarth(place) ? Points.at(place.lat(), place.lon()) : null,
                kinds(place),
                access(place));
    }

    private static boolean isOnTheEarth(Properties place) {
        return place.lat() != null
                && place.lon() != null
                && Math.abs(place.lat()) <= 90
                && Math.abs(place.lon()) <= 180;
    }

    private static List<String> kinds(Properties place) {
        if (place.category() != null) {
            return List.of(place.category().split(";"));
        }
        return Objects.requireNonNullElse(place.categories(), List.of());
    }

    private static String openMapObject(Datasource source) {
        if (source == null || source.raw() == null || !"openstreetmap".equals(source.sourcename())) {
            return null;
        }
        OpenMapTags raw = source.raw();
        String type =
                switch (raw.type()) {
                    case "n" -> "node";
                    case "w" -> "way";
                    case "r" -> "relation";
                    case null, default -> null;
                };
        return type == null || raw.id() == null ? null : type + "/" + raw.id();
    }

    private static Address address(Properties place) {
        String city = place.city() == null ? place.county() : place.city();
        if (city == null || place.country() == null) {
            return null;
        }
        String street = place.street() == null || place.housenumber() == null
                ? place.street()
                : place.housenumber() + " " + place.street();
        return new Address(street, city, place.state(), place.postcode(), place.country());
    }

    private static List<String> access(Properties place) {
        return Stream.of(
                        place.restrictions() == null
                                ? null
                                : place.restrictions().access(),
                        place.datasource() == null || place.datasource().raw() == null
                                ? null
                                : place.datasource().raw().access())
                .filter(Objects::nonNull)
                .toList();
    }
}
