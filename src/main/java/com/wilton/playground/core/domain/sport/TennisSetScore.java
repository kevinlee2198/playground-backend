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
 * Tennis set score entity. Belongs to either a team or individual tennis metadata.
 * The service layer ensures exactly one FK is set.
 */
@Entity
@Table(name = "tennis_set_score")
public class TennisSetScore extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tennis_set_score_seq_gen")
    @SequenceGenerator(name = "tennis_set_score_seq_gen", sequenceName = "tennis_set_score_seq", allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tennis_team_metadata_id")
    private TennisTeamMetadata tennisTeamMetadata;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tennis_individual_metadata_id")
    private TennisIndividualMetadata tennisIndividualMetadata;

    @Column(name = "set_number", nullable = false)
    private int setNumber;

    @Column(name = "games_won", nullable = false)
    private int gamesWon;

    @Column(name = "tiebreak_points")
    private Integer tiebreakPoints;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public TennisTeamMetadata getTennisTeamMetadata() {
        return tennisTeamMetadata;
    }

    public void setTennisTeamMetadata(TennisTeamMetadata tennisTeamMetadata) {
        this.tennisTeamMetadata = tennisTeamMetadata;
    }

    public TennisIndividualMetadata getTennisIndividualMetadata() {
        return tennisIndividualMetadata;
    }

    public void setTennisIndividualMetadata(TennisIndividualMetadata tennisIndividualMetadata) {
        this.tennisIndividualMetadata = tennisIndividualMetadata;
    }

    public int getSetNumber() {
        return setNumber;
    }

    public void setSetNumber(int setNumber) {
        this.setNumber = setNumber;
    }

    public int getGamesWon() {
        return gamesWon;
    }

    public void setGamesWon(int gamesWon) {
        this.gamesWon = gamesWon;
    }

    public Integer getTiebreakPoints() {
        return tiebreakPoints;
    }

    public void setTiebreakPoints(Integer tiebreakPoints) {
        this.tiebreakPoints = tiebreakPoints;
    }
}
