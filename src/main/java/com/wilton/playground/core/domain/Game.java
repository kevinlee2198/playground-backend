package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.geo.Location;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * Table Containing Information about a game
 */
@Entity
@Table(
        name = "game",
        indexes = {
            @Index(name = "game_status_start_date_idx", columnList = "game_status, start_date"),
            @Index(name = "game_sport_start_date_idx", columnList = "sport_type, start_date"),
            @Index(name = "created_by_idx", columnList = "created_by")
        })
public class Game extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_seq_gen")
    @SequenceGenerator(name = "game_seq_gen", sequenceName = "game_seq", allocationSize = 50)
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
    @Column(name = "sport_subtype", updatable = false)
    @Enumerated(value = EnumType.STRING)
    private SportType.SportSubtype sportSubtype;

    @NotNull
    @Column(name = "game_status")
    @Enumerated(value = EnumType.STRING)
    private GameStatus gameStatus = GameStatus.SCHEDULED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    private Location location;

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<IndividualParticipant> individualParticipants = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<TeamInstance> teamInstances = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<Livestream> livestreams = new HashSet<>();

    public Game() {}

    public Game(Long id) {
        this.id = id;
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

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public Set<IndividualParticipant> getIndividualParticipants() {
        return individualParticipants;
    }

    public void setIndividualParticipants(Set<IndividualParticipant> individualParticipants) {
        this.individualParticipants = individualParticipants;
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
        teamInstances.forEach(this::addTeamInstance);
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

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameState) {
        this.gameStatus = gameState;
    }

    public Set<Livestream> getLivestreams() {
        return livestreams;
    }

    public void setLivestreams(Set<Livestream> livestreams) {
        this.livestreams = livestreams;
    }
}
