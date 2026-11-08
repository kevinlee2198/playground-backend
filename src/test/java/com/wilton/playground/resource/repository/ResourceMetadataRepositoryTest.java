package com.wilton.playground.resource.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class ResourceMetadataRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private ResourceMetadataRepository resourceMetadataRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long requestedId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name,"
                        + " locale) VALUES (1, 'test-sub-1', 'alice', 'Alice', 'Smith', 'en')")
                .executeUpdate();
        requestedId = insertResource("USER_PROFILE_PICTURE", 1L, "REQUESTED", "uploads/f.bin");
        entityManager.flush();
        entityManager.clear();
    }

    private Long insertResource(String purpose, Long ownerEntityId, String status, String key) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO resource_metadata (purpose, owner_entity_id, user_id,"
                                + " filename, key, size, mime_type, resource_status)"
                                + " VALUES (:purpose, :ownerEntityId, 1, 'f.bin', :key, 1024, 'image/png', :status)"
                                + " RETURNING id")
                        .setParameter("purpose", purpose)
                        .setParameter("ownerEntityId", ownerEntityId)
                        .setParameter("status", status)
                        .setParameter("key", key)
                        .getSingleResult())
                .longValue();
    }

    private void setCreatedDate(Long id, Instant createdDate) {
        entityManager
                .createNativeQuery("UPDATE resource_metadata SET created_date = :createdDate WHERE id = :id")
                .setParameter("createdDate", createdDate)
                .setParameter("id", id)
                .executeUpdate();
    }

    private List<ResourceMetadata> findByPurposeAndOwners(UploadPurpose purpose, Long ownerId, ResourceStatus status) {
        return resourceMetadataRepository
                .findByPurposeAndOwnerEntityIdInAndResourceStatus(
                        purpose, List.of(ownerId), status, ScrollPosition.keyset(), Limit.of(10), Sort.by("id"))
                .getContent();
    }

    @Nested
    class FindWithLockByIdAndResourceStatus {

        @Test
        void findWithLockByIdAndResourceStatus_returnsOnlyMatchingStatus() {
            assertThat(resourceMetadataRepository.findWithLockByIdAndResourceStatus(
                            requestedId, ResourceStatus.REQUESTED))
                    .hasValueSatisfying(row -> assertThat(row.getId()).isEqualTo(requestedId));
            assertThat(resourceMetadataRepository.findWithLockByIdAndResourceStatus(
                            requestedId, ResourceStatus.PERMANENT))
                    .isEmpty();
        }
    }

    @Nested
    class Constraints {

        @Test
        void purposeCheck_rejectsUnknownValue() {
            assertThatThrownBy(() -> insertResource("NOPE", 1L, "REQUESTED", "uploads/nope.bin"))
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("resource_metadata_purpose_chk");
        }

        @ParameterizedTest
        @EnumSource(UploadPurpose.class)
        void purposeCheck_acceptsEveryEnumValue(UploadPurpose purpose) {
            assertThatCode(() -> {
                        insertResource(purpose.name(), 1L, "REQUESTED", "uploads/" + purpose.name());
                        entityManager.flush();
                    })
                    .doesNotThrowAnyException();
        }

        @Test
        void statusCheck_rejectsUnknownValue() {
            assertThatThrownBy(() -> insertResource("GAME_MEDIA", 1L, "ACTIVE", "uploads/active.bin"))
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("resource_metadata_status_chk");
        }

        @ParameterizedTest
        @EnumSource(ResourceStatus.class)
        void statusCheck_acceptsEveryEnumValue(ResourceStatus status) {
            assertThatCode(() -> {
                        insertResource("GAME_MEDIA", 1L, status.name(), "uploads/" + status.name());
                        entityManager.flush();
                    })
                    .doesNotThrowAnyException();
        }

        @Test
        void duplicateKey_isRejected() {
            assertThatThrownBy(() -> {
                        insertResource("GAME_MEDIA", 1L, "REQUESTED", "uploads/f.bin");
                        entityManager.flush();
                    })
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("resource_metadata_key_uq");
        }

        /** D8: the partial index's purpose list is pinned to {@link UploadPurpose#single()}. */
        @ParameterizedTest
        @EnumSource(UploadPurpose.class)
        void secondPermanentRow_sameOwner_isRejectedExactlyForSinglePurposes(UploadPurpose purpose) {
            insertResource(purpose.name(), 1L, "PERMANENT", "uploads/" + purpose.name() + "/first");
            ThrowingCallable second = () -> {
                insertResource(purpose.name(), 1L, "PERMANENT", "uploads/" + purpose.name() + "/second");
                entityManager.flush();
            };

            if (purpose.single()) {
                assertThatThrownBy(second)
                        .isInstanceOf(PersistenceException.class)
                        .hasMessageContaining("resource_metadata_single_current_uidx");
            } else {
                assertThatCode(second).doesNotThrowAnyException();
            }
        }

        @Test
        void requestedRowBesideTheCurrentOne_isAllowed() {
            insertResource("USER_PROFILE_PICTURE", 1L, "PERMANENT", "user/1/current.png");

            assertThatCode(() -> {
                        insertResource("USER_PROFILE_PICTURE", 1L, "REQUESTED", "user/1/replacement.png");
                        entityManager.flush();
                    })
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    class LockOwnerSlot {

        @Test
        void lockOwnerSlot_takesExactlyOneAdvisoryLock() {
            Integer result = resourceMetadataRepository.lockOwnerSlot(UploadPurpose.USER_PROFILE_PICTURE.slotKey(1L));

            assertThat(result).isEqualTo(1);
            Number advisoryLocks = (Number) entityManager
                    .createNativeQuery(
                            "select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid()")
                    .getSingleResult();
            assertThat(advisoryLocks.longValue()).isEqualTo(1);
        }

        /** Outside a transaction the lock would be released at once, so the call must fail instead (D7). */
        @Test
        void lockOwnerSlot_outsideATransaction_throws() {
            TransactionTemplate noTransaction = new TransactionTemplate(transactionManager);
            noTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);

            assertThatThrownBy(() -> noTransaction.executeWithoutResult(_ ->
                            resourceMetadataRepository.lockOwnerSlot(UploadPurpose.USER_PROFILE_PICTURE.slotKey(1L))))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }
    }

    @Nested
    class FindByPurpose {

        @Test
        void findByPurposeAndOwnerEntityIdIn_matchesPurposeOnly() {
            Long profilePicture = insertResource("USER_PROFILE_PICTURE", 5L, "PERMANENT", "user/5/a.png");
            insertResource("GAME_MEDIA", 5L, "PERMANENT", "game/5/a.png");

            assertThat(findByPurposeAndOwners(UploadPurpose.USER_PROFILE_PICTURE, 5L, ResourceStatus.PERMANENT))
                    .extracting(ResourceMetadata::getId)
                    .containsExactly(profilePicture);
        }

        @Test
        void findByPurposeAndOwnerEntityId_matchesPurposeOnly() {
            Long gameMedia = insertResource("GAME_MEDIA", 5L, "PERMANENT", "game/5/a.png");
            insertResource("USER_PROFILE_PICTURE", 5L, "PERMANENT", "user/5/a.png");

            Window<ResourceMetadata> window = resourceMetadataRepository.findByPurposeAndOwnerEntityIdAndResourceStatus(
                    UploadPurpose.GAME_MEDIA,
                    5L,
                    ResourceStatus.PERMANENT,
                    ScrollPosition.keyset(),
                    Limit.of(10),
                    Sort.by("id"));

            assertThat(window.getContent()).extracting(ResourceMetadata::getId).containsExactly(gameMedia);
        }

        @Test
        void chatMediaRequestedRow_withRoomIdEqualToMessageId_isNotReturnedAsPermanent() {
            Long sharedId = 77L;
            insertResource("CHAT_MEDIA", sharedId, "REQUESTED", "chat/77/a.png");

            assertThat(findByPurposeAndOwners(UploadPurpose.CHAT_MEDIA, sharedId, ResourceStatus.PERMANENT))
                    .isEmpty();
            assertThat(findByPurposeAndOwners(UploadPurpose.CHAT_MEDIA, sharedId, ResourceStatus.REQUESTED))
                    .hasSize(1);
        }
    }

    @Nested
    class StaleCleanupFinder {

        @Test
        void staleCleanupFinder_takesPessimisticWriteLock() throws NoSuchMethodException {
            Instant threshold = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Long stale = insertResource("GAME_MEDIA", 5L, "REQUESTED", "game/5/stale.png");
            setCreatedDate(stale, threshold.minus(1, ChronoUnit.DAYS));
            Long fresh = insertResource("GAME_MEDIA", 5L, "REQUESTED", "game/5/fresh.png");
            setCreatedDate(fresh, threshold.plus(1, ChronoUnit.DAYS));
            Long promoted = insertResource("GAME_MEDIA", 5L, "PERMANENT", "game/5/promoted.png");
            setCreatedDate(promoted, threshold.minus(1, ChronoUnit.DAYS));

            Window<ResourceMetadata> window =
                    resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                            ResourceStatus.REQUESTED, threshold, ScrollPosition.keyset(), Limit.of(10), Sort.by("id"));

            assertThat(window.getContent()).extracting(ResourceMetadata::getId).containsExactly(stale);
            assertThat(entityManager.getLockMode(window.getContent().getFirst()))
                    .isEqualTo(LockModeType.PESSIMISTIC_WRITE);
            Method finder = ResourceMetadataRepository.class.getMethod(
                    "findWithLockByResourceStatusAndCreatedDateBefore",
                    ResourceStatus.class,
                    Instant.class,
                    ScrollPosition.class,
                    Limit.class,
                    Sort.class);
            assertThat(finder.getAnnotation(Lock.class).value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
        }
    }
}
