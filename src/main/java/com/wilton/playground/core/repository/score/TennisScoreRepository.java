package com.wilton.playground.core.repository.score;

import com.wilton.playground.core.domain.score.TennisScore;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisScoreRepository extends JpaRepository<TennisScore, Long> {
    @EntityGraph(attributePaths = "sets")
    List<TennisScore> findByTeamInstance_IdIn(Collection<Long> teamInstanceIds);

    @EntityGraph(attributePaths = "sets")
    List<TennisScore> findByIndividualParticipant_IdIn(Collection<Long> individualParticipantIds);
}
