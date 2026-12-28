package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Venue;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VenueRepository extends JpaRepository<Venue, Long> {}
