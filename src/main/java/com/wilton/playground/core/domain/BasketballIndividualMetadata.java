package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

/**
 * Basketball-specific individual participant metadata.
 */
@Entity
@Table(name = "basketball_individual_metadata")
public final class BasketballIndividualMetadata extends AbstractAuditingEntity<Long>
        implements IndividualParticipantMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "basketball_individual_metadata_seq_gen")
    @SequenceGenerator(
            name = "basketball_individual_metadata_seq_gen",
            sequenceName = "basketball_individual_metadata_seq",
            allocationSize = 50)
    private Long id;

    @NotNull
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "individual_participant_id", unique = true, nullable = false)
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
