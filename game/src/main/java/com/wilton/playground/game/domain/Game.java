package com.wilton.playground.game.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static com.wilton.playground.common.game.GameStateConstants.GameState;

/**
 * Table Containing Information about a game
 */
@Entity
@Table(name = "game")
public class Game extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @NotNull
    @Column(name = "sport_type", updatable = false)
    @Enumerated(value = EnumType.STRING)
    private SportType sportType;

    @NotNull
    @Column(name = "game_status")
    @Enumerated(value = EnumType.STRING)
    private GameState gameState = GameState.PENDING;

    @OneToMany(
            mappedBy = "game",
            cascade = CascadeType.REMOVE,
            orphanRemoval = true)
    private Set<TeamInstance> teamInstances = new HashSet<>();

    @OneToMany(
            mappedBy = "game",
            cascade = CascadeType.REMOVE,
            orphanRemoval = true)
    private Set<Livestream> livestreams = new HashSet<>();

    public Game() {
    }

    public Game(Long id) {
        this.id = id;
    }

    public Game(GameSaveRequest gameSaveRequest) {
        this.id = gameSaveRequest.getId();
        this.startDate = gameSaveRequest.getStartDate();
        this.endDate = gameSaveRequest.getEndDate();
        this.sportType = gameSaveRequest.getSportType();
    }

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

    public Set<TeamInstance> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(Set<TeamInstance> teamInstances) {
        this.teamInstances = teamInstances;
    }

    public void addTeamInstance(TeamInstance teamInstance) {
        this.teamInstances.add(teamInstance);
        teamInstance.setGame(this);
    }

    public void addTeamInstances(Set<TeamInstance> teamInstances) {
        for (TeamInstance teamInstance : teamInstances) {
            this.teamInstances.add(teamInstance);
            teamInstance.setGame(this);
        }
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameState getGameState() {
        return gameState;
    }

    public void setGameState(GameState gameState) {
        this.gameState = gameState;
    }

    public Set<Livestream> getLivestreams() {
        return livestreams;
    }

    public void setLivestreams(Set<Livestream> livestreams) {
        this.livestreams = livestreams;
    }

    public void addGameSaveRequestData(GameSaveRequest request) {
        this.id = request.getId();
        this.startDate = request.getStartDate();
        this.endDate = request.getEndDate();
        this.sportType = request.getSportType();
    }
}