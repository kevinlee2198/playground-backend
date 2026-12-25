package com.wilton.playground.core.repository.score;

import com.wilton.playground.core.domain.score.SetsScore;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SetsScoreRepository extends JpaRepository<SetsScore, Long> {
    @EntityGraph(attributePaths = "sets")
    List<SetsScore> findByTeamInstance_IdIn(Collection<Long> teamInstanceIds);

    @EntityGraph(attributePaths = "sets")
    List<SetsScore> findByIndividualParticipant_IdIn(Collection<Long> individualParticipantIds);
}
