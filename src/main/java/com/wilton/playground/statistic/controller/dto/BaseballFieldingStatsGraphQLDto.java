package com.wilton.playground.statistic.controller.dto;

public class BaseballFieldingStatsGraphQLDto extends AbstractStatisticGraphQLDto {
    private Integer putouts;
    private Integer assists;
    private Integer errors;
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
}
