package com.wilton.playground.common.api.geo.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.HasLocationGraphQLDto;
import com.wilton.playground.common.api.geo.dto.LocationGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.service.geo.LocationService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LocationController {
    private final LocationService locationService;
    private final ConversionService conversionService;

    @Autowired
    public LocationController(LocationService locationService, ConversionService conversionService) {
        this.locationService = locationService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "HasLocation", field = "location")
    public Map<HasLocationGraphQLDto, LocationGraphQLDto> location(List<HasLocationGraphQLDto> dtos) {
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<HasLocationGraphQLDto, LocationGraphQLDto> response = new HashMap<>();
        Map<Long, HasLocationGraphQLDto> dtosByLocationId = dtos.stream()
                .filter(dto -> dto.getLocationId() != null)
                .collect(Collectors.toMap(HasLocationGraphQLDto::getLocationId, Function.identity()));

        if (dtosByLocationId.isEmpty()) {
            return response;
        }

        boolean hasNext;
        do {
            Window<Location> window =
                    locationService.getLocations(dtosByLocationId.keySet(), new Scrollable(position, limit, sort));

            for (Location location : window) {
                response.put(
                        dtosByLocationId.get(location.getId()),
                        conversionService.convert(location, LocationGraphQLDto.class));
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }
}
