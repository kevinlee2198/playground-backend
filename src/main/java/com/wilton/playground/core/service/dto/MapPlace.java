package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Address;
import java.util.List;
import org.locationtech.jts.geom.Point;

/**
 * A place as the map describes it.
 *
 * @param mapPlaceId the provider's id in this answer, which can differ from the one that was asked for
 * @param openMapObject the place on OpenStreetMap, such as {@code way/123}; null for a place from another source, and
 *     for every place a search found
 * @param address null without a city or a country; where a place lies in no city, its county stands as the city
 * @param kinds the provider's categories, such as {@code sport.pitch}
 * @param access what the map says about who may enter, such as {@code private}; most places say nothing
 */
public record MapPlace(
        String mapPlaceId,
        String openMapObject,
        String name,
        Address address,
        Point point,
        List<String> kinds,
        List<String> access) {}
