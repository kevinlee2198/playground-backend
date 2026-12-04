package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserBlock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    Optional<UserBlock> findByBlocker_IdAndBlocked_Id(Long blockerId, Long blockedId);

    boolean existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(
            Long blockerId1, Long blockedId1, Long blockerId2, Long blockedId2);

    Window<UserBlock> findByBlocker_Id(Long blockerId, ScrollPosition position, Limit limit, Sort sort);

    Window<UserBlock> findByBlocker_IdOrBlocked_Id(
            Long blockerId, Long blockedId, ScrollPosition position, Limit limit, Sort sort);

    @Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from UserBlock b"
            + " where (b.blocker.id in :users and b.blocked.id in :others)"
            + " or (b.blocker.id in :others and b.blocked.id in :users)")
    List<UserBlockPairRow> findPairsBetween(
            @Param("users") Collection<Long> users, @Param("others") Collection<Long> others);
}
