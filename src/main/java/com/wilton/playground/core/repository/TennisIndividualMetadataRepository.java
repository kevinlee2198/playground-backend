package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TennisIndividualMetadata;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisIndividualMetadataRepository extends JpaRepository<TennisIndividualMetadata, Long> {
    Optional<TennisIndividualMetadata> findByIndividualParticipantId(Long individualParticipantId);
}
