package com.wilton.playground.league.casual.domain;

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
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "occurrence_rsvp")
public class OccurrenceRsvp {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "occurrence_rsvp_seq_gen")
    @SequenceGenerator(name = "occurrence_rsvp_seq_gen", sequenceName = "occurrence_rsvp_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "series_id")
    private Long seriesId;

    @NotNull
    @Column(name = "local_occurrence_date")
    private LocalDate localOccurrenceDate;

    @NotNull
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private RsvpStatus status;

    @NotNull
    @Column(name = "source")
    @Enumerated(EnumType.STRING)
    private RsvpSource source;

    @Column(name = "guest_name")
    private String guestName;

    @Column(name = "resolved_to_game_id")
    private Long resolvedToGameId;

    @Column(name = "tombstoned_at")
    private Instant tombstonedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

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

    public LocalDate getLocalOccurrenceDate() {
        return localOccurrenceDate;
    }

    public void setLocalOccurrenceDate(LocalDate localOccurrenceDate) {
        this.localOccurrenceDate = localOccurrenceDate;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public RsvpStatus getStatus() {
        return status;
    }

    public void setStatus(RsvpStatus status) {
        this.status = status;
    }

    public RsvpSource getSource() {
        return source;
    }

    public void setSource(RsvpSource source) {
        this.source = source;
    }

    public Optional<String> getGuestName() {
        return Optional.ofNullable(guestName);
    }

    public void setGuestName(String guestName) {
        this.guestName = guestName;
    }

    public Optional<Long> getResolvedToGameId() {
        return Optional.ofNullable(resolvedToGameId);
    }

    public void setResolvedToGameId(Long resolvedToGameId) {
        this.resolvedToGameId = resolvedToGameId;
    }

    public Optional<Instant> getTombstonedAt() {
        return Optional.ofNullable(tombstonedAt);
    }

    public void setTombstonedAt(Instant tombstonedAt) {
        this.tombstonedAt = tombstonedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
