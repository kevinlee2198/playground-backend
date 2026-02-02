package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BasketballIndividualMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BasketballIndividualMetadataRepository extends JpaRepository<BasketballIndividualMetadata, Long> {
    Optional<BasketballIndividualMetadata> findByIndividualParticipantId(Long individualParticipantId);
}
