package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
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
            @Index(name = "game_sport_start_date_idx", columnList = "sport_type, start_date")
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

    @Column(name = "description")
    private String description;

    @NotNull
    @Column(name = "game_status")
    @Enumerated(value = EnumType.STRING)
    private GameStatus gameStatus = GameStatus.SCHEDULED;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(value = EnumType.STRING)
    private GameVisibility visibility = GameVisibility.PUBLIC;

    @NotNull
    @Column(name = "results_finalized")
    private boolean resultsFinalized = false;

    @NotNull
    @Column(name = "stat_entry_mode")
    @Enumerated(value = EnumType.STRING)
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    private Location location;

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<IndividualParticipant> individualParticipants = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<TeamInstance> teamInstances = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMedia> gameMediaItems = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMember> gameMembers = new HashSet<>();

    /**
     * Exists purely for JPA cascade delete semantics. Never eagerly fetch or navigate
     * in application code -- use GameInvitationRepository methods instead for all invitation queries.
     */
    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameInvitation> gameInvitations = new HashSet<>();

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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        this.gameStatus = gameStatus;
    }

    public Set<GameMedia> getGameMediaItems() {
        return gameMediaItems;
    }

    public void setGameMediaItems(Set<GameMedia> gameMediaItems) {
        this.gameMediaItems = gameMediaItems;
    }

    public GameVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GameVisibility visibility) {
        this.visibility = visibility;
    }

    public boolean isResultsFinalized() {
        return resultsFinalized;
    }

    public void setResultsFinalized(boolean resultsFinalized) {
        this.resultsFinalized = resultsFinalized;
    }

    public StatEntryMode getStatEntryMode() {
        return statEntryMode;
    }

    public void setStatEntryMode(StatEntryMode statEntryMode) {
        this.statEntryMode = statEntryMode;
    }

    public Set<GameMember> getGameMembers() {
        return gameMembers;
    }

    public void setGameMembers(Set<GameMember> gameMembers) {
        this.gameMembers = gameMembers;
    }

    public Set<GameInvitation> getGameInvitations() {
        return gameInvitations;
    }

    public void setGameInvitations(Set<GameInvitation> gameInvitations) {
        this.gameInvitations = gameInvitations;
    }
}
