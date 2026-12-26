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
import java.sql.Types;
import java.time.Instant;
import java.util.Set;
import org.hibernate.annotations.JdbcTypeCode;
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

    @NotNull
    @Column(name = "reported_by_id")
    private Long reportedById;

    @NotNull
    @JdbcTypeCode(Types.ARRAY)
    @Column(name = "reported_by_team_ids", columnDefinition = "BIGINT[]")
    private Long[] reportedByTeamIds = new Long[0];

    @NotNull
    @Column(name = "reported_at")
    private Instant reportedAt;

    @Column(name = "confirmed_by_id")
    private Long confirmedById;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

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

    public Set<Long> getReportedByTeamIds() {
        return Set.of(reportedByTeamIds);
    }

    public void setReportedByTeamIds(Set<Long> reportedByTeamIds) {
        this.reportedByTeamIds = reportedByTeamIds.toArray(Long[]::new);
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public void setReportedAt(Instant reportedAt) {
        this.reportedAt = reportedAt;
    }

    public Long getConfirmedById() {
        return confirmedById;
    }

    public void setConfirmedById(Long confirmedById) {
        this.confirmedById = confirmedById;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Long getForfeitWinnerTeamInstanceId() {
        return forfeitWinnerTeamInstanceId;
    }

    public void setForfeitWinnerTeamInstanceId(Long forfeitWinnerTeamInstanceId) {
        this.forfeitWinnerTeamInstanceId = forfeitWinnerTeamInstanceId;
    }
}
