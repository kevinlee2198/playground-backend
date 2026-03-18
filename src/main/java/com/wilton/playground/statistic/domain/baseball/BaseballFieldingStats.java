package com.wilton.playground.statistic.domain.baseball;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "baseball_fielding_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_fielding_stats_seq", allocationSize = 50)
public class BaseballFieldingStats extends AbstractStatistic {

    @Column(name = "putouts")
    private Integer putouts;

    @Column(name = "assists")
    private Integer assists;

    @Column(name = "errors")
    private Integer errors;

    @Column(name = "fielding_percentage")
    private Float fieldingPercentage;

    public Integer getPutouts() {
        return putouts;
    }

    public void setPutouts(Integer putouts) {
        this.putouts = putouts;
    }

    public Integer getAssists() {
        return assists;
    }

    public void setAssists(Integer assists) {
        this.assists = assists;
    }

    public Integer getErrors() {
        return errors;
    }

    public void setErrors(Integer errors) {
        this.errors = errors;
    }

    public Float getFieldingPercentage() {
        return fieldingPercentage;
    }

    public void setFieldingPercentage(Float fieldingPercentage) {
        this.fieldingPercentage = fieldingPercentage;
    }

    public void calculateFieldingPercentage() {
        if (putouts != null && assists != null && errors != null) {
            int total = putouts + assists + errors;
            if (total > 0) {
                this.fieldingPercentage = (float) (putouts + assists) / total;
            } else {
                this.fieldingPercentage = null;
            }
        } else {
            this.fieldingPercentage = null;
        }
    }
}
