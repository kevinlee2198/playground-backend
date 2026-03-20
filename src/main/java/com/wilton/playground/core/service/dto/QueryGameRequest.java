package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.SportType;
import java.time.Instant;

public class QueryGameRequest {
    private Long playerId;
    private Instant startAfter;
    private Instant startBefore;
    private SportType sportType;
    private GameStatus gameStatus;
    private Boolean organizedByMe;
    private Boolean invitedToMe;
    private Boolean myGames;
    private String viewerUserId;
    private Double nearLocationLatitude;
    private Double nearLocationLongitude;
    private Double nearLocationRadiusMeters;

    public Long getPlayerId() {
        return playerId;
    }

    public void setPlayerId(Long playerId) {
        this.playerId = playerId;
    }

    public Instant getStartAfter() {
        return startAfter;
    }

    public void setStartAfter(Instant startAfter) {
        this.startAfter = startAfter;
    }

    public Instant getStartBefore() {
        return startBefore;
    }

    public void setStartBefore(Instant startBefore) {
        this.startBefore = startBefore;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        this.gameStatus = gameStatus;
    }

    public Boolean getOrganizedByMe() {
        return organizedByMe;
    }

    public void setOrganizedByMe(Boolean organizedByMe) {
        this.organizedByMe = organizedByMe;
    }

    public Boolean getInvitedToMe() {
        return invitedToMe;
    }

    public void setInvitedToMe(Boolean invitedToMe) {
        this.invitedToMe = invitedToMe;
    }

    public Boolean getMyGames() {
        return myGames;
    }

    public void setMyGames(Boolean myGames) {
        this.myGames = myGames;
    }

    public String getViewerUserId() {
        return viewerUserId;
    }

    public void setViewerUserId(String viewerUserId) {
        this.viewerUserId = viewerUserId;
    }

    public Double getNearLocationLatitude() {
        return nearLocationLatitude;
    }

    public void setNearLocationLatitude(Double nearLocationLatitude) {
        this.nearLocationLatitude = nearLocationLatitude;
    }

    public Double getNearLocationLongitude() {
        return nearLocationLongitude;
    }

    public void setNearLocationLongitude(Double nearLocationLongitude) {
        this.nearLocationLongitude = nearLocationLongitude;
    }

    public Double getNearLocationRadiusMeters() {
        return nearLocationRadiusMeters;
    }

    public void setNearLocationRadiusMeters(Double nearLocationRadiusMeters) {
        this.nearLocationRadiusMeters = nearLocationRadiusMeters;
    }
}
