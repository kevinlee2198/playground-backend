package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, Long> {

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(Long communityId, Long userId);

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByCommunityIdAndPerson_IdAndEndedAtIsNull(Long communityId, Long personId);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(Collection<Long> communityIds, Long userId);

    boolean existsByCommunityIdAndPerson_UserIdAndEndedAtIsNull(Long communityId, Long userId);

    long countByCommunityIdAndEndedAtIsNull(Long communityId);

    long countByCommunityIdAndRoleAndEndedAtIsNull(Long communityId, MembershipRole role);

    @EntityGraph(attributePaths = "person")
    List<Membership> findTop3ByCommunityIdAndRoleAndEndedAtIsNullOrderByJoinedAtAscIdAsc(
            Long communityId, MembershipRole role);

    @EntityGraph(attributePaths = "person")
    Window<Membership> findByCommunityIdAndEndedAtIsNull(
            Long communityId, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "person")
    Window<Membership> findByCommunityIdAndRoleAndEndedAtIsNull(
            Long communityId, MembershipRole role, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "person")
    Window<Membership> findByCommunityIdAndEndedAtIsNotNull(
            Long communityId, ScrollPosition position, Limit limit, Sort sort);

    @Query("select m.communityId from Membership m where m.person.id = :personId and m.endedAt is null")
    List<Long> findCommunityIdsByPersonId(@Param("personId") Long personId);

    @Query("select m.person.userId from Membership m where m.communityId = :communityId and m.endedAt is null")
    Set<Long> findUserIds(@Param("communityId") Long communityId);

    @Query("select m.person.userId from Membership m"
            + " where m.communityId = :communityId and m.role = :role and m.endedAt is null")
    Set<Long> findUserIdsByRole(@Param("communityId") Long communityId, @Param("role") MembershipRole role);

    @Query("""
            select m.person.userId from Membership m
            where m.role = com.wilton.playground.league.shared.domain.MembershipRole.ADMIN and m.endedAt is null
              and (m.communityId = :communityId
                or m.communityId = (select l.organizationId from League l where l.id = :communityId))""")
    Set<Long> findUserIdsOfAdmins(@Param("communityId") Long communityId);

    @Query("""
            select m.communityId as communityId, c.kind as kind, m.role as role
            from Membership m join Community c on c.id = m.communityId
            where m.person.userId = :userId and m.endedAt is null""")
    List<CommunityRoleRow> findRoleRowsByUserId(@Param("userId") Long userId);
}
