package com.wilton.playground.statistic.domain.baseball;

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
@Table(name = "baseball_fielding_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_fielding_stats_seq", allocationSize = 50)
public class BaseballFieldingStats extends AbstractStatistic {

    public static final StatSheet<BaseballFieldingStats> SHEET = new StatSheet<>(
            BaseballFieldingStats::new,
            List.of(
                    count("putouts", BaseballFieldingStats::getPutouts, BaseballFieldingStats::setPutouts),
                    count("assists", BaseballFieldingStats::getAssists, BaseballFieldingStats::setAssists),
                    count("errors", BaseballFieldingStats::getErrors, BaseballFieldingStats::setErrors)),
            List.of());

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

    @Override
    public void recalculate() {
        if (putouts == null || assists == null || errors == null) {
            this.fieldingPercentage = null;
            return;
        }

        int total = putouts + assists + errors;
        this.fieldingPercentage = total > 0 ? (float) (putouts + assists) / total : null;
    }
}
