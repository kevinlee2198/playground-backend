package com.wilton.playground.core.repository.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisIndividualMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisIndividualMetadataRepository extends JpaRepository<TennisIndividualMetadata, Long> {
    Optional<TennisIndividualMetadata> findByIndividualParticipant_Id(Long individualParticipantId);

    @EntityGraph(attributePaths = "sets")
    Window<TennisIndividualMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
