package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMember;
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

public interface GameMemberRepository extends JpaRepository<GameMember, Long> {

    Optional<GameMember> findByGame_IdAndUser_Id(Long gameId, Long userId);

    List<GameMember> findByGame_IdInAndUser_Id(Collection<Long> gameIds, Long userId);

    Window<GameMember> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    List<GameMember> findByGame_Id(Long gameId);

    @Query("select m.user.id as userId, m.role as role from GameMember m where m.game.id = :gameId order by m.id")
    List<GameMemberRoleRow> findRoleRowsByGameId(@Param("gameId") Long gameId);
}
