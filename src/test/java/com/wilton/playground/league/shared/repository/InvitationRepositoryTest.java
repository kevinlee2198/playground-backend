package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class InvitationRepositoryTest extends AbstractDataJpaTest {

    private static final Long INVITER_ID = 10L;
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Autowired
    private InvitationRepository invitationRepository;

    @Autowired
    private EntityManager entityManager;

    private int tokenSeq;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'inviter-sub', 'inviter', 'Test', 'User', 'en')")
                .setParameter("id", INVITER_ID)
                .executeUpdate();
    }

    @Nested
    class ExpireOverdue {

        @Test
        void expiresOnlyOverdueSentRows_andStampsLastEventAtWithTheExpiry() {
            Instant expiredAt = NOW.minus(Duration.ofHours(1));
            Long overdue = save("a@example.com", InvitationStatus.SENT, expiredAt);
            Long pending = save("b@example.com", InvitationStatus.SENT, NOW.plus(Duration.ofHours(1)));
            Long accepted = save("c@example.com", InvitationStatus.ACCEPTED, expiredAt);
            entityManager.flush();
            entityManager.clear();

            int updated = invitationRepository.expireOverdue(InvitationStatus.SENT, InvitationStatus.EXPIRED, NOW);

            assertThat(updated).isEqualTo(1);
            entityManager.clear();
            Invitation expired = invitationRepository.findById(overdue).orElseThrow();
            assertThat(expired.getStatus()).isEqualTo(InvitationStatus.EXPIRED);
            assertThat(expired.getLastEventAt()).isEqualTo(expiredAt);
            assertThat(expired.getLastModifiedDate()).isEqualTo(NOW);
            assertThat(invitationRepository.findById(pending).orElseThrow().getStatus())
                    .isEqualTo(InvitationStatus.SENT);
            assertThat(invitationRepository.findById(accepted).orElseThrow().getStatus())
                    .isEqualTo(InvitationStatus.ACCEPTED);
        }

        @Test
        void rerun_isANoOp() {
            save("a@example.com", InvitationStatus.SENT, NOW.minus(Duration.ofHours(1)));
            entityManager.flush();

            assertThat(invitationRepository.expireOverdue(InvitationStatus.SENT, InvitationStatus.EXPIRED, NOW))
                    .isEqualTo(1);
            assertThat(invitationRepository.expireOverdue(InvitationStatus.SENT, InvitationStatus.EXPIRED, NOW))
                    .isZero();
        }
    }

    @Nested
    class ListForOwner {

        private static final Sort NEWEST_FIRST = Sort.by("id").descending();
        private static final Instant LATER = NOW.plus(Duration.ofDays(7));

        @Test
        void sentListing_newestFirst_keysetPages() {
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                ids.add(save(OwnerType.LEAGUE, 1L, "p" + i + "@example.com", InvitationStatus.SENT, LATER));
            }
            entityManager.flush();
            entityManager.clear();

            List<Long> seen = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();
            List<Integer> pageSizes = new ArrayList<>();
            boolean hasNext = true;
            while (hasNext) {
                Window<Invitation> page = invitationRepository.findByOwnerTypeAndOwnerIdAndStatusAndExpiresAtAfter(
                        OwnerType.LEAGUE, 1L, InvitationStatus.SENT, NOW, position, Limit.of(2), NEWEST_FIRST);
                page.forEach(invitation -> seen.add(invitation.getId()));
                pageSizes.add(page.size());
                hasNext = page.hasNext();
                if (hasNext) {
                    position = page.positionAt(page.size() - 1);
                }
            }

            assertThat(pageSizes).containsExactly(2, 2, 1);
            assertThat(seen).containsExactlyElementsOf(ids.reversed());
        }

        @Test
        void sentListing_excludesOverdueRows() {
            Long pending = save(OwnerType.LEAGUE, 1L, "pending@example.com", InvitationStatus.SENT, LATER);
            save(OwnerType.LEAGUE, 1L, "overdue@example.com", InvitationStatus.SENT, NOW.minus(Duration.ofHours(1)));
            entityManager.flush();
            entityManager.clear();

            Window<Invitation> sent = invitationRepository.findByOwnerTypeAndOwnerIdAndStatusAndExpiresAtAfter(
                    OwnerType.LEAGUE,
                    1L,
                    InvitationStatus.SENT,
                    NOW,
                    ScrollPosition.keyset(),
                    Limit.of(10),
                    NEWEST_FIRST);

            assertThat(sent.getContent()).extracting(Invitation::getId).containsExactly(pending);
        }

        @Test
        void otherOwnerRowsExcluded() {
            Long own = save(OwnerType.LEAGUE, 1L, "own@example.com", InvitationStatus.SENT, LATER);
            Long ownRevoked = save(OwnerType.LEAGUE, 1L, "revoked@example.com", InvitationStatus.REVOKED, LATER);
            save(OwnerType.LEAGUE, 2L, "other-league@example.com", InvitationStatus.SENT, LATER);
            save(OwnerType.GROUP, 1L, "same-id-group@example.com", InvitationStatus.SENT, LATER);
            entityManager.flush();
            entityManager.clear();

            Window<Invitation> all = invitationRepository.findByOwnerTypeAndOwnerId(
                    OwnerType.LEAGUE, 1L, ScrollPosition.keyset(), Limit.of(10), NEWEST_FIRST);
            Window<Invitation> revoked = invitationRepository.findByOwnerTypeAndOwnerIdAndStatus(
                    OwnerType.LEAGUE,
                    1L,
                    InvitationStatus.REVOKED,
                    ScrollPosition.keyset(),
                    Limit.of(10),
                    NEWEST_FIRST);

            assertThat(all.getContent()).extracting(Invitation::getId).containsExactly(ownRevoked, own);
            assertThat(revoked.getContent()).extracting(Invitation::getId).containsExactly(ownRevoked);
        }
    }

    private Long save(String email, InvitationStatus status, Instant expiresAt) {
        return save(OwnerType.LEAGUE, 1L, email, status, expiresAt);
    }

    private Long save(OwnerType ownerType, Long ownerId, String email, InvitationStatus status, Instant expiresAt) {
        Invitation invitation = new Invitation();
        invitation.setOwnerType(ownerType);
        invitation.setOwnerId(ownerId);
        invitation.setEmail(email);
        invitation.setInvitedById(INVITER_ID);
        invitation.setRole(MembershipRole.MEMBER);
        invitation.setStatus(status);
        invitation.setToken("token-" + tokenSeq++);
        invitation.setExpiresAt(expiresAt.truncatedTo(ChronoUnit.MICROS));
        invitation.setSentAt(NOW.minus(Duration.ofDays(30)));
        invitation.setLastEventAt(NOW.minus(Duration.ofDays(30)));
        return invitationRepository.save(invitation).getId();
    }
}
