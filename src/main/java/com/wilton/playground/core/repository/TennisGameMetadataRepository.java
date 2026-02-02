package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TennisGameMetadata;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisGameMetadataRepository extends JpaRepository<TennisGameMetadata, Long> {}
