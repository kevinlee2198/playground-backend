package com.wilton.playground.resource.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.resource.domain.ResourceStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ResourceMetadataRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private ResourceMetadataRepository resourceMetadataRepository;

    @Autowired
    private EntityManager entityManager;

    private Long requestedId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name,"
                        + " locale) VALUES (1, 'test-sub-1', 'alice', 'Alice', 'Smith', 'en')")
                .executeUpdate();
        requestedId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO resource_metadata (owner_type, owner_entity_id, user_id,"
                                + " filename, key, size, mime_type, storage_type, resource_status)"
                                + " VALUES ('USER', 1, 1, 'f.bin', 'uploads/f.bin', 1024, 'image/png', 'REMOTE',"
                                + " 'REQUESTED') RETURNING id")
                        .getSingleResult())
                .longValue();
        entityManager.flush();
        entityManager.clear();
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
}
