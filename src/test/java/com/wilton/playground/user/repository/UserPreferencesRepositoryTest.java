package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.UserPreferences;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UserPreferencesRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private UserPreferencesRepository userPreferencesRepository;

    @Autowired
    private EntityManager entityManager;

    private Long preferencesId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                        + "VALUES ('user-prefs-test', 'prefstestuser', 'Prefs', 'User', 'en')")
                .executeUpdate();

        preferencesId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO user_preferences (user_id) VALUES ('user-prefs-test') RETURNING id")
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByPlaygroundUserId {

        @Test
        void withExistingUser_returnsPreferences() {
            Optional<UserPreferences> result = userPreferencesRepository.findByPlaygroundUserId("user-prefs-test");

            assertThat(result).isPresent();
            assertThat(result.get().getId()).isEqualTo(preferencesId);
        }

        @Test
        void withNonExistentUser_returnsEmpty() {
            Optional<UserPreferences> result = userPreferencesRepository.findByPlaygroundUserId("user-does-not-exist");

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class PreferredSports {

        @Test
        void withSavedSports_persistsAndReloadsCorrectly() {
            UserPreferences prefs = userPreferencesRepository
                    .findByPlaygroundUserId("user-prefs-test")
                    .orElseThrow();
            prefs.getPreferredSports().add(SportType.BASKETBALL);
            prefs.getPreferredSports().add(SportType.TENNIS);
            userPreferencesRepository.save(prefs);

            entityManager.flush();
            entityManager.clear();

            UserPreferences reloaded = userPreferencesRepository
                    .findByPlaygroundUserId("user-prefs-test")
                    .orElseThrow();

            assertThat(reloaded.getPreferredSports()).containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS);
        }

        @Test
        void withNoSports_returnsEmptySet() {
            UserPreferences prefs = userPreferencesRepository
                    .findByPlaygroundUserId("user-prefs-test")
                    .orElseThrow();

            assertThat(prefs.getPreferredSports()).isEmpty();
        }
    }
}
