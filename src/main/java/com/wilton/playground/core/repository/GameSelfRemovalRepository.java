package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameUserId;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSelfRemovalRepository extends JpaRepository<GameSelfRemoval, GameUserId> {

    @Query("select r.id.userId from GameSelfRemoval r where r.id.gameId = :gameId and r.id.userId in :userIds")
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);

    List<GameSelfRemoval> findById_GameIdIn(Collection<Long> gameIds);

    @Modifying(flushAutomatically = true)
    @Query("delete from GameSelfRemoval r where r.id.gameId = :gameId and r.id.userId = :userId")
    int deleteForGameAndUser(@Param("gameId") Long gameId, @Param("userId") Long userId);
}
