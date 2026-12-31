package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameResult;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface GameResultRepository extends JpaRepository<GameResult, Long> {

    List<GameResult> findAllByIdIn(Collection<Long> gameIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameResult> findWithLockById(Long id);
}
