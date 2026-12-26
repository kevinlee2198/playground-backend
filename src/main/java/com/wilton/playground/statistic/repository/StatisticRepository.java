package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

@NoRepositoryBean
public interface StatisticRepository<T extends AbstractStatistic>
        extends JpaRepository<T, Long>, JpaSpecificationExecutor<T> {

    List<T> findByGame_IdAndUser_IdInOrderByUser_IdAsc(Long gameId, Collection<Long> userIds);

    List<T> findByGame_IdInOrderByUser_IdAsc(Collection<Long> gameIds);

    @Modifying(flushAutomatically = true)
    @Query("delete from #{#entityName} s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
