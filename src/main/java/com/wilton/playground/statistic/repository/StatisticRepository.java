package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface StatisticRepository<T extends AbstractStatistic>
        extends JpaRepository<T, Long>, JpaSpecificationExecutor<T> {

    List<T> findByGame_IdAndUser_IdInOrderByUser_IdAsc(Long gameId, Collection<Long> userIds);
}
