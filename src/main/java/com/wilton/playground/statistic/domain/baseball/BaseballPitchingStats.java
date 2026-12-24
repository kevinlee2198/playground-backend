package com.wilton.playground.statistic.domain.baseball;

import static com.wilton.playground.statistic.domain.StatField.count;
import static com.wilton.playground.statistic.domain.StatField.flag;
import static com.wilton.playground.statistic.domain.StatField.innings;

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
@Table(name = "baseball_pitching_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_pitching_stats_seq", allocationSize = 50)
public class BaseballPitchingStats extends AbstractStatistic {

    public static final StatSheet<BaseballPitchingStats> SHEET = new StatSheet<>(
            BaseballPitchingStats::new,
            List.of(
                    innings(
                            "inningsPitched",
                            BaseballPitchingStats::getInningsPitchedThirds,
                            BaseballPitchingStats::setInningsPitchedThirds),
                    count("hitsAllowed", BaseballPitchingStats::getHitsAllowed, BaseballPitchingStats::setHitsAllowed),
                    count("runsAllowed", BaseballPitchingStats::getRunsAllowed, BaseballPitchingStats::setRunsAllowed),
                    count("earnedRuns", BaseballPitchingStats::getEarnedRuns, BaseballPitchingStats::setEarnedRuns),
                    count("walks", BaseballPitchingStats::getWalks, BaseballPitchingStats::setWalks),
                    count("strikeouts", BaseballPitchingStats::getStrikeouts, BaseballPitchingStats::setStrikeouts),
                    count(
                            "homeRunsAllowed",
                            BaseballPitchingStats::getHomeRunsAllowed,
                            BaseballPitchingStats::setHomeRunsAllowed),
                    count("hitBatsmen", BaseballPitchingStats::getHitBatsmen, BaseballPitchingStats::setHitBatsmen),
                    count("wildPitches", BaseballPitchingStats::getWildPitches, BaseballPitchingStats::setWildPitches),
                    count("pitchCount", BaseballPitchingStats::getPitchCount, BaseballPitchingStats::setPitchCount),
                    flag("win", BaseballPitchingStats::getWin, BaseballPitchingStats::setWin),
                    flag("loss", BaseballPitchingStats::getLoss, BaseballPitchingStats::setLoss),
                    flag(
                            "creditedSave",
                            BaseballPitchingStats::getCreditedSave,
                            BaseballPitchingStats::setCreditedSave)),
            List.of(
                    new StatRule.NotMore(ViolationCode.EARNED_RUNS_EXCEED_RUNS, List.of("earnedRuns"), "runsAllowed"),
                    new StatRule.AtMostOne(
                            ViolationCode.MORE_THAN_ONE_DECISION, List.of("win", "loss", "creditedSave"))));

    @Column(name = "innings_pitched_thirds")
    private Integer inningsPitchedThirds;

    @Column(name = "hits_allowed")
    private Integer hitsAllowed;

    @Column(name = "runs_allowed")
    private Integer runsAllowed;

    @Column(name = "earned_runs")
    private Integer earnedRuns;

    @Column(name = "walks")
    private Integer walks;

    @Column(name = "strikeouts")
    private Integer strikeouts;

    @Column(name = "home_runs_allowed")
    private Integer homeRunsAllowed;

    @Column(name = "hit_batsmen")
    private Integer hitBatsmen;

    @Column(name = "wild_pitches")
    private Integer wildPitches;

    @Column(name = "pitch_count")
    private Integer pitchCount;

    @Column(name = "win")
    private Boolean win;

    @Column(name = "loss")
    private Boolean loss;

    @Column(name = "credited_save")
    private Boolean creditedSave;

    @Column(name = "era")
    private Float era;

    public Integer getInningsPitchedThirds() {
        return inningsPitchedThirds;
    }

    public void setInningsPitchedThirds(Integer inningsPitchedThirds) {
        this.inningsPitchedThirds = inningsPitchedThirds;
    }

    public Integer getHitsAllowed() {
        return hitsAllowed;
    }

    public void setHitsAllowed(Integer hitsAllowed) {
        this.hitsAllowed = hitsAllowed;
    }

    public Integer getRunsAllowed() {
        return runsAllowed;
    }

    public void setRunsAllowed(Integer runsAllowed) {
        this.runsAllowed = runsAllowed;
    }

    public Integer getEarnedRuns() {
        return earnedRuns;
    }

    public void setEarnedRuns(Integer earnedRuns) {
        this.earnedRuns = earnedRuns;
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

    public Integer getHomeRunsAllowed() {
        return homeRunsAllowed;
    }

    public void setHomeRunsAllowed(Integer homeRunsAllowed) {
        this.homeRunsAllowed = homeRunsAllowed;
    }

    public Integer getHitBatsmen() {
        return hitBatsmen;
    }

    public void setHitBatsmen(Integer hitBatsmen) {
        this.hitBatsmen = hitBatsmen;
    }

    public Integer getWildPitches() {
        return wildPitches;
    }

    public void setWildPitches(Integer wildPitches) {
        this.wildPitches = wildPitches;
    }

    public Integer getPitchCount() {
        return pitchCount;
    }

    public void setPitchCount(Integer pitchCount) {
        this.pitchCount = pitchCount;
    }

    public Boolean getWin() {
        return win;
    }

    public void setWin(Boolean win) {
        this.win = win;
    }

    public Boolean getLoss() {
        return loss;
    }

    public void setLoss(Boolean loss) {
        this.loss = loss;
    }

    public Boolean getCreditedSave() {
        return creditedSave;
    }

    public void setCreditedSave(Boolean creditedSave) {
        this.creditedSave = creditedSave;
    }

    public Float getEra() {
        return era;
    }

    @Override
    public void recalculate() {
        if (inningsPitchedThirds != null && inningsPitchedThirds > 0 && earnedRuns != null) {
            this.era = (float) (earnedRuns * 27.0 / inningsPitchedThirds);
        } else {
            this.era = null;
        }
    }

    public static float thirdsToInningsPitched(int thirds) {
        return (thirds / 3) + (thirds % 3) * 0.1f;
    }
}
