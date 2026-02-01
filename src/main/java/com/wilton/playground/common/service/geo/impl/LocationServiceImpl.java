package com.wilton.playground.common.service.geo.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.repository.geo.LocationRepository;
import com.wilton.playground.common.service.geo.LocationService;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;

@Service
public class LocationServiceImpl implements LocationService {
    private final LocationRepository locationRepository;

    @Autowired
    public LocationServiceImpl(LocationRepository locationRepository) {
        this.locationRepository = locationRepository;
    }

    @Override
    public Optional<Location> getLocation(Long id) {
        return locationRepository.findById(id);
    }

    @Override
    public Window<Location> getLocations(Set<Long> ids, Scrollable scrollable) {
        return locationRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    public Location saveLocation(Location location) {
        Address addr = location.getAddress();
        return locationRepository
                .findByAddress_StreetAndAddress_CityAndAddress_StateAndAddress_PostalCodeAndAddress_Country(
                        addr.getStreet(), addr.getCity(), addr.getState(), addr.getPostalCode(), addr.getCountry())
                .orElseGet(() -> locationRepository.save(location));
    }
}
