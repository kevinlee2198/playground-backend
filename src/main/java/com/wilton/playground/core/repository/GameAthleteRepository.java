package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameAthleteRepository extends JpaRepository<GameAthlete, Long> {

    @Query("select p.person from GameAthlete p where p.game.id = :gameId")
    List<Person> findPersonsByGameId(@Param("gameId") Long gameId);

    @Query("select p.person.userId from GameAthlete p where p.game.id = :gameId and p.person.userId is not null")
    Set<Long> findUserIdsByGameId(@Param("gameId") Long gameId);

    @Query("select p.person.userId from GameAthlete p where p.game.id = :gameId and p.person.userId in :userIds")
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @Query("select p.side.id as sideId, u as user from GameAthlete p join PlaygroundUser u on u.id = p.person.userId"
            + " where p.side.id in :sideIds order by p.id")
    List<SideAccountRow> findAccountsBySideIdIn(@Param("sideIds") Collection<Long> sideIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findBySide_IdInAndPerson_UserIdIsNullOrderByIdAsc(Collection<Long> sideIds);

    @EntityGraph(attributePaths = "person")
    List<GameAthlete> findBySide_IdInOrderByIdAsc(Collection<Long> sideIds);

    @Query("select p.side.id as sideId, p.game.id as gameId, p.id as playerId, p.person.userId as userId"
            + " from GameAthlete p where p.id in :ids")
    List<SideRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);

    boolean existsBySide_IdAndPerson_UserId(Long sideId, Long userId);

    long countBySide_Id(Long sideId);

    @Modifying
    @Query("delete from GameAthlete p where p.side.id = :sideId"
            + " and p.person.id in (select person.id from Person person where person.userId in :userIds)")
    void deleteBySideIdAndUserIdIn(@Param("sideId") Long sideId, @Param("userIds") Collection<Long> userIds);
}
