package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.MapPlaceId;
import com.wilton.playground.core.domain.VenueMapPlace;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VenueMapPlaceRepository extends JpaRepository<VenueMapPlace, MapPlaceId> {}
