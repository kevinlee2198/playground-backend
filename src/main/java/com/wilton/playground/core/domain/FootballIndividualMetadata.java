package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Football-specific individual participant metadata.
 */
@Entity
@Table(name = "football_individual_metadata")
public final class FootballIndividualMetadata extends AbstractAuditingEntity<Long>
        implements IndividualParticipantMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "individual_participant_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private IndividualParticipant individualParticipant;

    @Column(name = "score", nullable = false)
    private int score = 0;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public IndividualParticipant getIndividualParticipant() {
        return individualParticipant;
    }

    public void setIndividualParticipant(IndividualParticipant individualParticipant) {
        this.individualParticipant = individualParticipant;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }
}
