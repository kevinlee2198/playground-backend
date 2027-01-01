package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import org.springframework.data.domain.Persistable;

/**
 * Implements {@link Persistable} so that Spring Data's {@code save()} routes to
 * {@code EntityManager.persist()} (single INSERT) instead of {@code merge()} (SELECT then INSERT)
 * for application-assigned primary keys. See the Spring Data JPA reference manual, section on
 * persisting entities with manually assigned identifiers.
 */
@Entity
@Table(name = "game_result")
public class GameResult extends AbstractAuditingEntity<Long> implements Persistable<Long> {

    @Id
    @Column(name = "id")
    private Long id;

    @Transient
    private boolean isNew = true;

    @Column(name = "reported_by_id")
    private Long reportedById;

    @Column(name = "reported_side_id")
    private Long reportedSideId;

    @Column(name = "reported_at")
    private Instant reportedAt;

    @Column(name = "objected_at")
    private Instant objectedAt;

    @Column(name = "confirmed_by_id")
    private Long confirmedById;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "stated")
    private StatedResult stated;

    @Column(name = "stated_winner_side_id")
    private Long statedWinnerSideId;

    protected GameResult() {}

    public GameResult(Long gameId) {
        this.id = gameId;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    public boolean isConfirmed() {
        return confirmedAt != null;
    }

    public boolean isWaiting() {
        return reportedAt != null && confirmedAt == null;
    }

    public boolean isWaitingOrConfirmed() {
        return isWaiting() || isConfirmed();
    }

    public boolean isStated() {
        return stated != null;
    }

    public boolean isForfeit() {
        return stated == StatedResult.FORFEIT;
    }

    public boolean wasObjectedTo() {
        return objectedAt != null;
    }

    public boolean saysNothing() {
        return !isWaitingOrConfirmed() && !isStated() && !wasObjectedTo();
    }

    public void report(Long userId, Long sideId, Instant now) {
        reportedById = userId;
        reportedSideId = sideId;
        reportedAt = now;
    }

    public void clearReport() {
        report(null, null, null);
    }

    public void object(Instant now) {
        if (objectedAt == null) {
            objectedAt = now;
        }
    }

    public void confirm(Long userId, Instant now) {
        confirmedById = userId;
        confirmedAt = now;
    }

    public void clearConfirmation() {
        confirm(null, null);
    }

    public void state(StatedResult result, Long winnerSideId) {
        stated = result;
        statedWinnerSideId = winnerSideId;
    }

    public void clearStated() {
        state(null, null);
    }

    public Long getReportedById() {
        return reportedById;
    }

    public Long getReportedSideId() {
        return reportedSideId;
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Long getStatedWinnerSideId() {
        return statedWinnerSideId;
    }
}
