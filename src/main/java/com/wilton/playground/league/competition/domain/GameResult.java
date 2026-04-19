package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Persistable;

/**
 * Shares its primary key with {@code core.Game} (FK constraint in the DB). To keep a clean
 * Spring Modulith boundary we do not model a JPA association to {@code Game}, so services must
 * set {@code id = game.getId()} explicitly before {@code save()}.
 *
 * <p>Implements {@link Persistable} so that Spring Data's {@code save()} routes to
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

    @NotNull
    @Column(name = "reported_by_id")
    private Long reportedById;

    @NotNull
    @Column(name = "reported_at")
    private Instant reportedAt;

    @Column(name = "confirmed_by_id")
    private Long confirmedById;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "disputed_by_id")
    private Long disputedById;

    @Column(name = "disputed_at")
    private Instant disputedAt;

    @Column(name = "dispute_note")
    private String disputeNote;

    @Column(name = "forfeit_winner_team_instance_id")
    private Long forfeitWinnerTeamInstanceId;

    @Override
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public Long getReportedById() {
        return reportedById;
    }

    public void setReportedById(Long reportedById) {
        this.reportedById = reportedById;
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public void setReportedAt(Instant reportedAt) {
        this.reportedAt = reportedAt;
    }

    public Optional<Long> getConfirmedById() {
        return Optional.ofNullable(confirmedById);
    }

    public void setConfirmedById(Long confirmedById) {
        this.confirmedById = confirmedById;
    }

    public Optional<Instant> getConfirmedAt() {
        return Optional.ofNullable(confirmedAt);
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Optional<Long> getDisputedById() {
        return Optional.ofNullable(disputedById);
    }

    public void setDisputedById(Long disputedById) {
        this.disputedById = disputedById;
    }

    public Optional<Instant> getDisputedAt() {
        return Optional.ofNullable(disputedAt);
    }

    public void setDisputedAt(Instant disputedAt) {
        this.disputedAt = disputedAt;
    }

    public Optional<String> getDisputeNote() {
        return Optional.ofNullable(disputeNote);
    }

    public void setDisputeNote(String disputeNote) {
        this.disputeNote = disputeNote;
    }

    public Optional<Long> getForfeitWinnerTeamInstanceId() {
        return Optional.ofNullable(forfeitWinnerTeamInstanceId);
    }

    public void setForfeitWinnerTeamInstanceId(Long forfeitWinnerTeamInstanceId) {
        this.forfeitWinnerTeamInstanceId = forfeitWinnerTeamInstanceId;
    }
}
