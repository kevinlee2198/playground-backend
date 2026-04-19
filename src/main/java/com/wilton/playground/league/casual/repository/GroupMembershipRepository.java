package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroupMembershipRepository extends JpaRepository<GroupMembership, Long> {

    Optional<GroupMembership> findByGroupIdAndUserIdAndDepartedAtIsNull(Long groupId, Long userId);

    List<GroupMembership> findByGroupIdAndDepartedAtIsNull(Long groupId);

    List<GroupMembership> findByUserIdAndDepartedAtIsNull(Long userId);

    long countByGroupIdAndRoleAndDepartedAtIsNull(Long groupId, GroupRole role);
}
