package com.wilton.playground.common.service.geo;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface LocationService {
    Optional<Location> getLocation(Long id);

    Window<Location> getLocations(Set<Long> ids, Scrollable scrollable);

    Location saveLocation(Location location);
}
