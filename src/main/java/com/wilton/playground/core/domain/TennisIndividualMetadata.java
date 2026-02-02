package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.List;

/**
 * Tennis-specific individual participant metadata.
 */
@Entity
@Table(name = "tennis_individual_metadata")
public final class TennisIndividualMetadata extends AbstractAuditingEntity<Long>
        implements IndividualParticipantMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tennis_individual_metadata_seq_gen")
    @SequenceGenerator(
            name = "tennis_individual_metadata_seq_gen",
            sequenceName = "tennis_individual_metadata_seq",
            allocationSize = 50)
    private Long id;

    @NotNull
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "individual_participant_id", unique = true, nullable = false)
    private IndividualParticipant individualParticipant;

    @Column(name = "sets_won", nullable = false)
    private int setsWon = 0;

    @OneToMany(mappedBy = "tennisIndividualMetadata", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("setNumber ASC")
    private List<TennisSetScore> sets = new ArrayList<>();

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

    public int getSetsWon() {
        return setsWon;
    }

    public void setSetsWon(int setsWon) {
        this.setsWon = setsWon;
    }

    public List<TennisSetScore> getSets() {
        return sets;
    }

    public void setSets(List<TennisSetScore> sets) {
        this.sets = sets;
    }
}
