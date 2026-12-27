package com.wilton.playground.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(GameOwnershipResolver.class)
class GameOwnershipResolverTest extends AbstractDataJpaTest {

    @Autowired
    private GameOwnershipResolver resolver;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void resolve_afterRolesChangeInTheDatabase_returnsTheCurrentOwner() {
        long gameId = insertGame();
        long a = insertUser(1L);
        long b = insertUser(2L);
        persistMember(gameId, a, GameRole.OWNER);
        persistMember(gameId, b, GameRole.EDITOR);
        entityManager.flush();
        assertThat(resolver.resolve(gameId)).isEqualTo(new GameOwnership(a, List.of(b)));

        jdbc.update(
                "UPDATE game_member SET role = CASE role WHEN 'OWNER' THEN 'EDITOR' ELSE 'OWNER' END"
                        + " WHERE game_id = ?",
                gameId);

        assertThat(resolver.resolve(gameId)).isEqualTo(new GameOwnership(b, List.of(a)));
    }

    @Test
    void resolve_ownerAndEditorsInIdOrder_asToday() {
        long gameId = insertGame();
        long otherGameId = insertGame();
        long owner = insertUser(1L);
        long laterUser = insertUser(3L);
        long earlierUser = insertUser(2L);
        persistMember(gameId, laterUser, GameRole.EDITOR);
        persistMember(gameId, owner, GameRole.OWNER);
        persistMember(gameId, earlierUser, GameRole.EDITOR);
        persistMember(otherGameId, owner, GameRole.EDITOR);
        entityManager.flush();
        entityManager.clear();

        assertThat(resolver.resolve(gameId)).isEqualTo(new GameOwnership(owner, List.of(laterUser, earlierUser)));
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('TENNIS', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private long insertUser(long id) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Own', 'Er', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "ownership-sub-" + id)
                .setParameter("username", "ownership" + id)
                .executeUpdate();
        return id;
    }

    private void persistMember(long gameId, long userId, GameRole role) {
        GameMember member = new GameMember();
        member.setGame(entityManager.getReference(Game.class, gameId));
        member.setUser(entityManager.getReference(PlaygroundUser.class, userId));
        member.setRole(role);
        entityManager.persist(member);
    }
}
