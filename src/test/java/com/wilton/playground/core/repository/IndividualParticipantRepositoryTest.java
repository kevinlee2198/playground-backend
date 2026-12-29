package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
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
    void findAuthRowById_returnsGameAndUser_guestRowHasANullUser() {
        insertUser();
        long gameId = insertGame();
        long otherGameId = insertGame();
        long playerRow = insertRow(gameId, "user_id", USER_ID);
        long guestRow = insertRow(otherGameId, "guest_participant_id", insertGuest("Dave"));
        entityManager.flush();
        entityManager.clear();

        assertThat(individualParticipantRepository.findAuthRowById(playerRow))
                .get()
                .extracting(ParticipantAuthRow::getGameId, ParticipantAuthRow::getUserId)
                .containsExactly(gameId, USER_ID);
        assertThat(individualParticipantRepository.findAuthRowById(guestRow))
                .get()
                .extracting(ParticipantAuthRow::getGameId, ParticipantAuthRow::getUserId)
                .containsExactly(otherGameId, null);
        assertThat(individualParticipantRepository.findAuthRowById(999_999L)).isEmpty();
    }

    @Test
    void findAuthRowById_onlyAPlaceItsPlayerLeftIsVacated() {
        insertUser();
        long gameId = insertGame();
        long playerRow = insertRow(gameId, "user_id", USER_ID);
        long guestRow = insertRow(gameId, "guest_participant_id", insertGuest("Dave"));
        long vacatedRow = insertVacatedRow(gameId);
        entityManager.flush();
        entityManager.clear();

        assertThat(individualParticipantRepository.findAuthRowById(playerRow))
                .get()
                .extracting(ParticipantAuthRow::getVacatedAt)
                .isNull();
        assertThat(individualParticipantRepository.findAuthRowById(guestRow))
                .get()
                .extracting(ParticipantAuthRow::getVacatedAt)
                .isNull();
        assertThat(individualParticipantRepository.findAuthRowById(vacatedRow))
                .get()
                .extracting(ParticipantAuthRow::getVacatedAt)
                .isNotNull();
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
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('TENNIS', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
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
                        .createNativeQuery("INSERT INTO individual_participant (game_id, side_number, " + column
                                + ") VALUES (:gameId, 1 + (SELECT count(*) FROM individual_participant"
                                + " WHERE game_id = :gameId), :id) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("id", id)
                        .getSingleResult())
                .longValue();
    }

    private long insertVacatedRow(long gameId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO individual_participant (game_id, side_number, vacated_at)"
                                + " VALUES (:gameId, 1 + (SELECT count(*) FROM individual_participant"
                                + " WHERE game_id = :gameId), NOW()) RETURNING id")
                        .setParameter("gameId", gameId)
                        .getSingleResult())
                .longValue();
    }
}
