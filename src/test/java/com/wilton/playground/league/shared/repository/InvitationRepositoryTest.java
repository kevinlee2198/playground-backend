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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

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

    private Long save(String email, InvitationStatus status, Instant expiresAt) {
        Invitation invitation = new Invitation();
        invitation.setOwnerType(OwnerType.LEAGUE);
        invitation.setOwnerId(1L);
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
