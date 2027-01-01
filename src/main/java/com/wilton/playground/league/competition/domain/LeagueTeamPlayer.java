package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.user.domain.Person;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "league_team_player")
public class LeagueTeamPlayer extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "league_team_player_seq_gen")
    @SequenceGenerator(
            name = "league_team_player_seq_gen",
            sequenceName = "league_team_player_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "team_id", updatable = false)
    private Long teamId;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id", updatable = false)
    private Person person;

    @Column(name = "captain")
    private boolean captain;

    @Column(name = "number")
    private String number;

    @NotNull
    @Column(name = "joined_at", updatable = false)
    private Instant joinedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "end_reason")
    @Enumerated(EnumType.STRING)
    private MembershipEndReason endReason;

    protected LeagueTeamPlayer() {}

    public LeagueTeamPlayer(Long teamId, Person person, Instant joinedAt) {
        this.teamId = teamId;
        this.person = person;
        this.joinedAt = joinedAt;
    }

    public void end(Instant endedAt, MembershipEndReason endReason) {
        this.endedAt = endedAt;
        this.endReason = endReason;
    }

    public void resume() {
        end(null, null);
    }

    public Long getId() {
        return id;
    }

    public Long getTeamId() {
        return teamId;
    }

    public Person getPerson() {
        return person;
    }

    public Long getUserId() {
        return person.getUserId();
    }

    public boolean isCaptain() {
        return captain;
    }

    public void setCaptain(boolean captain) {
        this.captain = captain;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public MembershipEndReason getEndReason() {
        return endReason;
    }
}
