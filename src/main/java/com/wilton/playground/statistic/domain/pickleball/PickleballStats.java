package com.wilton.playground.statistic.domain.pickleball;

import static com.wilton.playground.statistic.domain.StatField.count;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.List;

@Entity
@Table(name = "pickleball_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "pickleball_stats_seq", allocationSize = 50)
public class PickleballStats extends AbstractStatistic {

    public static final StatSheet<PickleballStats> SHEET = new StatSheet<>(
            PickleballStats::new,
            List.of(
                    count("aces", PickleballStats::getAces, PickleballStats::setAces),
                    count("faults", PickleballStats::getFaults, PickleballStats::setFaults),
                    count("doubleFaults", PickleballStats::getDoubleFaults, PickleballStats::setDoubleFaults),
                    count("pointsWon", PickleballStats::getPointsWon, PickleballStats::setPointsWon),
                    count("winners", PickleballStats::getWinners, PickleballStats::setWinners),
                    count("unforcedErrors", PickleballStats::getUnforcedErrors, PickleballStats::setUnforcedErrors),
                    count("forcedErrors", PickleballStats::getForcedErrors, PickleballStats::setForcedErrors),
                    count("dinks", PickleballStats::getDinks, PickleballStats::setDinks),
                    count("drives", PickleballStats::getDrives, PickleballStats::setDrives),
                    count("drops", PickleballStats::getDrops, PickleballStats::setDrops),
                    count("lobs", PickleballStats::getLobs, PickleballStats::setLobs),
                    count("volleys", PickleballStats::getVolleys, PickleballStats::setVolleys),
                    count("overheads", PickleballStats::getOverheads, PickleballStats::setOverheads)),
            List.of());

    @Column(name = "points_won")
    private Integer pointsWon;

    @Column(name = "faults")
    private Integer faults;

    @Column(name = "aces")
    private Integer aces;

    @Column(name = "double_faults")
    private Integer doubleFaults;

    @Column(name = "winners")
    private Integer winners;

    @Column(name = "unforced_errors")
    private Integer unforcedErrors;

    @Column(name = "forced_errors")
    private Integer forcedErrors;

    @Column(name = "dinks")
    private Integer dinks;

    @Column(name = "drives")
    private Integer drives;

    @Column(name = "drops")
    private Integer drops;

    @Column(name = "lobs")
    private Integer lobs;

    @Column(name = "volleys")
    private Integer volleys;

    @Column(name = "overheads")
    private Integer overheads;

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

    public Integer getWinners() {
        return winners;
    }

    public void setWinners(Integer winners) {
        this.winners = winners;
    }

    public Integer getUnforcedErrors() {
        return unforcedErrors;
    }

    public void setUnforcedErrors(Integer unforcedErrors) {
        this.unforcedErrors = unforcedErrors;
    }

    public Integer getForcedErrors() {
        return forcedErrors;
    }

    public void setForcedErrors(Integer forcedErrors) {
        this.forcedErrors = forcedErrors;
    }

    public Integer getDinks() {
        return dinks;
    }

    public void setDinks(Integer dinks) {
        this.dinks = dinks;
    }

    public Integer getDrives() {
        return drives;
    }

    public void setDrives(Integer drives) {
        this.drives = drives;
    }

    public Integer getDrops() {
        return drops;
    }

    public void setDrops(Integer drops) {
        this.drops = drops;
    }

    public Integer getLobs() {
        return lobs;
    }

    public void setLobs(Integer lobs) {
        this.lobs = lobs;
    }

    public Integer getVolleys() {
        return volleys;
    }

    public void setVolleys(Integer volleys) {
        this.volleys = volleys;
    }

    public Integer getOverheads() {
        return overheads;
    }

    public void setOverheads(Integer overheads) {
        this.overheads = overheads;
    }
}
