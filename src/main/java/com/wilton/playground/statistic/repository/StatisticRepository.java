package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface StatisticRepository<T extends AbstractStatistic>
        extends JpaRepository<T, Long>, JpaSpecificationExecutor<T> {

    List<T> findByAthlete_IdInOrderByAthlete_IdAsc(Collection<Long> athleteIds);

    @EntityGraph(attributePaths = "athlete.person")
    List<T> findByAthlete_Game_IdInAndAthlete_PlaysTrueOrderByAthlete_IdAsc(Collection<Long> gameIds);

    @EntityGraph(attributePaths = "athlete")
    List<T> findByAthlete_Game_IdIn(Collection<Long> gameIds);
}
