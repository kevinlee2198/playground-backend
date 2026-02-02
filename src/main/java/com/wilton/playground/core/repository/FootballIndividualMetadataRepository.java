package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.FootballIndividualMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FootballIndividualMetadataRepository extends JpaRepository<FootballIndividualMetadata, Long> {
    Optional<FootballIndividualMetadata> findByIndividualParticipantId(Long individualParticipantId);
}
