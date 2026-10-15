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

    /** When the row entered WAITLIST — the FIFO key. Non-null iff {@code status == WAITLIST} (DB CHECK). */
    @Column(name = "waitlisted_at")
    private Instant waitlistedAt;

    /**
     * The guest's {@code IndividualParticipant} created at materialization (INDIVIDUAL games only),
     * so a withdrawal can remove the whole party. Null for TEAM games and guest-less rows.
     */
    @Column(name = "promoted_guest_participant_id")
    private Long promotedGuestParticipantId;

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

    /**
     * The only status mutator (PR 10 spec §3.2): keeps {@code waitlistedAt} in step with the
     * status — set on entry to WAITLIST, cleared on exit, untouched on WAITLIST → WAITLIST (a
     * repeated request keeps its queue position). {@code source} is the caller's to set.
     */
    public void changeStatus(RsvpStatus newStatus, Instant now) {
        if (newStatus == RsvpStatus.WAITLIST) {
            if (status != RsvpStatus.WAITLIST) {
                waitlistedAt = now;
            }
        } else {
            waitlistedAt = null;
        }
        status = newStatus;
    }

    public Instant getWaitlistedAt() {
        return waitlistedAt;
    }

    public Long getPromotedGuestParticipantId() {
        return promotedGuestParticipantId;
    }

    public void setPromotedGuestParticipantId(Long promotedGuestParticipantId) {
        this.promotedGuestParticipantId = promotedGuestParticipantId;
    }

    public RsvpSource getSource() {
        return source;
    }

    public void setSource(RsvpSource source) {
        this.source = source;
    }

    public String getGuestName() {
        return guestName;
    }

    public void setGuestName(String guestName) {
        this.guestName = guestName;
    }

    public Long getResolvedToGameId() {
        return resolvedToGameId;
    }

    public void setResolvedToGameId(Long resolvedToGameId) {
        this.resolvedToGameId = resolvedToGameId;
    }

    public Instant getTombstonedAt() {
        return tombstonedAt;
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
