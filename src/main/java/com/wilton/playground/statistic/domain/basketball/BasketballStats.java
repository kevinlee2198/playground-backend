package com.wilton.playground.statistic.domain.basketball;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.Objects;

@Entity
@Table(name = "basketball_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "basketball_stats_seq", allocationSize = 50)
public class BasketballStats extends AbstractStatistic {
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

    public GenericShotGroup getFieldGoals() {
        return fieldGoals;
    }

    public GenericShotGroup getThreePointers() {
        if (threePointers == null) {
            threePointers = new GenericShotGroup();
        }
        return threePointers;
    }

    public void setThreePointers(GenericShotGroup threePointers) {
        this.threePointers = threePointers;
    }

    public GenericShotGroup getTwoPointers() {
        if (twoPointers == null) {
            twoPointers = new GenericShotGroup();
        }
        return twoPointers;
    }

    public void setTwoPointers(GenericShotGroup twoPointers) {
        this.twoPointers = twoPointers;
    }

    public GenericShotGroup getFreeThrows() {
        if (freeThrows == null) {
            freeThrows = new GenericShotGroup();
        }
        return freeThrows;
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

    @Override
    public void recalculate() {
        getTwoPointers().calculatePercentage();
        getThreePointers().calculatePercentage();
        getFreeThrows().calculatePercentage();
        calculateFieldGoals();
        calculatePoints();
        calculateTotalRebounds();
    }

    private void calculateTotalRebounds() {
        Integer totalRebounds;
        if (offensiveRebounds == null && defensiveRebounds == null) {
            totalRebounds = null;
        } else if (offensiveRebounds == null) {
            totalRebounds = defensiveRebounds;
        } else if (defensiveRebounds == null) {
            totalRebounds = offensiveRebounds;
        } else {
            totalRebounds = offensiveRebounds + defensiveRebounds;
        }
        this.totalRebounds = totalRebounds;
    }

    private void calculatePoints() {
        if (getFreeThrows().getMade() == null
                && getTwoPointers().getMade() == null
                && getThreePointers().getMade() == null) {
            this.points = null;
            return;
        }

        int freeThrowsValue = Objects.requireNonNullElse(getFreeThrows().getMade(), 0);
        int twoPointerValue = Objects.requireNonNullElse(getTwoPointers().getMade(), 0) * 2;
        int threePointerValue = Objects.requireNonNullElse(getThreePointers().getMade(), 0) * 3;
        this.points = freeThrowsValue + twoPointerValue + threePointerValue;
    }

    private void calculateFieldGoals() {
        if (getTwoPointers().getMade() == null
                && getThreePointers().getMade() == null
                && getTwoPointers().getAttempted() == null
                && getThreePointers().getAttempted() == null) {
            this.fieldGoals = new GenericShotGroup();
            return;
        }

        int fieldGoalsMade = Objects.requireNonNullElse(getTwoPointers().getMade(), 0)
                + Objects.requireNonNullElse(getThreePointers().getMade(), 0);
        int fieldGoalsAttempted = Objects.requireNonNullElse(getTwoPointers().getAttempted(), 0)
                + Objects.requireNonNullElse(getThreePointers().getAttempted(), 0);

        this.fieldGoals = new GenericShotGroup(fieldGoalsMade, fieldGoalsAttempted);
    }
}
