package com.wilton.playground.statistic.domain.basketball;

import jakarta.persistence.Embeddable;

@Embeddable
public class GenericShotGroup {
    private Integer made;
    private Integer attempted;
    private Float percentage;

    public GenericShotGroup() {}

    public GenericShotGroup(Integer made, Integer attempted) {
        this.made = made;
        this.attempted = attempted;
        calculatePercentage();
    }

    public Integer getMade() {
        return made;
    }

    public void setMade(Integer made) {
        this.made = made;
    }

    public Integer getAttempted() {
        return attempted;
    }

    public void setAttempted(Integer attempted) {
        this.attempted = attempted;
    }

    public Float getPercentage() {
        return percentage;
    }

    public void setPercentage(Float percentage) {
        this.percentage = percentage;
    }

    public void calculatePercentage() {
        Float percentage = null;
        if (made != null && attempted != null && attempted > 0) {
            percentage = (float) made / attempted;
        }
        this.percentage = percentage;
    }
}
