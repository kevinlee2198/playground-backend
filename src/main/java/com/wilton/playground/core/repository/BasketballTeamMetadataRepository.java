package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BasketballTeamMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BasketballTeamMetadataRepository extends JpaRepository<BasketballTeamMetadata, Long> {
    Optional<BasketballTeamMetadata> findByTeamInstanceId(Long teamInstanceId);
}
