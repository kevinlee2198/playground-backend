package com.wilton.playground.statistic.domain.baseball;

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

@Entity
@Table(name = "baseball_batting_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_batting_stats_seq", allocationSize = 50)
public class BaseballBattingStats extends AbstractStatistic {

    public static final StatSheet<BaseballBattingStats> SHEET = new StatSheet<>(
            BaseballBattingStats::new,
            List.of(
                    count("atBats", BaseballBattingStats::getAtBats, BaseballBattingStats::setAtBats),
                    count("runs", BaseballBattingStats::getRuns, BaseballBattingStats::setRuns),
                    count("hits", BaseballBattingStats::getHits, BaseballBattingStats::setHits),
                    count("doubles", BaseballBattingStats::getDoubles, BaseballBattingStats::setDoubles),
                    count("triples", BaseballBattingStats::getTriples, BaseballBattingStats::setTriples),
                    count("homeRuns", BaseballBattingStats::getHomeRuns, BaseballBattingStats::setHomeRuns),
                    count("rbi", BaseballBattingStats::getRbi, BaseballBattingStats::setRbi),
                    count("walks", BaseballBattingStats::getWalks, BaseballBattingStats::setWalks),
                    count("strikeouts", BaseballBattingStats::getStrikeouts, BaseballBattingStats::setStrikeouts),
                    count("stolenBases", BaseballBattingStats::getStolenBases, BaseballBattingStats::setStolenBases),
                    count(
                            "caughtStealing",
                            BaseballBattingStats::getCaughtStealing,
                            BaseballBattingStats::setCaughtStealing),
                    count("hitByPitch", BaseballBattingStats::getHitByPitch, BaseballBattingStats::setHitByPitch),
                    count("sacrifices", BaseballBattingStats::getSacrifices, BaseballBattingStats::setSacrifices)),
            List.of(
                    new StatRule.NotMore(ViolationCode.HITS_EXCEED_AT_BATS, List.of("hits"), "atBats"),
                    new StatRule.NotMore(
                            ViolationCode.EXTRA_BASE_HITS_EXCEED_HITS,
                            List.of("doubles", "triples", "homeRuns"),
                            "hits")));

    @Column(name = "at_bats")
    private Integer atBats;

    @Column(name = "runs")
    private Integer runs;

    @Column(name = "hits")
    private Integer hits;

    @Column(name = "doubles")
    private Integer doubles;

    @Column(name = "triples")
    private Integer triples;

    @Column(name = "home_runs")
    private Integer homeRuns;

    @Column(name = "rbi")
    private Integer rbi;

    @Column(name = "walks")
    private Integer walks;

    @Column(name = "strikeouts")
    private Integer strikeouts;

    @Column(name = "stolen_bases")
    private Integer stolenBases;

    @Column(name = "caught_stealing")
    private Integer caughtStealing;

    @Column(name = "hit_by_pitch")
    private Integer hitByPitch;

    @Column(name = "sacrifices")
    private Integer sacrifices;

    @Column(name = "batting_average")
    private Float battingAverage;

    public Integer getAtBats() {
        return atBats;
    }

    public void setAtBats(Integer atBats) {
        this.atBats = atBats;
    }

    public Integer getRuns() {
        return runs;
    }

    public void setRuns(Integer runs) {
        this.runs = runs;
    }

    public Integer getHits() {
        return hits;
    }

    public void setHits(Integer hits) {
        this.hits = hits;
    }

    public Integer getDoubles() {
        return doubles;
    }

    public void setDoubles(Integer doubles) {
        this.doubles = doubles;
    }

    public Integer getTriples() {
        return triples;
    }

    public void setTriples(Integer triples) {
        this.triples = triples;
    }

    public Integer getHomeRuns() {
        return homeRuns;
    }

    public void setHomeRuns(Integer homeRuns) {
        this.homeRuns = homeRuns;
    }

    public Integer getRbi() {
        return rbi;
    }

    public void setRbi(Integer rbi) {
        this.rbi = rbi;
    }

    public Integer getWalks() {
        return walks;
    }

    public void setWalks(Integer walks) {
        this.walks = walks;
    }

    public Integer getStrikeouts() {
        return strikeouts;
    }

    public void setStrikeouts(Integer strikeouts) {
        this.strikeouts = strikeouts;
    }

    public Integer getStolenBases() {
        return stolenBases;
    }

    public void setStolenBases(Integer stolenBases) {
        this.stolenBases = stolenBases;
    }

    public Integer getCaughtStealing() {
        return caughtStealing;
    }

    public void setCaughtStealing(Integer caughtStealing) {
        this.caughtStealing = caughtStealing;
    }

    public Integer getHitByPitch() {
        return hitByPitch;
    }

    public void setHitByPitch(Integer hitByPitch) {
        this.hitByPitch = hitByPitch;
    }

    public Integer getSacrifices() {
        return sacrifices;
    }

    public void setSacrifices(Integer sacrifices) {
        this.sacrifices = sacrifices;
    }

    public Float getBattingAverage() {
        return battingAverage;
    }

    @Override
    public void recalculate() {
        if (atBats != null && atBats > 0 && hits != null) {
            this.battingAverage = (float) hits / atBats;
        } else {
            this.battingAverage = null;
        }
    }
}
