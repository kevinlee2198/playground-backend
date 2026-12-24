package com.wilton.playground.statistic.domain.volleyball;

import static com.wilton.playground.statistic.domain.StatField.count;

import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatSheet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "volleyball_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "volleyball_stats_seq", allocationSize = 50)
public class VolleyballStats extends AbstractStatistic {

    public static final StatSheet<VolleyballStats> SHEET = new StatSheet<>(
            VolleyballStats::new,
            List.of(
                    count("kills", VolleyballStats::getKills, VolleyballStats::setKills),
                    count("attackErrors", VolleyballStats::getAttackErrors, VolleyballStats::setAttackErrors),
                    count("attackAttempts", VolleyballStats::getAttackAttempts, VolleyballStats::setAttackAttempts),
                    count("aces", VolleyballStats::getAces, VolleyballStats::setAces),
                    count("serviceErrors", VolleyballStats::getServiceErrors, VolleyballStats::setServiceErrors),
                    count("blocks", VolleyballStats::getBlocks, VolleyballStats::setBlocks),
                    count("blockErrors", VolleyballStats::getBlockErrors, VolleyballStats::setBlockErrors),
                    count("digs", VolleyballStats::getDigs, VolleyballStats::setDigs),
                    count("receptionErrors", VolleyballStats::getReceptionErrors, VolleyballStats::setReceptionErrors),
                    count("assists", VolleyballStats::getAssists, VolleyballStats::setAssists)),
            List.of(new StatRule.NotMore(
                    ViolationCode.ATTACKS_EXCEED_ATTEMPTS, List.of("kills", "attackErrors"), "attackAttempts")));

    @Column(name = "kills")
    private Integer kills;

    @Column(name = "attack_errors")
    private Integer attackErrors;

    @Column(name = "attack_attempts")
    private Integer attackAttempts;

    @Column(name = "aces")
    private Integer aces;

    @Column(name = "service_errors")
    private Integer serviceErrors;

    @Column(name = "blocks")
    private Integer blocks;

    @Column(name = "block_errors")
    private Integer blockErrors;

    @Column(name = "digs")
    private Integer digs;

    @Column(name = "reception_errors")
    private Integer receptionErrors;

    @Column(name = "assists")
    private Integer assists;

    @Column(name = "points")
    private Integer points;

    public Integer getKills() {
        return kills;
    }

    public void setKills(Integer kills) {
        this.kills = kills;
    }

    public Integer getAttackErrors() {
        return attackErrors;
    }

    public void setAttackErrors(Integer attackErrors) {
        this.attackErrors = attackErrors;
    }

    public Integer getAttackAttempts() {
        return attackAttempts;
    }

    public void setAttackAttempts(Integer attackAttempts) {
        this.attackAttempts = attackAttempts;
    }

    public Integer getAces() {
        return aces;
    }

    public void setAces(Integer aces) {
        this.aces = aces;
    }

    public Integer getServiceErrors() {
        return serviceErrors;
    }

    public void setServiceErrors(Integer serviceErrors) {
        this.serviceErrors = serviceErrors;
    }

    public Integer getBlocks() {
        return blocks;
    }

    public void setBlocks(Integer blocks) {
        this.blocks = blocks;
    }

    public Integer getBlockErrors() {
        return blockErrors;
    }

    public void setBlockErrors(Integer blockErrors) {
        this.blockErrors = blockErrors;
    }

    public Integer getDigs() {
        return digs;
    }

    public void setDigs(Integer digs) {
        this.digs = digs;
    }

    public Integer getReceptionErrors() {
        return receptionErrors;
    }

    public void setReceptionErrors(Integer receptionErrors) {
        this.receptionErrors = receptionErrors;
    }

    public Integer getAssists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer getPoints() {
        return points;
    }

    @Override
    public void recalculate() {
        if (kills == null && aces == null && blocks == null) {
            this.points = null;
            return;
        }

        int killsValue = Objects.requireNonNullElse(kills, 0);
        int acesValue = Objects.requireNonNullElse(aces, 0);
        int blocksValue = Objects.requireNonNullElse(blocks, 0);
        this.points = killsValue + acesValue + blocksValue;
    }
}
