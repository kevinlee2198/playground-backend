package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameTag;
import com.wilton.playground.core.domain.GameUserId;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameTagRepository extends JpaRepository<GameTag, GameUserId> {

    @Modifying(flushAutomatically = true)
    @Query("delete from GameTag t where t.id.gameId = :gameId and t.id.userId in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
