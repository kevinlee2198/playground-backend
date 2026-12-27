package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.GameTag;
import com.wilton.playground.core.domain.GameUserId;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class GameTagRepositoryTest extends AbstractDataJpaTest {

    private static final long TAGGER_ID = 81L;
    private static final long TAGGED_ID = 82L;
    private static final long SECOND_TAGGED_ID = 83L;
    private static final long THIRD_TAGGED_ID = 84L;

    @Autowired
    private GameTagRepository gameTagRepository;

    @Autowired
    private EntityManager entityManager;

    private long gameId;

    @BeforeEach
    void setUp() {
        insertUser(TAGGER_ID);
        insertUser(TAGGED_ID);
        insertUser(SECOND_TAGGED_ID);
        insertUser(THIRD_TAGGED_ID);
        gameId = insertGame();
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void save_newTag_insertsWithAuditColumns() {
        gameTagRepository.saveAndFlush(new GameTag(gameId, TAGGED_ID, TAGGER_ID));
        entityManager.clear();

        GameTag stored =
                gameTagRepository.findById(new GameUserId(gameId, TAGGED_ID)).orElseThrow();

        assertThat(stored.getTaggedById()).isEqualTo(TAGGER_ID);
        assertThat(stored.getDismissedAt()).isNull();
        assertThat(stored.getCreatedBy()).isEqualTo(TestConstants.TEST_AUDITOR_ID);
        assertThat(stored.getLastModifiedBy()).isEqualTo(TestConstants.TEST_AUDITOR_ID);
        assertThat(stored.getCreatedDate()).isNotNull();
        assertThat(stored.getLastModifiedDate()).isNotNull();
    }

    @Test
    void save_newTag_issuesOneInsertAndNoSelect() {
        Statistics stats = entityManager
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        boolean statsWereEnabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            gameTagRepository.save(new GameTag(gameId, TAGGED_ID, TAGGER_ID));
            entityManager.flush();

            assertThat(stats.getEntityInsertCount()).isEqualTo(1);
            assertThat(stats.getEntityLoadCount()).isZero();
            assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        } finally {
            stats.setStatisticsEnabled(statsWereEnabled);
        }
    }

    @Test
    void save_sameKeyTwice_failsOnThePrimaryKey() {
        gameTagRepository.saveAndFlush(new GameTag(gameId, TAGGED_ID, TAGGER_ID));
        entityManager.clear();

        assertThatThrownBy(() -> gameTagRepository.saveAndFlush(new GameTag(gameId, TAGGED_ID, SECOND_TAGGED_ID)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("game_tag_pkey");
    }

    @Test
    void deleteForGameAndUsers_deletesOnlyThoseUsersOnThatGame() {
        long otherGameId = insertGame();
        gameTagRepository.saveAll(List.of(
                new GameTag(gameId, TAGGED_ID, TAGGER_ID),
                new GameTag(gameId, SECOND_TAGGED_ID, TAGGER_ID),
                new GameTag(gameId, THIRD_TAGGED_ID, TAGGER_ID),
                new GameTag(otherGameId, TAGGED_ID, TAGGER_ID)));
        entityManager.flush();
        entityManager.clear();

        int deleted = gameTagRepository.deleteForGameAndUsers(gameId, List.of(TAGGED_ID, SECOND_TAGGED_ID));

        assertThat(deleted).isEqualTo(2);
        assertThat(gameTagRepository.findAll())
                .extracting(GameTag::getId)
                .containsExactlyInAnyOrder(
                        new GameUserId(gameId, THIRD_TAGGED_ID), new GameUserId(otherGameId, TAGGED_ID));
    }

    @Test
    void loadedTag_isNotNew() {
        gameTagRepository.saveAndFlush(new GameTag(gameId, TAGGED_ID, TAGGER_ID));
        entityManager.clear();

        GameTag loaded =
                gameTagRepository.findById(new GameUserId(gameId, TAGGED_ID)).orElseThrow();

        assertThat(loaded.isNew()).isFalse();
    }

    private void insertUser(long id) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, locale) "
                        + "VALUES (:id, :sub, :username, 'en')")
                .setParameter("id", id)
                .setParameter("sub", "game-tag-sub-" + id)
                .setParameter("username", "gametag" + id)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('TENNIS', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
