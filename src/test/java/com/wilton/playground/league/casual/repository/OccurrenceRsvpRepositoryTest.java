package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OccurrenceRsvpRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 20L;
    private static final Long USER_A_ID = 21L;
    private static final Long USER_B_ID = 22L;
    private static final Long USER_C_ID = 23L;
    private static final LocalDate OCCURRENCE_DATE = LocalDate.of(2026, 5, 4);

    @Autowired
    private OccurrenceRsvpRepository occurrenceRsvpRepository;

    @Autowired
    private EntityManager entityManager;

    private Long seriesId;
    private Long existingGameId;
    private Long otherGameId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID, "creator");
        insertUser(USER_A_ID, "alice");
        insertUser(USER_B_ID, "bob");
        insertUser(USER_C_ID, "carol");
        Long chatRoomId = insertChatRoom("rsvp-test-room");
        Long groupId = insertCasualGroup(chatRoomId, CREATOR_ID, "rsvp-test-group");
        seriesId = insertGameSeries(groupId);
        existingGameId = insertGame();
        otherGameId = insertGame();
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class UniqueIdentityIndex {

        @Test
        void duplicateSeriesDateUser_throwsDataIntegrityViolation() {
            occurrenceRsvpRepository.save(buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT));
            entityManager.flush();

            OccurrenceRsvp duplicate = buildRsvp(USER_A_ID, RsvpStatus.NO, RsvpSource.EXPLICIT);
            occurrenceRsvpRepository.save(duplicate);

            assertThatThrownBy(entityManager::flush).isInstanceOf(PersistenceException.class);
        }
    }

    @Nested
    class FindBySeriesIdAndLocalOccurrenceDateForUpdate {

        @Test
        void excludesTombstonedRows() {
            OccurrenceRsvp live =
                    occurrenceRsvpRepository.save(buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT));
            OccurrenceRsvp tombstoned = buildRsvp(USER_B_ID, RsvpStatus.YES, RsvpSource.EXPLICIT);
            tombstoned.setTombstonedAt(Instant.parse("2026-05-01T00:00:00Z"));
            occurrenceRsvpRepository.save(tombstoned);

            entityManager.flush();
            entityManager.clear();

            List<OccurrenceRsvp> locked =
                    occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(seriesId, OCCURRENCE_DATE);

            assertThat(locked).extracting(OccurrenceRsvp::getId).containsExactly(live.getId());
        }
    }

    @Nested
    class WaitlistOrdering {

        @Test
        void findByStatusAndTombstonedIsNull_returnsFifoByCreatedAt() {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO occurrence_rsvp (series_id, local_occurrence_date, user_id, status, source, created_at, updated_at) "
                                    + "VALUES (:seriesId, :date, :userA, 'WAITLIST', 'EXPLICIT', '2026-05-01T10:00:00Z', '2026-05-01T10:00:00Z'),"
                                    + "       (:seriesId, :date, :userB, 'WAITLIST', 'EXPLICIT', '2026-05-01T10:00:05Z', '2026-05-01T10:00:05Z'),"
                                    + "       (:seriesId, :date, :userC, 'WAITLIST', 'EXPLICIT', '2026-05-01T10:00:10Z', '2026-05-01T10:00:10Z')")
                    .setParameter("seriesId", seriesId)
                    .setParameter("date", OCCURRENCE_DATE)
                    .setParameter("userA", USER_A_ID)
                    .setParameter("userB", USER_B_ID)
                    .setParameter("userC", USER_C_ID)
                    .executeUpdate();

            List<OccurrenceRsvp> ordered = (List<OccurrenceRsvp>) entityManager
                    .createNativeQuery(
                            "SELECT * FROM occurrence_rsvp WHERE series_id = :seriesId AND local_occurrence_date = :date "
                                    + "AND status = 'WAITLIST' AND tombstoned_at IS NULL ORDER BY created_at ASC",
                            OccurrenceRsvp.class)
                    .setParameter("seriesId", seriesId)
                    .setParameter("date", OCCURRENCE_DATE)
                    .getResultList();

            assertThat(ordered).extracting(OccurrenceRsvp::getUserId).containsExactly(USER_A_ID, USER_B_ID, USER_C_ID);
        }
    }

    @Nested
    class UpdateStandingDerivedFuture {

        @Test
        void updatesOnlyFutureUnresolvedStandingDerivedRows() {
            Long past = insertRsvp(USER_A_ID, LocalDate.of(2026, 4, 1), "YES", "STANDING_DERIVED", null, null);
            Long futureStanding =
                    insertRsvp(USER_A_ID, LocalDate.of(2026, 6, 1), "YES", "STANDING_DERIVED", null, null);
            Long futureResolved =
                    insertRsvp(USER_A_ID, LocalDate.of(2026, 6, 15), "YES", "STANDING_DERIVED", existingGameId, null);
            Long futureExplicit = insertRsvp(USER_B_ID, LocalDate.of(2026, 6, 1), "YES", "EXPLICIT", null, null);
            entityManager.flush();
            entityManager.clear();

            int updated = occurrenceRsvpRepository.updateStandingDerivedFuture(
                    seriesId, USER_A_ID, RsvpStatus.NO, LocalDate.of(2026, 5, 1));

            assertThat(updated).isEqualTo(1);
            assertThat(statusOf(futureStanding)).isEqualTo("NO");
            assertThat(statusOf(past)).isEqualTo("YES");
            assertThat(statusOf(futureResolved)).isEqualTo("YES");
            assertThat(statusOf(futureExplicit)).isEqualTo("YES");
        }
    }

    @Nested
    class MarkResolvedToGame {

        @Test
        void doesNotOverwriteAlreadyResolvedRows() {
            Long unresolved = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null);
            Long alreadyResolved = insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", existingGameId, null);
            entityManager.flush();
            entityManager.clear();

            int updated = occurrenceRsvpRepository.markResolvedToGame(seriesId, OCCURRENCE_DATE, otherGameId);

            assertThat(updated).isEqualTo(1);
            assertThat(resolvedGameIdOf(unresolved)).isEqualTo(otherGameId);
            assertThat(resolvedGameIdOf(alreadyResolved)).isEqualTo(existingGameId);
        }
    }

    private OccurrenceRsvp buildRsvp(Long userId, RsvpStatus status, RsvpSource source) {
        OccurrenceRsvp rsvp = new OccurrenceRsvp();
        rsvp.setSeriesId(seriesId);
        rsvp.setLocalOccurrenceDate(OCCURRENCE_DATE);
        rsvp.setUserId(userId);
        rsvp.setStatus(status);
        rsvp.setSource(source);
        return rsvp;
    }

    private Long insertRsvp(
            Long userId, LocalDate date, String status, String source, Long resolvedGameId, Instant tombstonedAt) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO occurrence_rsvp (series_id, local_occurrence_date, user_id, status, source, resolved_to_game_id, tombstoned_at) "
                                        + "VALUES (:seriesId, :date, :userId, :status, :source, :resolvedGameId, :tombstonedAt) RETURNING id")
                        .setParameter("seriesId", seriesId)
                        .setParameter("date", date)
                        .setParameter("userId", userId)
                        .setParameter("status", status)
                        .setParameter("source", source)
                        .setParameter("resolvedGameId", resolvedGameId)
                        .setParameter("tombstonedAt", tombstonedAt)
                        .getSingleResult())
                .longValue();
    }

    private String statusOf(Long rsvpId) {
        return (String) entityManager
                .createNativeQuery("SELECT status FROM occurrence_rsvp WHERE id = :id")
                .setParameter("id", rsvpId)
                .getSingleResult();
    }

    private Long resolvedGameIdOf(Long rsvpId) {
        Number result = (Number) entityManager
                .createNativeQuery("SELECT resolved_to_game_id FROM occurrence_rsvp WHERE id = :id")
                .setParameter("id", rsvpId)
                .getSingleResult();
        return result == null ? null : result.longValue();
    }

    private void insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "rsvp-sub-" + id)
                .setParameter("username", "rsvp-" + username)
                .executeUpdate();
    }

    private Long insertChatRoom(String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type) VALUES (:name, 'GROUP') RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private Long insertCasualGroup(Long chatRoomId, Long createdById, String slug) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES (:slug, 'Test Group', 'America/Los_Angeles', :chatRoomId, :createdById) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("createdById", createdById)
                        .getSingleResult())
                .longValue();
    }

    private Long insertGameSeries(Long groupId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type) "
                                        + "VALUES (:groupId, 'FREQ=WEEKLY', '2026-04-20T18:00:00Z', 90, 'BASKETBALL') RETURNING id")
                        .setParameter("groupId", groupId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
