package com.wilton.playground.common.api.geo.controller;

import com.wilton.playground.common.api.HasLocationGraphQLDto;
import com.wilton.playground.common.api.geo.dto.LocationGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.service.geo.LocationService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LocationController {
    private final LocationService locationService;
    private final ConversionService conversionService;

    @Autowired
    LocationController(LocationService locationService, ConversionService conversionService) {
        this.locationService = locationService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "HasLocation", field = "location")
    public Map<HasLocationGraphQLDto, LocationGraphQLDto> location(List<HasLocationGraphQLDto> dtos) {
        Scrollable scrollable = Scrollable.unbounded();

        Map<HasLocationGraphQLDto, LocationGraphQLDto> response = new HashMap<>();
        Map<Long, List<HasLocationGraphQLDto>> dtosByLocationId = dtos.stream()
                .filter(dto -> dto.getLocationId() != null)
                .collect(Collectors.groupingBy(HasLocationGraphQLDto::getLocationId));

        if (dtosByLocationId.isEmpty()) {
            return response;
        }

        boolean hasNext;
        do {
            Window<Location> window = locationService.getLocations(dtosByLocationId.keySet(), scrollable);

            for (Location location : window) {
                LocationGraphQLDto locationDto = conversionService.convert(location, LocationGraphQLDto.class);
                dtosByLocationId.get(location.getId()).forEach(dto -> response.put(dto, locationDto));
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
