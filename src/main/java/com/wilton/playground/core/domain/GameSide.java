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
import java.util.UUID;
import org.hibernate.annotations.Formula;

@Entity
@Table(name = "game_side")
public class GameSide extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_side_seq_gen")
    @SequenceGenerator(name = "game_side_seq_gen", sequenceName = "game_side_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @Column(name = "side_number", updatable = false)
    private Integer sideNumber;

    @Column(name = "name")
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "league_team_id")
    private Long leagueTeamId;

    @Formula("(select t.name from league_team t where t.id = league_team_id)")
    private String leagueTeamName;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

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

    /** A side of a league team has no name of its own: it always bears the one the team has now. */
    public String getName() {
        return leagueTeamId == null ? name : leagueTeamName;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getLeagueTeamId() {
        return leagueTeamId;
    }

    public void setLeagueTeamId(Long leagueTeamId) {
        this.leagueTeamId = leagueTeamId;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }
}
