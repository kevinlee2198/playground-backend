package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Optional;

@Entity
@Table(name = "league_team_roster")
public class LeagueTeamRoster extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "league_team_roster_seq_gen")
    @SequenceGenerator(
            name = "league_team_roster_seq_gen",
            sequenceName = "league_team_roster_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "team_id")
    private Long teamId;

    @NotNull
    @Column(name = "player_id")
    private Long playerId;

    @NotNull
    @Column(name = "added_at")
    private Instant addedAt = Instant.now();

    @Column(name = "removed_at")
    private Instant removedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTeamId() {
        return teamId;
    }

    public void setTeamId(Long teamId) {
        this.teamId = teamId;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public void setPlayerId(Long playerId) {
        this.playerId = playerId;
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(Instant addedAt) {
        this.addedAt = addedAt;
    }

    public Optional<Instant> getRemovedAt() {
        return Optional.ofNullable(removedAt);
    }

    public void setRemovedAt(Instant removedAt) {
        this.removedAt = removedAt;
    }
}
