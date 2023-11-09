package com.wilton.playground.statistic.domain.basketball;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.service.basketball.dto.BasketballBoxScoreSaveRequest;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "basketball_box_score")
public class BasketballBoxScore extends AbstractAuditingEntity<StatisticEntityId> {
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

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "made", column = @Column(name = "field_goals_made")),
            @AttributeOverride(name = "attempted", column = @Column(name = "field_goals_attempted")),
            @AttributeOverride(name = "percentage", column = @Column(name = "field_goal_percentage")),
    })
    private GenericShotGroup fieldGoals = new GenericShotGroup();

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "made", column = @Column(name = "three_pointers_made")),
            @AttributeOverride(name = "attempted", column = @Column(name = "three_pointers_attempted")),
            @AttributeOverride(name = "percentage", column = @Column(name = "three_pointers_percentage")),
    })
    private GenericShotGroup threePointers = new GenericShotGroup();

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "made", column = @Column(name = "two_pointers_made")),
            @AttributeOverride(name = "attempted", column = @Column(name = "two_pointers_attempted")),
            @AttributeOverride(name = "percentage", column = @Column(name = "two_pointer_percentage")),
    })
    private GenericShotGroup twoPointers = new GenericShotGroup();

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "made", column = @Column(name = "free_throws_made")),
            @AttributeOverride(name = "attempted", column = @Column(name = "free_throws_attempted")),
            @AttributeOverride(name = "percentage", column = @Column(name = "free_throw_percentage")),
    })
    private GenericShotGroup freeThrows = new GenericShotGroup();

    @Column(name = "offensive_rebounds")
    private Integer offensiveRebounds;

    @Column(name = "defensive_rebounds")
    private Integer defensiveRebounds;

    @Column(name = "total_rebounds")
    private Integer totalRebounds;

    @Column(name = "assists")
    private Integer assists;

    @Column(name = "steals")
    private Integer steals;

    @Column(name = "blocks")
    private Integer blocks;

    @Column(name = "turnovers")
    private Integer turnovers;

    @Column(name = "personal_fouls")
    private Integer personalFouls;

    @Column(name = "points")
    private Integer points;

    public BasketballBoxScore() {
    }

    public BasketballBoxScore(BasketballBoxScoreSaveRequest saveRequest) {
        GenericShotGroup fieldGoals = new GenericShotGroup(saveRequest.getFieldGoalsMade(), saveRequest.getFieldGoalsAttempted(), saveRequest.getFieldGoalPercentage());
        this.setFieldGoals(fieldGoals);

        GenericShotGroup threePointers = new GenericShotGroup(saveRequest.getThreePointersMade(), saveRequest.getThreePointersAttempted(), saveRequest.getThreePointerPercentage());
        this.setThreePointers(threePointers);

        GenericShotGroup twoPointers = new GenericShotGroup(saveRequest.getTwoPointersMade(), saveRequest.getTwoPointersAttempted(), saveRequest.getTwoPointerPercentage());
        this.setTwoPointers(twoPointers);

        GenericShotGroup freeThrows = new GenericShotGroup(saveRequest.getFreeThrowsMade(), saveRequest.getFreeThrowsAttempted(), saveRequest.getFreeThrowPercentage());
        this.setFreeThrows(freeThrows);

        this.setOffensiveRebounds(saveRequest.getOffensiveRebounds());
        this.setDefensiveRebounds(saveRequest.getDefensiveRebounds());
        this.setTotalRebounds(saveRequest.getTotalRebounds());
        this.setAssists(saveRequest.getAssists());
        this.setSteals(saveRequest.getSteals());
        this.setBlocks(saveRequest.getBlocks());
        this.setTurnovers(saveRequest.getTurnovers());
        this.setPersonalFouls(saveRequest.getPersonalFouls());
        this.setPoints(saveRequest.getPoints());
    }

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

    public GenericShotGroup getFieldGoals() {
        return fieldGoals;
    }

    public void setFieldGoals(GenericShotGroup fieldGoals) {
        this.fieldGoals = fieldGoals;
    }

    public GenericShotGroup getThreePointers() {
        return threePointers == null ?
                new GenericShotGroup() :
                threePointers;
    }

    public void setThreePointers(GenericShotGroup threePointers) {
        this.threePointers = threePointers;
    }

    public GenericShotGroup getTwoPointers() {
        return twoPointers == null ?
                new GenericShotGroup() :
                twoPointers;
    }

    public void setTwoPointers(GenericShotGroup twoPointers) {
        this.twoPointers = twoPointers;
    }

    public GenericShotGroup getFreeThrows() {
        return freeThrows == null ?
                new GenericShotGroup() :
                freeThrows;
    }

    public void setFreeThrows(GenericShotGroup freeThrows) {
        this.freeThrows = freeThrows;
    }

    public Integer getOffensiveRebounds() {
        return offensiveRebounds;
    }

    public void setOffensiveRebounds(Integer offensiveRebounds) {
        this.offensiveRebounds = offensiveRebounds;
    }

    public Integer getDefensiveRebounds() {
        return defensiveRebounds;
    }

    public void setDefensiveRebounds(Integer defensiveRebounds) {
        this.defensiveRebounds = defensiveRebounds;
    }

    public Integer getTotalRebounds() {
        return totalRebounds;
    }

    public void setTotalRebounds(Integer totalRebounds) {
        this.totalRebounds = totalRebounds;
    }

    public Integer getAssists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer getSteals() {
        return steals;
    }

    public void setSteals(Integer steals) {
        this.steals = steals;
    }

    public Integer getBlocks() {
        return blocks;
    }

    public void setBlocks(Integer blocks) {
        this.blocks = blocks;
    }

    public Integer getTurnovers() {
        return turnovers;
    }

    public void setTurnovers(Integer turnovers) {
        this.turnovers = turnovers;
    }

    public Integer getPersonalFouls() {
        return personalFouls;
    }

    public void setPersonalFouls(Integer personalFouls) {
        this.personalFouls = personalFouls;
    }

    public Integer getPoints() {
        return points;
    }

    public void setPoints(Integer points) {
        this.points = points;
    }
}
