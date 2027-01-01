package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, Long>, JpaSpecificationExecutor<Membership> {

    String TAKEN_NAME = "m.endReason = com.wilton.playground.league.shared.domain.MembershipEndReason.CLAIMED"
            + " and p.userId is not null and p.name is not null";

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(Long communityId, Long userId);

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByCommunityIdAndPerson_IdAndEndedAtIsNull(Long communityId, Long personId);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(Collection<Long> communityIds, Long userId);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByCommunityIdAndPerson_UserIdInAndEndedAtIsNull(Long communityId, Collection<Long> userIds);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByCommunityIdInAndPerson_UserIdInAndEndedAtIsNull(
            Collection<Long> communityIds, Collection<Long> userIds);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByCommunityIdInAndPerson_IdInAndEndedAtIsNull(
            Collection<Long> communityIds, Collection<Long> personIds);

    @Query("""
            select distinct m from Membership m join fetch m.person p, Person given
            where m.communityId in :communityIds and m.endedAt is null
              and given.id in :personIds and (p.id = given.id or p.userId = given.userId)""")
    List<Membership> findActiveOfSamePersons(
            @Param("communityIds") Collection<Long> communityIds, @Param("personIds") Collection<Long> personIds);

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByCommunityIdAndRequestId(Long communityId, UUID requestId);

    @EntityGraph(attributePaths = "person")
    Optional<Membership> findByIdAndEndedAtIsNull(Long id);

    @EntityGraph(attributePaths = "person")
    List<Membership> findByIdInAndEndedAtIsNull(Collection<Long> ids);

    @Query("select m from Membership m join fetch m.person p where m.id in :ids and " + TAKEN_NAME)
    List<Membership> findTakenNames(@Param("ids") Collection<Long> ids);

    @Query("select m from Membership m join fetch m.person p where m.id in :ids and (m.endedAt is null or " + TAKEN_NAME
            + ")")
    List<Membership> findActiveAndTakenNames(@Param("ids") Collection<Long> ids);

    @Query("select m from Membership m join fetch m.person p"
            + " where m.communityId in :communityIds and p.userId in :userIds and " + TAKEN_NAME + " order by m.id")
    List<Membership> findTakenNames(
            @Param("communityIds") Collection<Long> communityIds, @Param("userIds") Collection<Long> userIds);

    boolean existsByCommunityIdAndPerson_UserIdAndEndedAtIsNull(Long communityId, Long userId);

    @Query("""
            select p from Membership m join m.person p
            where m.communityId = :communityId and m.endedAt > :since
              and not exists (
                select 1 from Membership other join other.person o
                where other.communityId = m.communityId and other.endedAt is null
                  and (o.id = p.id or o.userId = p.userId))""")
    List<Person> findPersonsWhoLeftSince(@Param("communityId") Long communityId, @Param("since") Instant since);

    @Query("select m.communityId from Membership m where m.id = :id")
    Optional<Long> findCommunityIdById(@Param("id") Long id);

    @Query("select m.communityId from Membership m where m.person.id = :personId and m.endedAt is null")
    List<Long> findCommunityIdsByPersonId(@Param("personId") Long personId);

    @Query("select m.person.userId from Membership m"
            + " where m.communityId = :communityId and m.person.userId is not null and m.endedAt is null")
    Set<Long> findUserIds(@Param("communityId") Long communityId);

    @Query("select m.communityId as communityId, m.person.userId as userId from Membership m"
            + " where m.communityId in :communityIds and m.person.userId is not null and m.endedAt is null")
    List<CommunityAccountRow> findAccountRowsByCommunityIdIn(@Param("communityIds") Collection<Long> communityIds);

    @Query("select m.person.userId from Membership m"
            + " where m.communityId = :communityId and m.role = :role and m.person.userId is not null"
            + " and m.endedAt is null")
    Set<Long> findUserIdsByRole(@Param("communityId") Long communityId, @Param("role") MembershipRole role);

    @Query("""
            select m.person.userId from Membership m
            where m.role = com.wilton.playground.league.shared.domain.MembershipRole.ADMIN and m.endedAt is null
              and (m.communityId = :communityId
                or m.communityId = (select l.organizationId from League l where l.id = :communityId))""")
    Set<Long> findUserIdsOfAdmins(@Param("communityId") Long communityId);

    @Query("""
            select m.communityId from Membership m
            where m.communityId in :communityIds and m.endedAt is null
              and m.role = com.wilton.playground.league.shared.domain.MembershipRole.ADMIN
              and not exists (
                select 1 from League l where l.id = m.communityId and l.organizationId is not null)
            group by m.communityId
            having count(m) = 1""")
    Set<Long> findCommunityIdsWithOneAdmin(@Param("communityIds") Collection<Long> communityIds);

    @Query("""
            select m.communityId as communityId, c.kind as kind, m.role as role
            from Membership m join Community c on c.id = m.communityId
            where m.person.userId = :userId and m.endedAt is null
            union all
            select l.id as communityId, l.kind as kind, m.role as role
            from Membership m join League l on l.organizationId = m.communityId
            where m.person.userId = :userId and m.endedAt is null
              and m.role = com.wilton.playground.league.shared.domain.MembershipRole.ADMIN""")
    List<CommunityRoleRow> findRoleRowsByUserId(@Param("userId") Long userId);
}
