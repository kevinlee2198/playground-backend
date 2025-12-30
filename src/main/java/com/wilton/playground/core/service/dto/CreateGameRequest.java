package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;
import java.time.Instant;

public class CreateGameRequest {
    private Instant startDate;
    private SportType sportType;

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }
}
