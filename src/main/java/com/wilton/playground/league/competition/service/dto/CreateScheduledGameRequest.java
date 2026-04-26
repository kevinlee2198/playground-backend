package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

/**
 * Service-layer request for {@link com.wilton.playground.league.competition.service.LeagueScheduleService#createScheduledGame}.
 * The two team IDs identify the {@code LeagueTeam} rows playing each other; the schedule service
 * snapshots each team's current roster + name + color onto the {@code TeamInstance} rows it
 * creates for the new Game.
 */
public class CreateScheduledGameRequest {

    private Long leagueId;
    private Long seasonId;
    private Long homeTeamId;
    private Long awayTeamId;
    private Instant startDate;
    private String description;
    private Location location;
    private GameVisibility visibility = GameVisibility.PUBLIC;

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public Long getHomeTeamId() {
        return homeTeamId;
    }

    public void setHomeTeamId(Long homeTeamId) {
        this.homeTeamId = homeTeamId;
    }

    public Long getAwayTeamId() {
        return awayTeamId;
    }

    public void setAwayTeamId(Long awayTeamId) {
        this.awayTeamId = awayTeamId;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public GameVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GameVisibility visibility) {
        this.visibility = visibility;
    }
}
