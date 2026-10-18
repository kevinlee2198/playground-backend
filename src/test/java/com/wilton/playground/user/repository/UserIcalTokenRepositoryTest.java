package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.UserIcalToken;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class UserIcalTokenRepositoryTest extends AbstractDataJpaTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private UserIcalTokenRepository userIcalTokenRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser(USER_ID, "ical-test-sub", "icaltestuser");
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class InsertIfAbsent {

        @Test
        void firstInsertStores_secondIsIgnored() {
            assertThat(userIcalTokenRepository.insertIfAbsent(USER_ID, "first")).isEqualTo(1);
            assertThat(userIcalTokenRepository.insertIfAbsent(USER_ID, "second"))
                    .isZero();

            assertThat(userIcalTokenRepository.findTokenByUserId(USER_ID)).contains("first");
        }
    }

    @Nested
    class Upsert {

        @Test
        void insertsWhenAbsent() {
            userIcalTokenRepository.upsert(USER_ID, "fresh");

            assertThat(userIcalTokenRepository.findTokenByUserId(USER_ID)).contains("fresh");
        }

        @Test
        void replacesExistingToken() {
            userIcalTokenRepository.insertIfAbsent(USER_ID, "old");

            userIcalTokenRepository.upsert(USER_ID, "new");

            assertThat(userIcalTokenRepository.findTokenByUserId(USER_ID)).contains("new");
            assertThat(userIcalTokenRepository.findByToken("old")).isEmpty();
        }
    }

    @Nested
    class FindByToken {

        @Test
        void returnsOwningUser() {
            userIcalTokenRepository.insertIfAbsent(USER_ID, "abc");

            assertThat(userIcalTokenRepository.findByToken("abc"))
                    .map(UserIcalToken::getUserId)
                    .contains(USER_ID);
        }

        @Test
        void unknownToken_returnsEmpty() {
            assertThat(userIcalTokenRepository.findByToken("missing")).isEmpty();
        }
    }

    @Nested
    class FindTokenByUserId {

        @Test
        void noRow_returnsEmpty() {
            assertThat(userIcalTokenRepository.findTokenByUserId(USER_ID)).isEmpty();
        }
    }

    @Test
    void tokenIsUniqueAcrossUsers() {
        insertUser(2L, "ical-test-sub-2", "icaltestuser2");
        userIcalTokenRepository.insertIfAbsent(USER_ID, "same");

        assertThatThrownBy(() -> userIcalTokenRepository.insertIfAbsent(2L, "same"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingUserCascades() {
        userIcalTokenRepository.insertIfAbsent(USER_ID, "abc");

        entityManager
                .createNativeQuery("DELETE FROM playground_user WHERE id = :id")
                .setParameter("id", USER_ID)
                .executeUpdate();

        assertThat(userIcalTokenRepository.findTokenByUserId(USER_ID)).isEmpty();
    }

    private void insertUser(Long id, String keycloakSub, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Ical', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", keycloakSub)
                .setParameter("username", username)
                .executeUpdate();
    }
}
