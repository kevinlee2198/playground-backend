package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserBlock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    String COUNTERPART_IDS = "select blocked_id from user_block where blocker_id = :userId"
            + " union all select blocker_id from user_block where blocked_id = :userId";

    @Query(value = COUNTERPART_IDS, nativeQuery = true)
    Set<Long> findCounterpartIdsOf(@Param("userId") Long userId);

    Optional<UserBlock> findByBlocker_IdAndBlocked_Id(Long blockerId, Long blockedId);

    boolean existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(
            Long blockerId1, Long blockedId1, Long blockerId2, Long blockedId2);

    Window<UserBlock> findByBlocker_Id(Long blockerId, ScrollPosition position, Limit limit, Sort sort);

    @Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from UserBlock b"
            + " where (b.blocker.id in :users and b.blocked.id in :others)"
            + " or (b.blocker.id in :others and b.blocked.id in :users)")
    List<UserBlockPairRow> findPairsBetween(
            @Param("users") Collection<Long> users, @Param("others") Collection<Long> others);

    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "select count(pg_advisory_xact_lock(k)) from (select distinct hashtextextended(x, 0) as k"
                    + " from unnest(cast(:keys as text[])) x order by k) s",
            nativeQuery = true)
    Long lockPairs(@Param("keys") String[] keys);
}
