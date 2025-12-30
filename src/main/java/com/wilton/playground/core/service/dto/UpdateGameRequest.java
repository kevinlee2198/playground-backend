package com.wilton.playground.core.service.dto;

import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameRequest {
    private Long id;
    private ArgumentValue<Instant> startDate;
    private ArgumentValue<Instant> endDate;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<Instant> getStartDate() {
        return startDate;
    }

    public void setStartDate(ArgumentValue<Instant> startDate) {
        this.startDate = startDate;
    }

    public ArgumentValue<Instant> getEndDate() {
        return endDate;
    }

    public void setEndDate(ArgumentValue<Instant> endDate) {
        this.endDate = endDate;
    }
}
