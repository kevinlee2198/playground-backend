package com.wilton.playground.core.repository.score;

import com.wilton.playground.core.domain.score.PointsScore;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PointsScoreRepository extends JpaRepository<PointsScore, Long> {
    List<PointsScore> findBySide_IdIn(Collection<Long> sideIds);
}
