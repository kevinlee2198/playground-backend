package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.core.domain.IndividualParticipant;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Pickleball-specific individual participant metadata.
 */
@Entity
@Table(name = "pickleball_individual_metadata")
public final class PickleballIndividualMetadata extends AbstractAuditingEntity<Long>
        implements IndividualParticipantMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "individual_participant_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private IndividualParticipant individualParticipant;

    @Column(name = "games_won", nullable = false)
    private int gamesWon = 0;

    @OneToMany(
            mappedBy = "pickleballIndividualMetadata",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.LAZY)
    @OrderBy("gameNumber ASC")
    private List<PickleballGameScore> games = new ArrayList<>();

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

    public int getGamesWon() {
        return gamesWon;
    }

    public void setGamesWon(int gamesWon) {
        this.gamesWon = gamesWon;
    }

    public List<PickleballGameScore> getGames() {
        return games;
    }

    public void setGames(List<PickleballGameScore> games) {
        this.games = games;
    }
}
