package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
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

public interface GroupMembershipRepository extends JpaRepository<GroupMembership, Long> {

    Optional<GroupMembership> findByGroupIdAndUserIdAndDepartedAtIsNull(Long groupId, Long userId);

    List<GroupMembership> findByGroupIdInAndUserIdAndDepartedAtIsNull(Collection<Long> groupIds, Long userId);

    List<GroupMembership> findByGroupIdAndDepartedAtIsNull(Long groupId);

    List<GroupMembership> findByUserIdAndDepartedAtIsNull(Long userId);

    @Query("select m.groupId as groupId, m.role as role from GroupMembership m"
            + " where m.userId = :userId and m.departedAt is null")
    List<GroupRoleRow> findRoleRowsByUserId(@Param("userId") Long userId);

    long countByGroupIdAndRoleAndDepartedAtIsNull(Long groupId, GroupRole role);

    long countByGroupIdAndDepartedAtIsNull(Long groupId);

    List<GroupMembership> findTop3ByGroupIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(
            Long groupId, GroupRole role);

    List<GroupMembership> findByGroupIdAndRoleAndDepartedAtIsNull(Long groupId, GroupRole role);

    Window<GroupMembership> findByGroupIdAndDepartedAtIsNull(
            Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<GroupMembership> findByGroupIdAndRoleAndDepartedAtIsNull(
            Long groupId, GroupRole role, ScrollPosition position, Limit limit, Sort sort);

    Window<GroupMembership> findByGroupIdAndDepartedAtIsNotNull(
            Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<GroupMembership> findByUserIdAndRoleAndDepartedAtIsNull(
            Long userId, GroupRole role, ScrollPosition position, Limit limit, Sort sort);
}
