package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasLocationGraphQLDto;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.SportType.SportSubtype;
import java.time.Instant;

public class GameGraphQLDto implements HasLocationGraphQLDto {
    private Long id;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private SportSubtype sportSubtype;
    private GameStatus gameStatus;
    private Long locationId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public void setEndDate(Instant endDate) {
        this.endDate = endDate;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public SportSubtype getSportSubtype() {
        return sportSubtype;
    }

    public void setSportSubtype(SportSubtype sportSubtype) {
        this.sportSubtype = sportSubtype;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        this.gameStatus = gameStatus;
    }

    public Long getLocationId() {
        return locationId;
    }

    public void setLocationId(Long locationId) {
        this.locationId = locationId;
    }
}
