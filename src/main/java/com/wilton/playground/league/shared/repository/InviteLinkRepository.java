package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.InviteLink;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InviteLinkRepository extends JpaRepository<InviteLink, Long> {

    Optional<InviteLink> findByCommunityIdAndTeamIdIsNullAndRevokedAtIsNull(Long communityId);

    Optional<InviteLink> findByCommunityIdAndTeamIdIsNullAndRevokedAtIsNullAndExpiresAtAfter(
            Long communityId, Instant now);

    Optional<InviteLink> findByTeamIdAndRevokedAtIsNull(Long teamId);

    List<InviteLink> findByTeamIdInAndRevokedAtIsNullAndExpiresAtAfter(Collection<Long> teamIds, Instant now);

    @Query("select l.communityId from InviteLink l where l.id = :id")
    Optional<Long> findCommunityIdById(@Param("id") Long id);

    @Query("""
            select l from InviteLink l join Community c on c.id = l.communityId
            where l.token = :token and l.revokedAt is null and l.expiresAt > :now and c.archivedAt is null
              and not exists (
                select 1 from Membership removed
                where removed.communityId = l.communityId and removed.person.userId = :userId
                  and removed.endReason = com.wilton.playground.league.shared.domain.MembershipEndReason.REMOVED
                  and not exists (
                    select 1 from Membership later
                    where later.communityId = removed.communityId and later.person.userId = :userId
                      and (later.endedAt is null or later.endedAt > removed.endedAt)))
              and (l.teamId is null or exists (
                select 1 from LeagueTeam t join Season s on s.id = t.seasonId
                where t.id = l.teamId and t.archivedAt is null
                  and s.status = com.wilton.playground.league.competition.domain.SeasonStatus.ACTIVE))
              and not exists (
                select 1 from LeagueTeamPlayer takenOff
                where takenOff.teamId = l.teamId and takenOff.person.userId = :userId
                  and takenOff.endReason = com.wilton.playground.league.shared.domain.MembershipEndReason.REMOVED
                  and not exists (
                    select 1 from LeagueTeamPlayer later
                    where later.teamId = takenOff.teamId and later.person.userId = :userId
                      and (later.endedAt is null or later.endedAt > takenOff.endedAt)))""")
    Optional<InviteLink> findWorking(
            @Param("token") String token, @Param("now") Instant now, @Param("userId") Long userId);

    @Modifying
    @Query("""
            update InviteLink l set l.revokedAt = :now, l.lastModifiedDate = :now, l.lastModifiedBy = :actorId
            where l.communityId = :communityId and l.revokedAt is null""")
    void revokeAll(@Param("communityId") Long communityId, @Param("now") Instant now, @Param("actorId") Long actorId);

    @Modifying
    @Query("""
            update InviteLink l set l.revokedAt = :now, l.lastModifiedDate = :now, l.lastModifiedBy = :actorId
            where l.teamId = :teamId and l.revokedAt is null""")
    void revokeOfTeam(@Param("teamId") Long teamId, @Param("now") Instant now, @Param("actorId") Long actorId);
}
