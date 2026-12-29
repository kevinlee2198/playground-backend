package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import java.time.Instant;
import java.util.List;

public class QueryGameRequest {

    public record NearLocation(double latitude, double longitude, double radiusMeters) {}

    private Long userId;
    private Instant startAfter;
    private Instant startBefore;
    private Instant activeAfter;
    private SportType sportType;
    private List<GameStatus> gameStatuses;
    private Boolean organizedByMe;
    private Boolean invitedToMe;
    private Boolean myGames;
    private Long viewerUserId;
    private NearLocation nearLocation;
    private Long venueId;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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

    public Instant getActiveAfter() {
        return activeAfter;
    }

    public void setActiveAfter(Instant activeAfter) {
        this.activeAfter = activeAfter;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public List<GameStatus> getGameStatuses() {
        return gameStatuses;
    }

    public void setGameStatuses(List<GameStatus> gameStatuses) {
        this.gameStatuses = gameStatuses;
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

    public Long getViewerUserId() {
        return viewerUserId;
    }

    public void setViewerUserId(Long viewerUserId) {
        this.viewerUserId = viewerUserId;
    }

    public NearLocation getNearLocation() {
        return nearLocation;
    }

    public void setNearLocation(NearLocation nearLocation) {
        this.nearLocation = nearLocation;
    }

    public Long getVenueId() {
        return venueId;
    }

    public void setVenueId(Long venueId) {
        this.venueId = venueId;
    }
}
