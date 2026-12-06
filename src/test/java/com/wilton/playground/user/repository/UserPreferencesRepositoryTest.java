package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.UserPreferences;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UserPreferencesRepositoryTest extends AbstractDataJpaTest {

    private static final Long TEST_USER_ID = 1L;

    @Autowired
    private UserPreferencesRepository userPreferencesRepository;

    @Autowired
    private EntityManager entityManager;

    private Long preferencesId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'prefs-test-sub', 'prefstestuser', 'Prefs', 'User', 'en')")
                .setParameter("id", TEST_USER_ID)
                .executeUpdate();

        preferencesId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO user_preferences (user_id) VALUES (:userId) RETURNING id")
                        .setParameter("userId", TEST_USER_ID)
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByPlaygroundUser_Id {

        @Test
        void withExistingUser_returnsPreferences() {
            Optional<UserPreferences> result = userPreferencesRepository.findByPlaygroundUser_Id(TEST_USER_ID);

            assertThat(result).isPresent();
            assertThat(result.get().getId()).isEqualTo(preferencesId);
        }

        @Test
        void withNonExistentUser_returnsEmpty() {
            Optional<UserPreferences> result = userPreferencesRepository.findByPlaygroundUser_Id(999L);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByPlaygroundUser_IdIn {

        @Test
        void withSeveralSports_returnsOneRowWithAllSports() {
            entityManager
                    .createNativeQuery("INSERT INTO user_preferred_sport (user_preferences_id, sport_type) "
                            + "VALUES (:id, 'BASKETBALL'), (:id, 'TENNIS'), (:id, 'PICKLEBALL')")
                    .setParameter("id", preferencesId)
                    .executeUpdate();
            entityManager.flush();
            entityManager.clear();

            List<UserPreferences> result = userPreferencesRepository.findByPlaygroundUser_IdIn(List.of(TEST_USER_ID));

            assertThat(result).singleElement().satisfies(prefs -> {
                assertThat(prefs.getPlaygroundUser().getId()).isEqualTo(TEST_USER_ID);
                assertThat(prefs.getPreferredSports())
                        .containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS, SportType.PICKLEBALL);
            });
        }
    }

    @Nested
    class PreferredSports {

        @Test
        void withSavedSports_persistsAndReloadsCorrectly() {
            UserPreferences prefs = userPreferencesRepository
                    .findByPlaygroundUser_Id(TEST_USER_ID)
                    .orElseThrow();
            prefs.getPreferredSports().add(SportType.BASKETBALL);
            prefs.getPreferredSports().add(SportType.TENNIS);
            userPreferencesRepository.save(prefs);

            entityManager.flush();
            entityManager.clear();

            UserPreferences reloaded = userPreferencesRepository
                    .findByPlaygroundUser_Id(TEST_USER_ID)
                    .orElseThrow();

            assertThat(reloaded.getPreferredSports()).containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS);
        }

        @Test
        void withNoSports_returnsEmptySet() {
            UserPreferences prefs = userPreferencesRepository
                    .findByPlaygroundUser_Id(TEST_USER_ID)
                    .orElseThrow();

            assertThat(prefs.getPreferredSports()).isEmpty();
        }
    }
}
