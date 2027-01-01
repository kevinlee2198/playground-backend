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

    @Query("select p.person.userId from GameAthlete p where p.game.id = :gameId and p.person.userId is not null")
    Set<Long> findPlaceUserIdsByGameId(@Param("gameId") Long gameId);

    @Query("select p.person.userId from GameAthlete p"
            + " where p.game.id = :gameId and p.plays and p.side is not null and p.person.userId in :userIds")
    Set<Long> findUserIdsOnASide(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdAndPlaysTrueAndSideIsNotNullOrderByIdAsc(Long gameId);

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
    Optional<GameAthlete> findByGame_IdAndPerson_Id(Long gameId, Long personId);

    @EntityGraph(attributePaths = "side")
    Optional<GameAthlete> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    @Query("""
            select new com.wilton.playground.core.repository.AthletePlaceRow(
                p.id, p.game.id, p.side.id, person.userId, p.answer, p.plays, host.userId)
            from GameAthlete p join p.person person left join p.broughtBy broughtBy left join broughtBy.person host
            where p.game.id in :gameIds""")
    List<AthletePlaceRow> findPlaceRowsByGameIdIn(@Param("gameIds") Collection<Long> gameIds);

    @Query("""
            select side.id as sideId, p.id as athleteId, person.userId as userId, side.leagueTeamId as leagueTeamId,
                host.userId as broughtByUserId
            from GameAthlete p join p.person person left join p.side side
                left join p.broughtBy broughtBy left join broughtBy.person host
            where p.game.id = :gameId and p.id in :ids""")
    List<SideRosterRow> findRosterRowsInGame(@Param("gameId") Long gameId, @Param("ids") Collection<Long> ids);

    List<GameAthlete> findByBroughtBy_IdIn(Collection<Long> hostAthleteIds);

    @Query("select p.id from GameAthlete p where p.broughtBy.id in :hostAthleteIds")
    Set<Long> findIdsOfGuestsOf(@Param("hostAthleteIds") Collection<Long> hostAthleteIds);

    @Query("select p.id from GameAthlete p where p.broughtBy.side.id = :hostSideId")
    Set<Long> findIdsOfGuestsOfSide(@Param("hostSideId") Long hostSideId);

    @Query("select p.id from GameAthlete p where p.id in :ids and p.person.userId = :userId")
    Set<Long> findIdsOfUserAmong(@Param("ids") Collection<Long> ids, @Param("userId") Long userId);

    @EntityGraph(attributePaths = "side")
    Optional<GameAthlete> findByGame_IdAndPerson_IdAndPerson_AddedByUserId(
            Long gameId, Long personId, Long addedByUserId);

    List<GameAthlete> findByGame_IdInAndAnswer(Collection<Long> gameIds, GameAnswer answer);

    Optional<GameAthlete> findByIdAndGame_Id(Long id, Long gameId);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findByGame_IdAndIdIn(Long gameId, Collection<Long> ids);

    @Query("""
            select p from GameAthlete p join fetch p.game
            where p.person.id in :personIds and exists (
                select 1 from GameAthlete other
                where other.game = p.game and other.person.id <> p.person.id and other.person.userId = :userId)""")
    List<GameAthlete> findInGamesWithAnotherRowOf(
            @Param("userId") Long userId, @Param("personIds") Collection<Long> personIds);

    @Modifying
    @Query(
            value = "INSERT INTO game_athlete (game_id, side_id, person_id,"
                    + " created_by, last_modified_by, created_date, last_modified_date)"
                    + " SELECT s.game_id, s.id, player.person_id, :addedBy, :addedBy, now(), now()"
                    + " FROM unnest(cast(:sideIds AS bigint[]), cast(:personIds AS bigint[]))"
                    + " WITH ORDINALITY AS player(side_id, person_id, position)"
                    + " JOIN game_side s ON s.id = player.side_id ORDER BY player.position",
            nativeQuery = true)
    void insertPlayers(
            @Param("sideIds") Long[] sideIds, @Param("personIds") Long[] personIds, @Param("addedBy") Long addedBy);

    long countBySide_IdAndPlaysTrue(Long sideId);

    long countByGame_IdAndPlaysTrue(Long gameId);

    @Query("""
            select p.person.id as personId, coalesce(g.leagueId, g.groupId) as communityId, count(p) as games
            from GameAthlete p join p.game g
            where p.plays and p.person.id in :personIds and coalesce(g.leagueId, g.groupId) in :communityIds
            group by p.person.id, coalesce(g.leagueId, g.groupId)""")
    List<CommunityGamesRow> countGamesInCommunities(
            @Param("personIds") Collection<Long> personIds, @Param("communityIds") Collection<Long> communityIds);
}
