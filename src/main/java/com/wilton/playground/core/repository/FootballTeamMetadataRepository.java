package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.FootballTeamMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FootballTeamMetadataRepository extends JpaRepository<FootballTeamMetadata, Long> {
    Optional<FootballTeamMetadata> findByTeamInstanceId(Long teamInstanceId);
}
