package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameAthleteRepository extends JpaRepository<GameAthlete, Long> {

    @Query("select p.person from GameAthlete p where p.game.id = :gameId")
    List<Person> findPersonsByGameId(@Param("gameId") Long gameId);

    @Query("select p.person.userId from GameAthlete p"
            + " where p.game.id = :gameId and p.plays and p.person.userId is not null")
    Set<Long> findUserIdsByGameId(@Param("gameId") Long gameId);

    /** The accounts of everybody with a place in the game, whatever they answered. */
    @Query("select p.person.userId from GameAthlete p where p.game.id = :gameId and p.person.userId is not null")
    Set<Long> findPlaceUserIdsByGameId(@Param("gameId") Long gameId);

    /** Those of these accounts who play on a side. Somebody who comes and has no side yet is not among them. */
    @Query("select p.person.userId from GameAthlete p"
            + " where p.game.id = :gameId and p.plays and p.side is not null and p.person.userId in :userIds")
    Set<Long> findUserIdsOnASide(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findBySide_IdInAndPlaysTrueOrderByIdAsc(Collection<Long> sideIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdOrderByIdAsc(Long gameId);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdInOrderByIdAsc(Collection<Long> gameIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdInAndPerson_UserId(Collection<Long> gameIds, Long userId);

    @EntityGraph(attributePaths = "side")
    Optional<GameAthlete> findByGame_IdAndPerson_UserId(Long gameId, Long userId);

    @EntityGraph(attributePaths = "side")
    Optional<GameAthlete> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    @Query("""
            select new com.wilton.playground.core.repository.AthletePlaceRow(
                p.game.id, p.side.id, p.person.userId, p.answer, p.plays)
            from GameAthlete p where p.game.id in :gameIds""")
    List<AthletePlaceRow> findPlaceRowsByGameIdIn(@Param("gameIds") Collection<Long> gameIds);

    @Query("select p.side.id as sideId, p.id as athleteId, p.person.userId as userId"
            + " from GameAthlete p where p.game.id = :gameId and p.id in :ids")
    List<SideRosterRow> findRosterRowsInGame(@Param("gameId") Long gameId, @Param("ids") Collection<Long> ids);

    List<GameAthlete> findByGame_IdInAndAnswerOrderByWaitingSinceAscIdAsc(Collection<Long> gameIds, GameAnswer answer);

    Optional<GameAthlete> findByIdAndGame_Id(Long id, Long gameId);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdAndIdIn(Long gameId, Collection<Long> ids);

    long countBySide_IdAndPlaysTrue(Long sideId);

    @Query("""
            select p.person.id as personId, coalesce(g.leagueId, g.groupId) as communityId, count(p) as games
            from GameAthlete p join p.game g
            where p.plays and p.person.id in :personIds and coalesce(g.leagueId, g.groupId) in :communityIds
            group by p.person.id, coalesce(g.leagueId, g.groupId)""")
    List<CommunityGamesRow> countGamesInCommunities(
            @Param("personIds") Collection<Long> personIds, @Param("communityIds") Collection<Long> communityIds);

    @Modifying
    @Query("delete from GameAthlete p where p.side.id = :sideId"
            + " and p.person.id in (select person.id from Person person where person.userId in :userIds)")
    void deleteBySideIdAndUserIdIn(@Param("sideId") Long sideId, @Param("userIds") Collection<Long> userIds);
}
