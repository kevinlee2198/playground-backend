package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TennisTeamMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisTeamMetadataRepository extends JpaRepository<TennisTeamMetadata, Long> {
    Optional<TennisTeamMetadata> findByTeamInstanceId(Long teamInstanceId);
}
