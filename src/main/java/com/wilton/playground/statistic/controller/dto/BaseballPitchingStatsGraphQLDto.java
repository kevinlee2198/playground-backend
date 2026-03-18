package com.wilton.playground.statistic.controller.dto;

public class BaseballPitchingStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Float inningsPitched;
    private Integer hitsAllowed;
    private Integer runsAllowed;
    private Integer earnedRuns;
    private Integer walks;
    private Integer strikeouts;
    private Integer homeRunsAllowed;
    private Integer hitBatsmen;
    private Integer wildPitches;
    private Integer pitchCount;
    private Boolean win;
    private Boolean loss;
    private Boolean creditedSave;
    private Float era;

    public Float getInningsPitched() {
        return inningsPitched;
    }

    public void setInningsPitched(Float inningsPitched) {
        this.inningsPitched = inningsPitched;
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
}
