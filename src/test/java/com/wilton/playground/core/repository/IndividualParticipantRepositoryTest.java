package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IndividualParticipantRepositoryTest extends AbstractDataJpaTest {

    private static final long USER_ID = 1L;

    @Autowired
    private IndividualParticipantRepository individualParticipantRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void countByGame_Id_countsEveryRowOfThatGame() {
        insertUser();
        long gameId = insertGame();
        long otherGameId = insertGame();
        long emptyGameId = insertGame();
        insertRow(gameId, "user_id", USER_ID);
        insertRow(gameId, "guest_participant_id", insertGuest("Dave"));
        insertRow(otherGameId, "user_id", USER_ID);
        entityManager.flush();
        entityManager.clear();

        assertThat(individualParticipantRepository.countByGame_Id(gameId)).isEqualTo(2);
        assertThat(individualParticipantRepository.countByGame_Id(otherGameId)).isEqualTo(1);
        assertThat(individualParticipantRepository.countByGame_Id(emptyGameId)).isZero();
    }

    @Test
    void findAuthRowsByIdIn_returnsIdGameAndUser_guestRowHasANullUser() {
        insertUser();
        long gameId = insertGame();
        long otherGameId = insertGame();
        long playerRow = insertRow(gameId, "user_id", USER_ID);
        long guestRow = insertRow(gameId, "guest_participant_id", insertGuest("Dave"));
        long otherRow = insertRow(otherGameId, "user_id", USER_ID);
        entityManager.flush();
        entityManager.clear();

        List<ParticipantAuthRow> rows =
                individualParticipantRepository.findAuthRowsByIdIn(List.of(playerRow, guestRow));

        assertThat(rows)
                .extracting(ParticipantAuthRow::getId, ParticipantAuthRow::getGameId, ParticipantAuthRow::getUserId)
                .containsExactlyInAnyOrder(tuple(playerRow, gameId, USER_ID), tuple(guestRow, gameId, null));
        assertThat(rows).extracting(ParticipantAuthRow::getId).doesNotContain(otherRow);
    }

    @Test
    void vacatedRow_countsInCountByGame_Id_notInFindUserIdsByGameId() {
        insertUser();
        long gameId = insertGame();
        insertRow(gameId, "user_id", USER_ID);
        insertVacatedRow(gameId);
        entityManager.flush();
        entityManager.clear();

        assertThat(individualParticipantRepository.countByGame_Id(gameId)).isEqualTo(2);
        assertThat(individualParticipantRepository.findUserIdsByGameId(gameId)).containsExactly(USER_ID);
    }

    private void insertUser() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'ip-repo-sub', 'iprepo', 'Ip', 'Repo', 'en')")
                .setParameter("id", USER_ID)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('TENNIS', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private long insertGuest(String name) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO guest_participant (display_name, added_by_user_id) "
                                + "VALUES (:name, :userId) RETURNING id")
                        .setParameter("name", name)
                        .setParameter("userId", USER_ID)
                        .getSingleResult())
                .longValue();
    }

    private long insertRow(long gameId, String column, long id) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO individual_participant (game_id, " + column
                                + ") VALUES (:gameId, :id) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("id", id)
                        .getSingleResult())
                .longValue();
    }

    private void insertVacatedRow(long gameId) {
        entityManager
                .createNativeQuery("INSERT INTO individual_participant (game_id, vacated_at) VALUES (:gameId, NOW())")
                .setParameter("gameId", gameId)
                .executeUpdate();
    }
}
