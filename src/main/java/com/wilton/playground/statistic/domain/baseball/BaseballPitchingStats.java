package com.wilton.playground.statistic.domain.baseball;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "baseball_pitching_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_pitching_stats_seq", allocationSize = 50)
public class BaseballPitchingStats extends AbstractStatistic {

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

    public void setEra(Float era) {
        this.era = era;
    }

    public void calculateEra() {
        if (inningsPitchedThirds != null && inningsPitchedThirds > 0 && earnedRuns != null) {
            this.era = (float) (earnedRuns * 27.0 / inningsPitchedThirds);
        } else {
            this.era = null;
        }
    }

    /**
     * Converts thirds-of-an-inning (e.g., 19) to baseball notation (e.g., 6.1f).
     * In baseball notation, the decimal represents thirds: 6.1 = 6⅓, 6.2 = 6⅔.
     */
    public static float thirdsToInningsPitched(int thirds) {
        return (thirds / 3) + (thirds % 3) * 0.1f;
    }

    /**
     * Converts baseball notation (e.g., 6.1f) to thirds-of-an-inning (e.g., 19).
     * In baseball notation, the decimal represents thirds: 6.1 = 6⅓, 6.2 = 6⅔.
     */
    public static int inningsPitchedToThirds(float inningsPitched) {
        int wholeInnings = (int) inningsPitched;
        int fractionalThirds = Math.round((inningsPitched % 1) * 10);
        return wholeInnings * 3 + fractionalThirds;
    }
}
