package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.Optional;

@Entity
@Table(name = "standing_rsvp")
public class StandingRsvp extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "standing_rsvp_seq_gen")
    @SequenceGenerator(name = "standing_rsvp_seq_gen", sequenceName = "standing_rsvp_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "series_id")
    private Long seriesId;

    @NotNull
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @Column(name = "default_status")
    @Enumerated(EnumType.STRING)
    private RsvpStatus defaultStatus;

    @Column(name = "starts_from_date")
    private LocalDate startsFromDate;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public void setSeriesId(Long seriesId) {
        this.seriesId = seriesId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public RsvpStatus getDefaultStatus() {
        return defaultStatus;
    }

    public void setDefaultStatus(RsvpStatus defaultStatus) {
        this.defaultStatus = defaultStatus;
    }

    public Optional<LocalDate> getStartsFromDate() {
        return Optional.ofNullable(startsFromDate);
    }

    public void setStartsFromDate(LocalDate startsFromDate) {
        this.startsFromDate = startsFromDate;
    }
}
