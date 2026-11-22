package com.wilton.playground.core.repository.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballIndividualMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BasketballIndividualMetadataRepository extends JpaRepository<BasketballIndividualMetadata, Long> {
    Optional<BasketballIndividualMetadata> findByIndividualParticipant_Id(Long individualParticipantId);

    Window<BasketballIndividualMetadata> findByIdIn(
            Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
