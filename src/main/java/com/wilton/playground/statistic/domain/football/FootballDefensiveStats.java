package com.wilton.playground.statistic.domain.football;

import static com.wilton.playground.statistic.domain.StatField.count;
import static com.wilton.playground.statistic.domain.StatField.signedYards;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.List;

@Entity
@Table(name = "football_defensive_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "football_defensive_stats_seq", allocationSize = 50)
public class FootballDefensiveStats extends AbstractStatistic {

    public static final StatSheet<FootballDefensiveStats> SHEET = new StatSheet<>(
            FootballDefensiveStats::new,
            List.of(
                    count(
                            "soloTackles",
                            FootballDefensiveStats::getSoloTackles,
                            FootballDefensiveStats::setSoloTackles),
                    count(
                            "assistedTackles",
                            FootballDefensiveStats::getAssistedTackles,
                            FootballDefensiveStats::setAssistedTackles),
                    count("sacks", FootballDefensiveStats::getSacks, FootballDefensiveStats::setSacks),
                    count(
                            "tacklesForLoss",
                            FootballDefensiveStats::getTacklesForLoss,
                            FootballDefensiveStats::setTacklesForLoss),
                    count(
                            "passesDefended",
                            FootballDefensiveStats::getPassesDefended,
                            FootballDefensiveStats::setPassesDefended),
                    count(
                            "interceptions",
                            FootballDefensiveStats::getInterceptions,
                            FootballDefensiveStats::setInterceptions),
                    signedYards(
                            "interceptionReturnYards",
                            FootballDefensiveStats::getInterceptionReturnYards,
                            FootballDefensiveStats::setInterceptionReturnYards),
                    count(
                            "interceptionReturnTouchdowns",
                            FootballDefensiveStats::getInterceptionReturnTouchdowns,
                            FootballDefensiveStats::setInterceptionReturnTouchdowns),
                    count(
                            "forcedFumbles",
                            FootballDefensiveStats::getForcedFumbles,
                            FootballDefensiveStats::setForcedFumbles),
                    count(
                            "fumbleRecoveries",
                            FootballDefensiveStats::getFumbleRecoveries,
                            FootballDefensiveStats::setFumbleRecoveries),
                    signedYards(
                            "fumbleReturnYards",
                            FootballDefensiveStats::getFumbleReturnYards,
                            FootballDefensiveStats::setFumbleReturnYards),
                    count(
                            "fumbleReturnTouchdowns",
                            FootballDefensiveStats::getFumbleReturnTouchdowns,
                            FootballDefensiveStats::setFumbleReturnTouchdowns),
                    count("safeties", FootballDefensiveStats::getSafeties, FootballDefensiveStats::setSafeties)),
            List.of());

    @Column(name = "solo_tackles")
    private Integer soloTackles;

    @Column(name = "assisted_tackles")
    private Integer assistedTackles;

    @Column(name = "sacks")
    private Integer sacks;

    @Column(name = "tackles_for_loss")
    private Integer tacklesForLoss;

    @Column(name = "passes_defended")
    private Integer passesDefended;

    @Column(name = "interceptions")
    private Integer interceptions;

    @Column(name = "interception_return_yards")
    private Integer interceptionReturnYards;

    @Column(name = "interception_return_touchdowns")
    private Integer interceptionReturnTouchdowns;

    @Column(name = "forced_fumbles")
    private Integer forcedFumbles;

    @Column(name = "fumble_recoveries")
    private Integer fumbleRecoveries;

    @Column(name = "fumble_return_yards")
    private Integer fumbleReturnYards;

    @Column(name = "fumble_return_touchdowns")
    private Integer fumbleReturnTouchdowns;

    @Column(name = "safeties")
    private Integer safeties;

    public Integer getSoloTackles() {
        return soloTackles;
    }

    public void setSoloTackles(Integer soloTackles) {
        this.soloTackles = soloTackles;
    }

    public Integer getAssistedTackles() {
        return assistedTackles;
    }

    public void setAssistedTackles(Integer assistedTackles) {
        this.assistedTackles = assistedTackles;
    }

    public Integer getSacks() {
        return sacks;
    }

    public void setSacks(Integer sacks) {
        this.sacks = sacks;
    }

    public Integer getTacklesForLoss() {
        return tacklesForLoss;
    }

    public void setTacklesForLoss(Integer tacklesForLoss) {
        this.tacklesForLoss = tacklesForLoss;
    }

    public Integer getPassesDefended() {
        return passesDefended;
    }

    public void setPassesDefended(Integer passesDefended) {
        this.passesDefended = passesDefended;
    }

    public Integer getInterceptions() {
        return interceptions;
    }

    public void setInterceptions(Integer interceptions) {
        this.interceptions = interceptions;
    }

    public Integer getInterceptionReturnYards() {
        return interceptionReturnYards;
    }

    public void setInterceptionReturnYards(Integer interceptionReturnYards) {
        this.interceptionReturnYards = interceptionReturnYards;
    }

    public Integer getInterceptionReturnTouchdowns() {
        return interceptionReturnTouchdowns;
    }

    public void setInterceptionReturnTouchdowns(Integer interceptionReturnTouchdowns) {
        this.interceptionReturnTouchdowns = interceptionReturnTouchdowns;
    }

    public Integer getForcedFumbles() {
        return forcedFumbles;
    }

    public void setForcedFumbles(Integer forcedFumbles) {
        this.forcedFumbles = forcedFumbles;
    }

    public Integer getFumbleRecoveries() {
        return fumbleRecoveries;
    }

    public void setFumbleRecoveries(Integer fumbleRecoveries) {
        this.fumbleRecoveries = fumbleRecoveries;
    }

    public Integer getFumbleReturnYards() {
        return fumbleReturnYards;
    }

    public void setFumbleReturnYards(Integer fumbleReturnYards) {
        this.fumbleReturnYards = fumbleReturnYards;
    }

    public Integer getFumbleReturnTouchdowns() {
        return fumbleReturnTouchdowns;
    }

    public void setFumbleReturnTouchdowns(Integer fumbleReturnTouchdowns) {
        this.fumbleReturnTouchdowns = fumbleReturnTouchdowns;
    }

    public Integer getSafeties() {
        return safeties;
    }

    public void setSafeties(Integer safeties) {
        this.safeties = safeties;
    }
}
