package com.wilton.playground.statistic.domain.tennis;

import static com.wilton.playground.statistic.domain.StatField.count;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatSheet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.List;

@Entity
@Table(name = "tennis_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "tennis_stats_seq", allocationSize = 50)
public class TennisStats extends AbstractStatistic {

    public static final StatSheet<TennisStats> SHEET = new StatSheet<>(
            TennisStats::new,
            List.of(
                    count("aces", TennisStats::getAces, TennisStats::setAces),
                    count("doubleFaults", TennisStats::getDoubleFaults, TennisStats::setDoubleFaults),
                    count("firstServesIn", TennisStats::getFirstServesIn, TennisStats::setFirstServesIn),
                    count("firstServeAttempts", TennisStats::getFirstServeAttempts, TennisStats::setFirstServeAttempts),
                    count(
                            "firstServePointsWon",
                            TennisStats::getFirstServePointsWon,
                            TennisStats::setFirstServePointsWon),
                    count(
                            "firstServePointsPlayed",
                            TennisStats::getFirstServePointsPlayed,
                            TennisStats::setFirstServePointsPlayed),
                    count(
                            "secondServePointsWon",
                            TennisStats::getSecondServePointsWon,
                            TennisStats::setSecondServePointsWon),
                    count(
                            "secondServePointsPlayed",
                            TennisStats::getSecondServePointsPlayed,
                            TennisStats::setSecondServePointsPlayed),
                    count(
                            "breakPointsConverted",
                            TennisStats::getBreakPointsConverted,
                            TennisStats::setBreakPointsConverted),
                    count(
                            "breakPointOpportunities",
                            TennisStats::getBreakPointOpportunities,
                            TennisStats::setBreakPointOpportunities),
                    count("breakPointsSaved", TennisStats::getBreakPointsSaved, TennisStats::setBreakPointsSaved),
                    count("breakPointsFaced", TennisStats::getBreakPointsFaced, TennisStats::setBreakPointsFaced),
                    count("returnPointsWon", TennisStats::getReturnPointsWon, TennisStats::setReturnPointsWon),
                    count("returnPointsPlayed", TennisStats::getReturnPointsPlayed, TennisStats::setReturnPointsPlayed),
                    count("winners", TennisStats::getWinners, TennisStats::setWinners),
                    count("unforcedErrors", TennisStats::getUnforcedErrors, TennisStats::setUnforcedErrors),
                    count("totalPointsWon", TennisStats::getTotalPointsWon, TennisStats::setTotalPointsWon)),
            List.of(
                    StatRule.madeOfAttempted("firstServesIn", "firstServeAttempts"),
                    StatRule.madeOfAttempted("firstServePointsWon", "firstServePointsPlayed"),
                    StatRule.madeOfAttempted("secondServePointsWon", "secondServePointsPlayed"),
                    StatRule.madeOfAttempted("breakPointsConverted", "breakPointOpportunities"),
                    StatRule.madeOfAttempted("breakPointsSaved", "breakPointsFaced"),
                    StatRule.madeOfAttempted("returnPointsWon", "returnPointsPlayed")));

    @Column(name = "aces")
    private Integer aces;

    @Column(name = "double_faults")
    private Integer doubleFaults;

    @Column(name = "first_serves_in")
    private Integer firstServesIn;

    @Column(name = "first_serve_attempts")
    private Integer firstServeAttempts;

    @Column(name = "first_serve_points_won")
    private Integer firstServePointsWon;

    @Column(name = "first_serve_points_played")
    private Integer firstServePointsPlayed;

    @Column(name = "second_serve_points_won")
    private Integer secondServePointsWon;

    @Column(name = "second_serve_points_played")
    private Integer secondServePointsPlayed;

    @Column(name = "break_points_converted")
    private Integer breakPointsConverted;

    @Column(name = "break_point_opportunities")
    private Integer breakPointOpportunities;

    @Column(name = "break_points_saved")
    private Integer breakPointsSaved;

    @Column(name = "break_points_faced")
    private Integer breakPointsFaced;

    @Column(name = "return_points_won")
    private Integer returnPointsWon;

    @Column(name = "return_points_played")
    private Integer returnPointsPlayed;

    @Column(name = "winners")
    private Integer winners;

    @Column(name = "unforced_errors")
    private Integer unforcedErrors;

    @Column(name = "total_points_won")
    private Integer totalPointsWon;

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

    public Integer getFirstServesIn() {
        return firstServesIn;
    }

    public void setFirstServesIn(Integer firstServesIn) {
        this.firstServesIn = firstServesIn;
    }

    public Integer getFirstServeAttempts() {
        return firstServeAttempts;
    }

    public void setFirstServeAttempts(Integer firstServeAttempts) {
        this.firstServeAttempts = firstServeAttempts;
    }

    public Integer getFirstServePointsWon() {
        return firstServePointsWon;
    }

    public void setFirstServePointsWon(Integer firstServePointsWon) {
        this.firstServePointsWon = firstServePointsWon;
    }

    public Integer getFirstServePointsPlayed() {
        return firstServePointsPlayed;
    }

    public void setFirstServePointsPlayed(Integer firstServePointsPlayed) {
        this.firstServePointsPlayed = firstServePointsPlayed;
    }

    public Integer getSecondServePointsWon() {
        return secondServePointsWon;
    }

    public void setSecondServePointsWon(Integer secondServePointsWon) {
        this.secondServePointsWon = secondServePointsWon;
    }

    public Integer getSecondServePointsPlayed() {
        return secondServePointsPlayed;
    }

    public void setSecondServePointsPlayed(Integer secondServePointsPlayed) {
        this.secondServePointsPlayed = secondServePointsPlayed;
    }

    public Integer getBreakPointsConverted() {
        return breakPointsConverted;
    }

    public void setBreakPointsConverted(Integer breakPointsConverted) {
        this.breakPointsConverted = breakPointsConverted;
    }

    public Integer getBreakPointOpportunities() {
        return breakPointOpportunities;
    }

    public void setBreakPointOpportunities(Integer breakPointOpportunities) {
        this.breakPointOpportunities = breakPointOpportunities;
    }

    public Integer getBreakPointsSaved() {
        return breakPointsSaved;
    }

    public void setBreakPointsSaved(Integer breakPointsSaved) {
        this.breakPointsSaved = breakPointsSaved;
    }

    public Integer getBreakPointsFaced() {
        return breakPointsFaced;
    }

    public void setBreakPointsFaced(Integer breakPointsFaced) {
        this.breakPointsFaced = breakPointsFaced;
    }

    public Integer getReturnPointsWon() {
        return returnPointsWon;
    }

    public void setReturnPointsWon(Integer returnPointsWon) {
        this.returnPointsWon = returnPointsWon;
    }

    public Integer getReturnPointsPlayed() {
        return returnPointsPlayed;
    }

    public void setReturnPointsPlayed(Integer returnPointsPlayed) {
        this.returnPointsPlayed = returnPointsPlayed;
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

    public Integer getTotalPointsWon() {
        return totalPointsWon;
    }

    public void setTotalPointsWon(Integer totalPointsWon) {
        this.totalPointsWon = totalPointsWon;
    }
}
