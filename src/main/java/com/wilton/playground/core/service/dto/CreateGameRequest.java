package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.SportType.SportSubtype;
import java.time.Instant;

public class CreateGameRequest {
    private Instant startDate;
    private SportType sportType;
    private SportSubtype sportSubtype;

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

    public SportType.SportSubtype getSportSubtype() {
        return sportSubtype;
    }

    public void setSportSubtype(SportType.SportSubtype sportSubtype) {
        this.sportSubtype = sportSubtype;
    }
}
