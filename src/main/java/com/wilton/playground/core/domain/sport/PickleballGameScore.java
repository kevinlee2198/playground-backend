package com.wilton.playground.core.domain.sport;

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

/**
 * Pickleball game score entity. Belongs to either a team or individual pickleball metadata.
 * The service layer ensures exactly one FK is set.
 */
@Entity
@Table(name = "pickleball_game_score")
public class PickleballGameScore extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "pickleball_game_score_seq_gen")
    @SequenceGenerator(
            name = "pickleball_game_score_seq_gen",
            sequenceName = "pickleball_game_score_seq",
            allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pickleball_team_metadata_id")
    private PickleballTeamMetadata pickleballTeamMetadata;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pickleball_individual_metadata_id")
    private PickleballIndividualMetadata pickleballIndividualMetadata;

    @Column(name = "game_number", nullable = false)
    private int gameNumber;

    @Column(name = "points_scored", nullable = false)
    private int pointsScored;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PickleballTeamMetadata getPickleballTeamMetadata() {
        return pickleballTeamMetadata;
    }

    public void setPickleballTeamMetadata(PickleballTeamMetadata pickleballTeamMetadata) {
        this.pickleballTeamMetadata = pickleballTeamMetadata;
    }

    public PickleballIndividualMetadata getPickleballIndividualMetadata() {
        return pickleballIndividualMetadata;
    }

    public void setPickleballIndividualMetadata(PickleballIndividualMetadata pickleballIndividualMetadata) {
        this.pickleballIndividualMetadata = pickleballIndividualMetadata;
    }

    public int getGameNumber() {
        return gameNumber;
    }

    public void setGameNumber(int gameNumber) {
        this.gameNumber = gameNumber;
    }

    public int getPointsScored() {
        return pointsScored;
    }

    public void setPointsScored(int pointsScored) {
        this.pointsScored = pointsScored;
    }
}
