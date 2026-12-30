package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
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

public interface LeagueTeamRosterRepository extends JpaRepository<LeagueTeamRoster, Long> {

    List<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(Long teamId);

    @EntityGraph(attributePaths = "person")
    Window<LeagueTeamRoster> findByTeamId(Long teamId, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "person")
    Window<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(
            Long teamId, ScrollPosition position, Limit limit, Sort sort);

    Optional<LeagueTeamRoster> findByTeamIdAndPerson_IdAndRemovedAtIsNull(Long teamId, Long personId);

    @Query("""
            select r from LeagueTeamRoster r, LeagueTeam t, Season s
            where r.person.id = :personId and r.removedAt is null
              and t.id = r.teamId and s.id = t.seasonId and s.leagueId = :leagueId""")
    List<LeagueTeamRoster> findActiveInLeague(@Param("personId") Long personId, @Param("leagueId") Long leagueId);

    @Query("select r.person.userId from LeagueTeamRoster r"
            + " where r.teamId = :teamId and r.removedAt is null and r.person.userId is not null")
    Set<Long> findUserIdsOnTeam(@Param("teamId") Long teamId);

    @Query("""
            select m.id from LeagueTeamRoster r, Membership m
            where r.teamId = :teamId and r.removedAt is null
              and m.person.id = r.person.id and m.communityId = :leagueId and m.endedAt is null
            order by r.id""")
    List<Long> findMemberIdsOnTeam(@Param("teamId") Long teamId, @Param("leagueId") Long leagueId);

    @Query("""
            select count(r) > 0 from LeagueTeamRoster r
            where r.teamId = :teamId and r.person.userId = :userId and r.removedAt is null""")
    boolean existsActiveRosterByTeamIdAndUserId(@Param("teamId") Long teamId, @Param("userId") Long userId);

    @Query("""
            select s.leagueId as leagueId, r.person.id as personId, t as team
            from LeagueTeamRoster r, LeagueTeam t, Season s
            where r.person.id in :personIds
              and s.id in :seasonIds
              and r.teamId = t.id
              and t.seasonId = s.id
              and r.removedAt is null
              and t.archivedAt is null
            order by r.addedAt, r.id
            """)
    List<TeamOfPlayerRow> findTeamsOfPlayers(
            @Param("personIds") Collection<Long> personIds, @Param("seasonIds") Collection<Long> seasonIds);
}
