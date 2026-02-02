package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.FootballGameMetadata;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FootballGameMetadataRepository extends JpaRepository<FootballGameMetadata, Long> {}
