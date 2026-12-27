package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(name = "individual_participant")
public class IndividualParticipant extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "individual_participant_seq_gen")
    @SequenceGenerator(
            name = "individual_participant_seq_gen",
            sequenceName = "individual_participant_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @Column(name = "side_number", updatable = false)
    private Integer sideNumber;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "guest_participant_id")
    private Long guestParticipantId;

    @Column(name = "vacated_at")
    private Instant vacatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }

    public Integer getSideNumber() {
        return sideNumber;
    }

    public void setSideNumber(Integer sideNumber) {
        this.sideNumber = sideNumber;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getGuestParticipantId() {
        return guestParticipantId;
    }

    public void setGuestParticipantId(Long guestParticipantId) {
        this.guestParticipantId = guestParticipantId;
    }

    public Instant getVacatedAt() {
        return vacatedAt;
    }

    public void setVacatedAt(Instant vacatedAt) {
        this.vacatedAt = vacatedAt;
    }
}
