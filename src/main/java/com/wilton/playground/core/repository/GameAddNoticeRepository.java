package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameAddNotice;
import com.wilton.playground.core.domain.GameUserId;
import java.util.Collection;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameAddNoticeRepository extends JpaRepository<GameAddNotice, GameUserId> {

    @Query("select n.id.userId from GameAddNotice n where n.id.gameId = :gameId and n.id.userId in :userIds")
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
