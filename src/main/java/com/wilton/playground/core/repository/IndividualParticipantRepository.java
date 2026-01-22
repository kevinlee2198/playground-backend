package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.IndividualParticipant;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IndividualParticipantRepository extends JpaRepository<IndividualParticipant, Long> {
    Optional<IndividualParticipant> findByGame_IdAndPlayer_Id(Long gameId, Long playerId);

    Window<IndividualParticipant> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByGame_IdAndPlayer_Id(Long gameId, Long playerId);
}
