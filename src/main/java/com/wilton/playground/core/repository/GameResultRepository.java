package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameResult;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameResultRepository extends JpaRepository<GameResult, Long> {

    List<GameResult> findAllByIdIn(Collection<Long> gameIds);

    @Query("select r.id from GameResult r where r.id in :ids")
    Set<Long> findIdsByIdIn(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameResult> findWithLockById(Long id);
}
