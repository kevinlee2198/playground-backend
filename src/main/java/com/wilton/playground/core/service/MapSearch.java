package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.MapPlace;
import java.util.List;
import java.util.Optional;
import org.locationtech.jts.geom.Point;

public interface MapSearch {

    Optional<MapPlace> findPlace(String mapPlaceId, Long userId);

    List<MapPlace> search(String text, Point near, Long userId);
}
