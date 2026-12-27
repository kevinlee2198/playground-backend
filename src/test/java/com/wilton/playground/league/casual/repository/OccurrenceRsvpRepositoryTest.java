package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.shared.domain.DepartureReason;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class OccurrenceRsvpRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 20L;
    private static final Long USER_A_ID = 21L;
    private static final Long USER_B_ID = 22L;
    private static final Long USER_C_ID = 23L;
    private static final LocalDate OCCURRENCE_DATE = LocalDate.of(2026, 5, 4);
    private static final LocalDate OTHER_DATE = LocalDate.of(2026, 5, 11);
    private static final Instant NOW = Instant.parse("2026-05-01T00:00:00Z");

    @Autowired
    private OccurrenceRsvpRepository occurrenceRsvpRepository;

    @Autowired
    private EntityManager entityManager;

    private Long groupId;
    private Long seriesId;
    private Long otherSeriesId;
    private Long existingGameId;
    private Long otherGameId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID, "creator");
        insertUser(USER_A_ID, "alice");
        insertUser(USER_B_ID, "bob");
        insertUser(USER_C_ID, "carol");
        Long chatRoomId = insertChatRoom("rsvp-test-room");
        groupId = insertCasualGroup(chatRoomId, CREATOR_ID, "rsvp-test-group");
        seriesId = insertGameSeries(groupId);
        otherSeriesId = insertGameSeries(groupId);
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
    class WaitlistedAtInvariant {

        @Test
        void changeStatus_roundTripsWaitlistedAt_setOnEntryClearedOnExit() {
            OccurrenceRsvp rsvp =
                    occurrenceRsvpRepository.save(buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT));
            entityManager.flush();

            rsvp.changeStatus(RsvpStatus.WAITLIST, NOW);
            entityManager.flush();
            entityManager.clear();
            assertThat(occurrenceRsvpRepository
                            .findById(rsvp.getId())
                            .orElseThrow()
                            .getWaitlistedAt())
                    .isEqualTo(NOW);

            OccurrenceRsvp reloaded =
                    occurrenceRsvpRepository.findById(rsvp.getId()).orElseThrow();
            reloaded.changeStatus(RsvpStatus.YES, NOW.plusSeconds(60));
            entityManager.flush();
            entityManager.clear();
            assertThat(occurrenceRsvpRepository
                            .findById(rsvp.getId())
                            .orElseThrow()
                            .getWaitlistedAt())
                    .isNull();
        }

        @Test
        void waitlistWithoutWaitlistedAt_isRejectedByTheCheck() {
            assertThatThrownBy(() -> insertRsvp(USER_A_ID, OCCURRENCE_DATE, "WAITLIST", "EXPLICIT", null, null, null))
                    .isInstanceOf(PersistenceException.class);
        }

        @Test
        void nonWaitlistWithWaitlistedAt_isRejectedByTheCheck() {
            assertThatThrownBy(() -> insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, NOW))
                    .isInstanceOf(PersistenceException.class);
        }
    }

    @Nested
    class FindBySeriesIdAndLocalOccurrenceDateForUpdate {

        @Test
        void excludesTombstonedRows() {
            OccurrenceRsvp live =
                    occurrenceRsvpRepository.save(buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT));
            OccurrenceRsvp tombstoned = buildRsvp(USER_B_ID, RsvpStatus.YES, RsvpSource.EXPLICIT);
            tombstoned.setTombstonedAt(NOW);
            occurrenceRsvpRepository.save(tombstoned);

            entityManager.flush();
            entityManager.clear();

            List<OccurrenceRsvp> locked =
                    occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(seriesId, OCCURRENCE_DATE);

            assertThat(locked).extracting(OccurrenceRsvp::getId).containsExactlyInAnyOrder(live.getId());
        }
    }

    @Nested
    class FindByStatusExcludingTombstoned {

        @Test
        void returnsOnlyNonTombstonedRowsOfMatchingStatus() {
            insertRsvp(USER_A_ID, OCCURRENCE_DATE, "WAITLIST", "EXPLICIT", null, null, NOW);
            insertRsvp(USER_B_ID, OCCURRENCE_DATE, "WAITLIST", "EXPLICIT", null, null, NOW);
            insertRsvp(USER_C_ID, OCCURRENCE_DATE, "WAITLIST", "EXPLICIT", null, NOW, NOW);
            entityManager.clear();

            List<OccurrenceRsvp> waitlist =
                    occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                            seriesId, OCCURRENCE_DATE, RsvpStatus.WAITLIST);

            assertThat(waitlist).extracting(OccurrenceRsvp::getUserId).containsExactlyInAnyOrder(USER_A_ID, USER_B_ID);
        }
    }

    @Nested
    class BatchOccurrenceFinders {

        @Test
        void liveRowsForPairs_excludeTombstoned_andIncludeTheCrossProduct() {
            Long live = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long tombstoned = insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, NOW, null);
            Long otherDate = insertRsvp(USER_A_ID, OTHER_DATE, "NO", "EXPLICIT", null, null, null);
            entityManager.clear();

            List<OccurrenceRsvp> rows =
                    occurrenceRsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
                            List.of(seriesId, otherSeriesId), List.of(OCCURRENCE_DATE, OTHER_DATE));

            assertThat(rows).extracting(OccurrenceRsvp::getId).containsExactlyInAnyOrder(live, otherDate);
            assertThat(rows).extracting(OccurrenceRsvp::getId).doesNotContain(tombstoned);
        }

        @Test
        void oneUsersLiveRowsForPairs() {
            Long mine = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, NOW, null);
            entityManager.clear();

            List<OccurrenceRsvp> rows =
                    occurrenceRsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(
                            List.of(seriesId), List.of(OCCURRENCE_DATE, OTHER_DATE), USER_A_ID);

            assertThat(rows).extracting(OccurrenceRsvp::getId).containsExactly(mine);
        }

        @Test
        void windowPreload_includesTombstonedRows() {
            Long live = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long tombstoned = insertRsvp(USER_B_ID, OTHER_DATE, "YES", "EXPLICIT", null, NOW, null);
            insertRsvp(USER_C_ID, LocalDate.of(2026, 6, 1), "YES", "EXPLICIT", null, null, null);
            entityManager.clear();

            List<OccurrenceRsvp> rows = occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateIn(
                    seriesId, List.of(OCCURRENCE_DATE, OTHER_DATE));

            assertThat(rows).extracting(OccurrenceRsvp::getId).containsExactlyInAnyOrder(live, tombstoned);
        }
    }

    @Nested
    class StandingAndDepartureFinders {

        @Test
        void unresolvedDerivedRows_forOneUser_tombstonedIncluded() {
            Long derived = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "STANDING_DERIVED", null, null, null);
            insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, null, null);
            insertRsvp(USER_A_ID, LocalDate.of(2026, 5, 18), "YES", "STANDING_DERIVED", existingGameId, null, null);
            Long tombstoned =
                    insertRsvp(USER_A_ID, LocalDate.of(2026, 5, 25), "YES", "STANDING_DERIVED", null, NOW, null);
            insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "STANDING_DERIVED", null, null, null);
            entityManager.clear();

            List<OccurrenceRsvp> rows =
                    occurrenceRsvpRepository.findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(
                            seriesId, USER_A_ID, RsvpSource.STANDING_DERIVED);

            assertThat(rows).extracting(OccurrenceRsvp::getId).containsExactlyInAnyOrder(derived, tombstoned);
        }

        @Test
        void departure_unresolvedRowsIncludeTombstoned_resolvedRowsSeparately() {
            Long live = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long tombstoned = insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, NOW, null);
            Long resolved =
                    insertRsvp(USER_A_ID, LocalDate.of(2026, 4, 27), "YES", "EXPLICIT", existingGameId, null, null);
            insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            entityManager.clear();

            assertThat(occurrenceRsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(
                            List.of(seriesId, otherSeriesId), USER_A_ID))
                    .extracting(OccurrenceRsvp::getId)
                    .containsExactlyInAnyOrder(live, tombstoned);
            assertThat(occurrenceRsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(
                            List.of(seriesId, otherSeriesId), USER_A_ID))
                    .extracting(OccurrenceRsvp::getId)
                    .containsExactly(resolved);
        }

        @Test
        void departure_openGameIds_onlyOfYesOrWaitlist() {
            Long openGameId = insertGame("SCHEDULED", NOW.plusSeconds(1));
            insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", openGameId, null, null);
            insertRsvp(USER_B_ID, OTHER_DATE, "WAITLIST", "EXPLICIT", openGameId, null, NOW);
            insertRsvp(USER_C_ID, OTHER_DATE, "NO", "EXPLICIT", openGameId, null, null);
            entityManager.clear();

            assertThat(openGameIdsOf(USER_A_ID)).containsExactly(openGameId);
            assertThat(openGameIdsOf(USER_B_ID)).containsExactly(openGameId);
            assertThat(openGameIdsOf(USER_C_ID)).isEmpty();
        }

        @Test
        void departure_openGameIds_leaveOutStartedAndUnscheduledGames() {
            Long started = insertGame("SCHEDULED", NOW);
            Long cancelled = insertGame("CANCELLED", NOW.plusSeconds(1));
            Long live = insertGame("IN_PROGRESS", NOW.plusSeconds(1));
            insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", started, null, null);
            insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", cancelled, null, null);
            insertRsvp(USER_A_ID, LocalDate.of(2026, 5, 18), "YES", "EXPLICIT", live, null, null);
            entityManager.clear();

            assertThat(openGameIdsOf(USER_A_ID)).isEmpty();
        }

        private Set<Long> openGameIdsOf(Long userId) {
            return occurrenceRsvpRepository.findOpenGameIdsOfYesOrWaitlist(
                    List.of(seriesId, otherSeriesId), userId, NOW);
        }

        @Test
        void futureUnresolvedLiveRowsOfStatus_forCapRaise() {
            Long future = insertRsvp(USER_A_ID, OTHER_DATE, "WAITLIST", "EXPLICIT", null, null, NOW);
            insertRsvp(USER_B_ID, LocalDate.of(2026, 4, 27), "WAITLIST", "EXPLICIT", null, null, NOW);
            insertRsvp(USER_C_ID, OTHER_DATE, "WAITLIST", "EXPLICIT", existingGameId, null, NOW);
            insertRsvp(USER_A_ID, LocalDate.of(2026, 5, 18), "WAITLIST", "EXPLICIT", null, NOW, NOW);
            insertRsvp(USER_B_ID, OTHER_DATE, "YES", "EXPLICIT", null, null, null);
            entityManager.clear();

            List<OccurrenceRsvp> rows = occurrenceRsvpRepository
                    .findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(
                            seriesId, RsvpStatus.WAITLIST, OCCURRENCE_DATE);

            assertThat(rows).extracting(OccurrenceRsvp::getId).containsExactly(future);
        }
    }

    @Nested
    class TombstoneAndUntombstone {

        @Test
        void tombstone_touchesOnlyLiveRowsOfTheOccurrence_leavingUpdatedAtAlone() {
            Long live = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long alreadyTombstoned = insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, NOW, null);
            Long otherDate = insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, null, null);
            entityManager.clear();
            Instant later = NOW.plusSeconds(3600);

            int updated = occurrenceRsvpRepository.tombstone(seriesId, OCCURRENCE_DATE, later);

            assertThat(updated).isEqualTo(1);
            assertThat(tombstonedAtOf(live)).isEqualTo(later);
            assertThat(updatedAtOf(live)).isEqualTo(NOW);
            assertThat(tombstonedAtOf(alreadyTombstoned)).isEqualTo(NOW);
            assertThat(tombstonedAtOf(otherDate)).isNull();
        }

        @Test
        void untombstone_restoresOnlyTombstonedRowsOfTheOccurrence_keepingStatusAndQueuePosition() {
            Long tombstonedYes = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, NOW, null);
            Long tombstonedWaitlist = insertRsvp(USER_B_ID, OCCURRENCE_DATE, "WAITLIST", "EXPLICIT", null, NOW, NOW);
            Long liveOtherDate = insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, NOW, null);
            entityManager.clear();

            int updated = occurrenceRsvpRepository.untombstone(seriesId, OCCURRENCE_DATE);

            assertThat(updated).isEqualTo(2);
            assertThat(tombstonedAtOf(tombstonedYes)).isNull();
            assertThat(tombstonedAtOf(tombstonedWaitlist)).isNull();
            OccurrenceRsvp waitlisted =
                    occurrenceRsvpRepository.findById(tombstonedWaitlist).orElseThrow();
            assertThat(waitlisted.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(waitlisted.getWaitlistedAt()).isEqualTo(NOW);
            assertThat(tombstonedAtOf(liveOtherDate)).isEqualTo(NOW);
        }
    }

    @Nested
    class DeleteAnswersOfDepartedMembers {

        @Test
        void deletesOnlyTheAnswersOfThatDate_ofPeopleWhoAreNoMembersNow() {
            insertGroupMembership(USER_A_ID, NOW);
            insertGroupMembership(USER_B_ID, null);
            insertGroupMembership(USER_C_ID, NOW);
            insertGroupMembership(USER_C_ID, null);
            Long departed = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long departedOtherDate = insertRsvp(USER_A_ID, OTHER_DATE, "YES", "EXPLICIT", null, null, null);
            Long member = insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long cameBack = insertRsvp(USER_C_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            OccurrenceRsvp ofAnotherSeries = buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT);
            ofAnotherSeries.setSeriesId(otherSeriesId);
            occurrenceRsvpRepository.save(ofAnotherSeries);
            entityManager.flush();
            entityManager.clear();

            int deleted = occurrenceRsvpRepository.deleteAnswersOfDepartedMembers(seriesId, OCCURRENCE_DATE, groupId);

            assertThat(deleted).isEqualTo(1);
            assertThat(occurrenceRsvpRepository.findById(departed)).isEmpty();
            assertThat(occurrenceRsvpRepository.findAll())
                    .extracting(OccurrenceRsvp::getId)
                    .containsExactlyInAnyOrder(departedOtherDate, member, cameBack, ofAnotherSeries.getId());
        }

        @Test
        void keepsATombstonedAnswer() {
            insertGroupMembership(USER_A_ID, NOW);
            Long tombstoned = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, NOW, null);

            int deleted = occurrenceRsvpRepository.deleteAnswersOfDepartedMembers(seriesId, OCCURRENCE_DATE, groupId);

            assertThat(deleted).isZero();
            assertThat(occurrenceRsvpRepository.findById(tombstoned)).isPresent();
        }
    }

    @Nested
    class MarkResolvedToGame {

        @Test
        void doesNotOverwriteAlreadyResolvedRows() {
            Long unresolved = insertRsvp(USER_A_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", null, null, null);
            Long alreadyResolved =
                    insertRsvp(USER_B_ID, OCCURRENCE_DATE, "YES", "EXPLICIT", existingGameId, null, null);
            entityManager.flush();
            entityManager.clear();

            int updated = occurrenceRsvpRepository.markResolvedToGame(seriesId, OCCURRENCE_DATE, otherGameId);

            assertThat(updated).isEqualTo(1);
            assertThat(resolvedGameIdOf(unresolved)).isEqualTo(otherGameId);
            assertThat(resolvedGameIdOf(alreadyResolved)).isEqualTo(existingGameId);
        }
    }

    @Nested
    class PromotedGuestParticipant {

        @Test
        void deletingTheParticipant_nullsTheReference() {
            Long participantId = insertIndividualParticipant(existingGameId, USER_B_ID);
            OccurrenceRsvp rsvp = buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT);
            rsvp.setPromotedGuestParticipantId(participantId);
            rsvp = occurrenceRsvpRepository.save(rsvp);
            entityManager.flush();
            entityManager.clear();

            entityManager
                    .createNativeQuery("DELETE FROM individual_participant WHERE id = :id")
                    .setParameter("id", participantId)
                    .executeUpdate();

            assertThat(occurrenceRsvpRepository
                            .findById(rsvp.getId())
                            .orElseThrow()
                            .getPromotedGuestParticipantId())
                    .isNull();
        }
    }

    @Nested
    class GuestName {

        @Test
        void takes50Characters_andNot51() {
            OccurrenceRsvp rsvp = buildRsvp(USER_A_ID, RsvpStatus.YES, RsvpSource.EXPLICIT);
            rsvp.setGuestName("é".repeat(50));
            occurrenceRsvpRepository.saveAndFlush(rsvp);

            rsvp.setGuestName("é".repeat(51));
            assertThatThrownBy(() -> occurrenceRsvpRepository.saveAndFlush(rsvp))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("occurrence_rsvp_guest_name_len");
        }
    }

    @Nested
    class ForeignKeyIndexes {

        @ParameterizedTest(name = "{0}")
        @CsvSource({
            "resolved_to_game_id, occurrence_rsvp_resolved_game_idx",
            "promoted_guest_participant_id, occurrence_rsvp_promoted_guest_idx"
        })
        void deletingTheReferencedRow_findsTheRsvpsThroughTheIndex(String column, String index) {
            entityManager.createNativeQuery("SET LOCAL enable_seqscan = off").executeUpdate();

            List<?> plan = entityManager
                    .createNativeQuery(
                            "EXPLAIN (COSTS OFF) SELECT 1 FROM occurrence_rsvp WHERE " + column + " = 1", String.class)
                    .getResultList();

            assertThat(plan).anyMatch(line -> line.toString().contains(index));
        }
    }

    private OccurrenceRsvp buildRsvp(Long userId, RsvpStatus status, RsvpSource source) {
        OccurrenceRsvp rsvp = new OccurrenceRsvp();
        rsvp.setSeriesId(seriesId);
        rsvp.setLocalOccurrenceDate(OCCURRENCE_DATE);
        rsvp.setUserId(userId);
        rsvp.changeStatus(status, NOW);
        rsvp.setSource(source);
        return rsvp;
    }

    private Long insertRsvp(
            Long userId,
            LocalDate date,
            String status,
            String source,
            Long resolvedGameId,
            Instant tombstonedAt,
            Instant waitlistedAt) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO occurrence_rsvp (series_id, local_occurrence_date, user_id, status, source, resolved_to_game_id, tombstoned_at, waitlisted_at, created_at, updated_at) "
                                        + "VALUES (:seriesId, :date, :userId, :status, :source, :resolvedGameId, :tombstonedAt, :waitlistedAt, :now, :now) RETURNING id")
                        .setParameter("seriesId", seriesId)
                        .setParameter("date", date)
                        .setParameter("userId", userId)
                        .setParameter("status", status)
                        .setParameter("source", source)
                        .setParameter("resolvedGameId", resolvedGameId)
                        .setParameter("tombstonedAt", tombstonedAt)
                        .setParameter("waitlistedAt", waitlistedAt)
                        .setParameter("now", NOW)
                        .getSingleResult())
                .longValue();
    }

    private Instant tombstonedAtOf(Long rsvpId) {
        return occurrenceRsvpRepository.findById(rsvpId).orElseThrow().getTombstonedAt();
    }

    private Instant updatedAtOf(Long rsvpId) {
        return occurrenceRsvpRepository.findById(rsvpId).orElseThrow().getUpdatedAt();
    }

    private Long resolvedGameIdOf(Long rsvpId) {
        return occurrenceRsvpRepository.findById(rsvpId).orElseThrow().getResolvedToGameId();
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
                                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES (:name, 'GROUP', now()) RETURNING id")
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

    private void insertGroupMembership(Long userId, Instant departedAt) {
        GroupMembership membership = new GroupMembership();
        membership.setGroupId(groupId);
        membership.setUserId(userId);
        membership.setRole(GroupRole.MEMBER);
        membership.setDepartedAt(departedAt);
        membership.setDepartureReason(departedAt == null ? null : DepartureReason.LEFT);
        entityManager.persist(membership);
        entityManager.flush();
    }

    private Long insertGameSeries(Long groupId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type, game_defaults) "
                                        + "VALUES (:groupId, 'FREQ=WEEKLY', '2026-04-20T18:00', 90, 'BASKETBALL', "
                                        + "'{\"sport\":\"BASKETBALL\",\"format\":\"FIVE_ON_FIVE\",\"periods\":4}'::jsonb) RETURNING id")
                        .setParameter("groupId", groupId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private Long insertGame(String status, Instant startDate) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', :status, :startDate, 'UTC') RETURNING id")
                        .setParameter("status", status)
                        .setParameter("startDate", startDate)
                        .getSingleResult())
                .longValue();
    }

    private Long insertIndividualParticipant(Long gameId, Long userId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO individual_participant (game_id, side_number, user_id) "
                                + "VALUES (:gameId, 1 + (SELECT count(*) FROM individual_participant "
                                + "WHERE game_id = :gameId), :userId) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }
}
