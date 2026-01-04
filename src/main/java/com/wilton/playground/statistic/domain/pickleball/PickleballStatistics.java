package com.wilton.playground.statistic.domain.pickleball;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "pickleball_statistics")
public class PickleballStatistics extends AbstractAuditingEntity<StatisticEntityId> {

    @EmbeddedId
    private StatisticEntityId id = new StatisticEntityId();

    @ManyToOne
    @MapsId("playerId")
    @JoinColumn(name = "player_id")
    private Player player;

    @ManyToOne
    @MapsId("gameId")
    @JoinColumn(name = "game_id")
    private Game game;

    @Column(name = "points_won")
    private Integer pointsWon;

    @Column(name = "faults")
    private Integer faults;

    @Column(name = "aces")
    private Integer aces;

    @Column(name = "double_faults")
    private Integer doubleFaults;

    public StatisticEntityId getId() {
        return id;
    }

    public void setId(StatisticEntityId id) {
        this.id = id;
    }

    public Player getPlayer() {
        return player;
    }

    public void setPlayer(Player player) {
        this.player = player;
    }

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }

    public Integer getPointsWon() {
        return pointsWon;
    }

    public void setPointsWon(Integer pointsWon) {
        this.pointsWon = pointsWon;
    }

    public Integer getFaults() {
        return faults;
    }

    public void setFaults(Integer faults) {
        this.faults = faults;
    }

    public Integer getAces() {
        return aces;
    }

    public void setAces(Integer aces) {
        this.aces = aces;
    }

    public Integer getDoubleFaults() {
        return doubleFaults;
    }

    public void setDoubleFaults(Integer doubleFaults) {
        this.doubleFaults = doubleFaults;
    }
}
