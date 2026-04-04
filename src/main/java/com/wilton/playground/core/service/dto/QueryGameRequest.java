package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import java.time.Instant;

public class QueryGameRequest {

    public record NearLocation(double latitude, double longitude, double radiusMeters) {}

    private Long playerId;
    private Instant startAfter;
    private Instant startBefore;
    private SportType sportType;
    private GameStatus gameStatus;
    private Boolean organizedByMe;
    private Boolean invitedToMe;
    private Boolean myGames;
    private String viewerUserId;
    private NearLocation nearLocation;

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

    public NearLocation getNearLocation() {
        return nearLocation;
    }

    public void setNearLocation(NearLocation nearLocation) {
        this.nearLocation = nearLocation;
    }
}
