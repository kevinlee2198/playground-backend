package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class InviteLinkRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 10L;
    private static final Long OWNER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Sort NEWEST_FIRST = Sort.by("id").descending();

    @Autowired
    private InviteLinkRepository inviteLinkRepository;

    @Autowired
    private EntityManager entityManager;

    private int tokenSeq;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'creator-sub', 'creator', 'Test', 'User', 'en')")
                .setParameter("id", CREATOR_ID)
                .executeUpdate();
    }

    @Nested
    class ActiveSpec {

        @Test
        void excludesRevokedExpiredAndExhausted() {
            Long capped = save(OwnerType.LEAGUE, OWNER_ID, 3, null, null);
            Long notYetExpired = save(OwnerType.LEAGUE, OWNER_ID, null, NOW.plus(Duration.ofDays(1)), null);
            save(OwnerType.LEAGUE, OWNER_ID, null, null, NOW.minus(Duration.ofHours(1)));
            save(OwnerType.LEAGUE, OWNER_ID, null, NOW.minus(Duration.ofHours(1)), null);
            save(OwnerType.LEAGUE, OWNER_ID, 0, null, null);
            save(OwnerType.LEAGUE, 2L, null, null, null);
            save(OwnerType.GROUP, OWNER_ID, null, null, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(scroll(false)).containsExactly(notYetExpired, capped);
        }

        @Test
        void includeInactive_returnsAll() {
            Long active = save(OwnerType.LEAGUE, OWNER_ID, null, null, null);
            Long revoked = save(OwnerType.LEAGUE, OWNER_ID, null, null, NOW.minus(Duration.ofHours(1)));
            Long expired = save(OwnerType.LEAGUE, OWNER_ID, null, NOW.minus(Duration.ofHours(1)), null);
            Long exhausted = save(OwnerType.LEAGUE, OWNER_ID, 0, null, null);
            save(OwnerType.GROUP, OWNER_ID, null, null, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(scroll(true)).containsExactly(exhausted, expired, revoked, active);
        }

        @Test
        void unlimitedLinks_areActive() {
            Long unlimited = save(OwnerType.LEAGUE, OWNER_ID, null, null, null);
            entityManager.flush();
            entityManager.clear();

            assertThat(scroll(false)).containsExactly(unlimited);
        }
    }

    @Nested
    class KeysetPaging {

        @Test
        void scrollsWindowsWithoutOverlap() {
            Long first = save(OwnerType.LEAGUE, OWNER_ID, null, null, null);
            Long second = save(OwnerType.LEAGUE, OWNER_ID, null, null, null);
            Long third = save(OwnerType.LEAGUE, OWNER_ID, null, null, null);
            entityManager.flush();
            entityManager.clear();

            Window<InviteLink> firstWindow = inviteLinkRepository.scrollForOwner(
                    OwnerType.LEAGUE, OWNER_ID, false, NOW, ScrollPosition.keyset(), Limit.of(2), NEWEST_FIRST);

            assertThat(firstWindow.getContent()).extracting(InviteLink::getId).containsExactly(third, second);
            assertThat(firstWindow.hasNext()).isTrue();

            Window<InviteLink> secondWindow = inviteLinkRepository.scrollForOwner(
                    OwnerType.LEAGUE, OWNER_ID, false, NOW, firstWindow.positionAt(1), Limit.of(2), NEWEST_FIRST);

            assertThat(secondWindow.getContent()).extracting(InviteLink::getId).containsExactly(first);
            assertThat(secondWindow.hasNext()).isFalse();
        }
    }

    private List<Long> scroll(boolean includeInactive) {
        Window<InviteLink> window = inviteLinkRepository.scrollForOwner(
                OwnerType.LEAGUE, OWNER_ID, includeInactive, NOW, ScrollPosition.keyset(), Limit.of(10), NEWEST_FIRST);
        return window.getContent().stream().map(InviteLink::getId).toList();
    }

    /** {@code usesRemaining} null means unlimited ({@code maxUses} is then null too, per the table CHECK). */
    private Long save(OwnerType ownerType, Long ownerId, Integer usesRemaining, Instant expiresAt, Instant revokedAt) {
        InviteLink link = new InviteLink();
        link.setOwnerType(ownerType);
        link.setOwnerId(ownerId);
        link.setCreatedById(CREATOR_ID);
        link.setToken("token-" + tokenSeq++);
        if (usesRemaining != null) {
            link.setMaxUses(5);
            link.setUsesRemaining(usesRemaining);
        }
        link.setExpiresAt(expiresAt != null ? expiresAt.truncatedTo(ChronoUnit.MICROS) : null);
        if (revokedAt != null) {
            link.setRevokedAt(revokedAt.truncatedTo(ChronoUnit.MICROS));
            link.setRevokedById(CREATOR_ID);
        }
        return inviteLinkRepository.save(link).getId();
    }
}
